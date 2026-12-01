package com.hfad.starlit.webapp.harness

import com.hfad.starlit.chat.context.ContextBudgetExceededException
import com.hfad.starlit.data.model.chat.GenerateTaskState
import com.hfad.starlit.data.logging.harness.HarnessTraceLogger
import com.hfad.starlit.data.logging.harness.HarnessTraceStatus
import com.hfad.starlit.data.logging.harness.elapsedMillisSince
import com.hfad.starlit.data.logging.harness.record
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest

class AppHarnessOrchestrator(
    private val modelRepair: HarnessModelRepair,
    private val fileTool: HarnessFileTool,
    private val builder: HarnessBuilder,
    private val inspector: HarnessInspector,
    private val testRunner: HarnessTestRunner,
    private val promptFilter: HarnessPromptFilter = DefaultHarnessPromptFilter,
    private val limits: HarnessLimits = HarnessLimits(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val eventLogger: (String, GenerateTaskState.HarnessEvent) -> Unit = { _, _ -> },
    private val traceLogger: HarnessTraceLogger = HarnessTraceLogger {},
    private val monotonicClock: () -> Long = { System.nanoTime() / 1_000_000 }
) {

    suspend fun run(
        request: HarnessRunRequest,
        onEvent: suspend (GenerateTaskState.HarnessEvent) -> Unit = {}
    ): HarnessRunResult {
        val budget = HarnessRunBudget(limits, monotonicClock)
        val state = RunState(artifactPath = request.artifactPath)
        return withTimeoutOrNull(budget.remainingMs) {
            runWithinBudget(request, budget, state, onEvent)
        } ?: run {
            // withTimeoutOrNull only catches its own deadline; parent/user cancellation propagates.
            val code = HarnessBudgetReason.BUDGET_RUN_TIME_LIMIT
            val diagnostics = listOf(code.name, budget.summary()) + listOfNotNull(state.unit?.summary())
            if (state.unit?.consumePendingReviewOnStop() == true) {
                request.onConversationMessage?.invoke(HarnessMessage(
                    HarnessMessageRole.USER, "本次未追加额度：${code.name}；${code.description}",
                    source = HarnessMessageSource.BUDGET_DECISION, runId = request.runId,
                    preserveOriginalContent = true
                ))
            }
            traceLogger.record(
                request.runId, "BUDGET", "stop", HarnessTraceStatus.FAILED,
                code.description, state.iteration, details = budgetTraceDetails(budget, state.unit) + ("reason_code" to code.name)
            )
            val event = GenerateTaskState.HarnessEvent(
                stage = GenerateTaskState.Stage.DELIVER, outcome = GenerateTaskState.Outcome.FAILED,
                message = code.description, iteration = state.iteration, operation = "BUDGET",
                diagnostics = diagnostics, timestamp = clock()
            )
            runCatching { eventLogger(request.runId, event) }
            onEvent(event)
            HarnessRunResult.Failed(request.runId, state.iteration, state.artifactPath, code.description, diagnostics)
        }
    }

    private class RunState(var iteration: Int = 0, var artifactPath: String? = null, var unit: HarnessUnitBudget? = null)

    private suspend fun runWithinBudget(
        request: HarnessRunRequest,
        runBudget: HarnessRunBudget,
        state: RunState,
        onEvent: suspend (GenerateTaskState.HarnessEvent) -> Unit
    ): HarnessRunResult {
        val runStartedAt = System.nanoTime()
        var artifactPath by state::artifactPath
        var iteration by state::iteration
        var selfTestFailureCount = 0
        var selfTestBypassed = false
        var totalModelTurns = 0
        var totalToolCalls = 0
        var previousToolFingerprint: String? = null
        var repeatedToolCount = 0
        val messages = mutableListOf<HarnessMessage>()
        val restoredConversation = request.restoredConversation.filterNot {
            it.role == HarnessMessageRole.SYSTEM
        }

        fun appendConversationMessage(
            target: MutableList<HarnessMessage>,
            message: HarnessMessage
        ) {
            val attributed = message.copy(
                source = message.source ?: when (message.role) {
                    HarnessMessageRole.USER -> HarnessMessageSource.DIAGNOSTIC
                    HarnessMessageRole.ASSISTANT -> HarnessMessageSource.MODEL
                    HarnessMessageRole.TOOL -> HarnessMessageSource.TOOL
                    HarnessMessageRole.SYSTEM -> null
                },
                runId = request.runId,
                preserveOriginalContent = true
            )
            target += attributed
            if (message.role != HarnessMessageRole.SYSTEM) {
                request.onConversationMessage?.invoke(attributed)
            }
        }

        traceLogger.record(
            runId = request.runId,
            component = "ORCHESTRATOR",
            operation = "run",
            status = HarnessTraceStatus.STARTED,
            message = "Harness 编排开始",
            iteration = 0,
            details = buildMap {
                put("workspace", pathLabel(request.workspacePath))
                request.artifactPath?.let { put("artifact", pathLabel(it)) }
                request.metadata["projectId"]?.let { put("project_id", it) }
                put("system_prompt_chars", request.systemPrompt.length.toString())
                put("user_input_chars", request.userInput.length.toString())
                put("self_test_script_chars", request.selfTestScript.orEmpty().length.toString())
                put("test_suite_script_chars", request.testSuiteScript.orEmpty().length.toString())
                put("max_iterations", limits.maxCodeIterations.toString())
            }
        )

        suspend fun emit(
            stage: GenerateTaskState.Stage,
            outcome: GenerateTaskState.Outcome,
            message: String,
            diagnostics: List<String> = emptyList(),
            operation: String? = null
        ) {
            val event = GenerateTaskState.HarnessEvent(
                stage = stage,
                outcome = outcome,
                message = message,
                iteration = iteration,
                operation = operation,
                diagnostics = diagnostics,
                timestamp = clock()
            )
            runCatching { eventLogger(request.runId, event) }
            onEvent(event)
        }

        val preparedPrompt = try {
            emit(
                stage = GenerateTaskState.Stage.INPUT,
                outcome = GenerateTaskState.Outcome.RUNNING,
                message = "正在过滤用户输入和 System Prompt"
            )
            promptFilter.prepare(request.systemPrompt, request.userInput)
        } catch (error: Exception) {
            if (error is CancellationException) {
                traceLogger.record(
                    runId = request.runId,
                    component = "ORCHESTRATOR",
                    operation = "input_filter",
                    status = HarnessTraceStatus.CANCELLED,
                    message = "输入过滤已取消",
                    durationMs = elapsedMillisSince(runStartedAt)
                )
                traceLogger.record(
                    runId = request.runId,
                    component = "ORCHESTRATOR",
                    operation = "run",
                    status = HarnessTraceStatus.CANCELLED,
                    message = "Harness 编排在输入过滤阶段取消",
                    iteration = iteration,
                    durationMs = elapsedMillisSince(runStartedAt)
                )
                throw error
            }
            val reason = error.message ?: "输入过滤失败"
            emit(
                stage = GenerateTaskState.Stage.INPUT,
                outcome = GenerateTaskState.Outcome.FAILED,
                message = reason,
                diagnostics = listOf(reason)
            )
            traceLogger.record(
                runId = request.runId,
                component = "ORCHESTRATOR",
                operation = "input_filter",
                status = HarnessTraceStatus.FAILED,
                message = "输入过滤失败",
                iteration = iteration,
                durationMs = elapsedMillisSince(runStartedAt),
                details = mapOf("error_type" to error::class.java.simpleName)
            )
            traceLogger.record(
                runId = request.runId,
                component = "ORCHESTRATOR",
                operation = "run",
                status = HarnessTraceStatus.FAILED,
                message = "Harness 编排在输入过滤阶段失败",
                iteration = iteration,
                durationMs = elapsedMillisSince(runStartedAt),
                details = mapOf("error_type" to error::class.java.simpleName)
            )
            return HarnessRunResult.Failed(
                runId = request.runId,
                iterations = iteration,
                artifactPath = artifactPath,
                reason = reason,
                diagnostics = listOf(reason)
            )
        }

        emit(
            stage = GenerateTaskState.Stage.INPUT,
            outcome = GenerateTaskState.Outcome.PASSED,
            message = "输入过滤完成",
            diagnostics = preparedPrompt.notices
        )
        traceLogger.record(
            runId = request.runId,
            component = "ORCHESTRATOR",
            operation = "input_filter",
            status = HarnessTraceStatus.SUCCEEDED,
            message = "输入过滤完成",
            iteration = iteration,
            details = mapOf(
                "filtered_user_chars" to preparedPrompt.filteredUserInput.length.toString(),
                "system_prompt_chars" to preparedPrompt.systemPrompt.length.toString(),
                "user_prompt_chars" to preparedPrompt.userPrompt.length.toString(),
                "notice_count" to preparedPrompt.notices.size.toString()
            )
        )
        emit(
            stage = GenerateTaskState.Stage.PROMPT,
            outcome = GenerateTaskState.Outcome.RUNNING,
            message = "正在组装 Harness 提示词"
        )
        messages += HarnessMessage(HarnessMessageRole.SYSTEM, preparedPrompt.systemPrompt)
        messages += restoredConversation.map { it.copy(preserveOriginalContent = true) }
        val currentRunStartIndex = messages.size
        appendConversationMessage(
            messages,
            HarnessMessage(
                HarnessMessageRole.USER, preparedPrompt.userPrompt,
                source = HarnessMessageSource.USER_INPUT
            )
        )
        traceLogger.record(
            runId = request.runId,
            component = "ORCHESTRATOR",
            operation = "restore_conversation",
            status = HarnessTraceStatus.SUCCEEDED,
            message = if (restoredConversation.isEmpty()) {
                "当前会话没有可恢复的 Harness 历史"
            } else {
                "已恢复同一会话的 Harness 对话历史"
            },
            iteration = 0,
            details = mapOf(
                "restored_message_count" to restoredConversation.size.toString(),
                "restored_roles" to restoredConversation.joinToString(",") { it.role.name },
                "restored_tool_call_count" to restoredConversation.sumOf { it.toolCalls.size }.toString(),
                "new_user_appended_last" to "true"
            )
        )
        emit(
            stage = GenerateTaskState.Stage.PROMPT,
            outcome = GenerateTaskState.Outcome.PASSED,
            message = "Harness 提示词已就绪"
        )
        traceLogger.record(
            runId = request.runId,
            component = "ORCHESTRATOR",
            operation = "prompt_assembly",
            status = HarnessTraceStatus.SUCCEEDED,
            message = "Harness 提示词已组装",
            iteration = iteration,
            details = mapOf(
                "message_count" to messages.size.toString(),
                "message_chars" to messages.sumOf { it.content.length }.toString()
            )
        )

        suspend fun runCodingIteration(
            purpose: HarnessModelPurpose,
            feedback: RepairFeedback? = null
        ) {
            currentCoroutineContext().ensureActive()
            if (iteration >= limits.maxCodeIterations) {
                throw HarnessLimitException("自动修复已达到 ${limits.maxCodeIterations} 轮上限")
            }
            iteration++
            val unit = HarnessUnitBudget("iteration-$iteration", limits)
            state.unit = unit
            val iterationStartedAt = System.nanoTime()
            var iterationTurn = 0
            traceLogger.record(
                runId = request.runId,
                component = "ORCHESTRATOR",
                operation = "coding_iteration",
                status = HarnessTraceStatus.STARTED,
                message = "代码编排轮次开始",
                iteration = iteration,
                details = buildMap {
                    put("purpose", purpose.name)
                    feedback?.let {
                        put("feedback_stage", it.stage.name)
                        put("feedback_operation", it.operation)
                        put("feedback_diagnostic_count", it.diagnostics.size.toString())
                    }
                }
            )
            try {
                if (feedback != null) {
                    val diagnostics = compactDiagnostics(feedback.diagnostics)
                    appendConversationMessage(messages, HarnessMessage(
                        role = HarnessMessageRole.USER,
                        content = buildRepairPrompt(feedback.stage, feedback.summary, diagnostics)
                    ))
                    emit(
                        stage = feedback.stage,
                        outcome = GenerateTaskState.Outcome.RETRYING,
                        message = "检查未通过，返回模型继续修改",
                        diagnostics = diagnostics,
                        operation = feedback.operation
                    )
                }

                var activePurpose = purpose
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val context = HarnessRequestContext(
                        workspacePath = request.workspacePath,
                        currentTaskStartIndex = currentRunStartIndex,
                        targetPaths = request.fileTasks.map { it.path }
                    )
                    maybeReviewBudget(
                        request, runBudget, unit, iteration, messages, context, request.metadata,
                        feedback?.diagnostics.orEmpty(), ::appendConversationMessage,
                        emit = { message, diagnostics -> emit(
                            GenerateTaskState.Stage.MODEL, GenerateTaskState.Outcome.RUNNING,
                            message, diagnostics, "BUDGET"
                        ) }
                    )
                    unit.beginWorkTurn()
                    iterationTurn++
                    totalModelTurns++
                    emit(
                    stage = GenerateTaskState.Stage.MODEL,
                    outcome = GenerateTaskState.Outcome.RUNNING,
                    message = when (activePurpose) {
                        HarnessModelPurpose.INITIAL -> "正在请求模型规划并生成下一个项目文件"
                        HarnessModelPurpose.TOOL_FOLLOW_UP -> "正在把工具结果回传模型"
                        HarnessModelPurpose.REPAIR -> "正在请求模型规划下一项诊断修复"
                        HarnessModelPurpose.BUDGET_REVIEW -> error("Budget review is not a work turn")
                    },
                    diagnostics = feedback?.diagnostics.orEmpty().let(::compactDiagnostics),
                    operation = activePurpose.name
                )

                val turn = requestModelTurn(
                    request = HarnessModelRequest(
                        runId = request.runId,
                        purpose = activePurpose,
                        iteration = iteration,
                        messages = messages.toList(),
                        diagnostics = feedback?.diagnostics.orEmpty().let(::compactDiagnostics),
                        metadata = request.metadata,
                        context = context,
                        runBudget = runBudget
                    ),
                    emit = { stage, outcome, message, diagnostics ->
                        emit(
                            stage = stage,
                            outcome = outcome,
                            message = message,
                            diagnostics = diagnostics,
                            operation = activePurpose.name
                        )
                    }
                )
                if (turn.content.isNotBlank() || turn.toolCalls.isNotEmpty()) {
                    appendConversationMessage(messages, HarnessMessage(
                        role = HarnessMessageRole.ASSISTANT,
                        content = turn.content,
                        toolCalls = turn.toolCalls
                    ))
                }
                emit(
                    stage = GenerateTaskState.Stage.MODEL,
                    outcome = GenerateTaskState.Outcome.PASSED,
                    message = if (turn.toolCalls.isEmpty()) {
                        "模型已完成本轮代码编排"
                    } else {
                        "模型请求调用 ${turn.toolCalls.size} 个本地代码工具"
                    },
                    operation = activePurpose.name
                )
                traceLogger.record(
                    runId = request.runId,
                    component = "ORCHESTRATOR",
                    operation = "turn_decision",
                    status = HarnessTraceStatus.SUCCEEDED,
                    message = if (turn.toolCalls.isEmpty()) {
                        "模型结束当前代码编排轮次"
                    } else {
                        "模型返回本地工具动作"
                    },
                    iteration = iteration,
                    details = mapOf(
                        "purpose" to activePurpose.name,
                        "iteration_turn" to iterationTurn.toString(),
                        "total_model_turns" to totalModelTurns.toString(),
                        "content_chars" to turn.content.length.toString(),
                        "tool_call_count" to turn.toolCalls.size.toString(),
                        "tool_names" to turn.toolCalls.joinToString(",") { it.name },
                        "history_message_count" to messages.size.toString(),
                        "history_chars" to messages.sumOf { it.content.length }.toString()
                    )
                )
                if (turn.toolCalls.isEmpty()) {
                    traceLogger.record(
                        runId = request.runId,
                        component = "ORCHESTRATOR",
                        operation = "coding_iteration",
                        status = HarnessTraceStatus.SUCCEEDED,
                        message = "代码编排轮次完成",
                        iteration = iteration,
                        durationMs = elapsedMillisSince(iterationStartedAt),
                        details = mapOf(
                            "iteration_turns" to iterationTurn.toString(),
                            "total_model_turns" to totalModelTurns.toString(),
                            "total_tool_calls" to totalToolCalls.toString()
                        )
                    )
                    return
                }

                for (call in turn.toolCalls) {
                    currentCoroutineContext().ensureActive()
                    totalToolCalls++
                    val toolFingerprint = toolFingerprint(call)
                    repeatedToolCount = if (toolFingerprint == previousToolFingerprint) {
                        repeatedToolCount + 1
                    } else {
                        1
                    }
                    previousToolFingerprint = toolFingerprint
                    val toolStartedAt = System.nanoTime()
                    emit(
                        stage = GenerateTaskState.Stage.TOOL,
                        outcome = GenerateTaskState.Outcome.RUNNING,
                        message = buildString {
                            append("正在调用代码工具 ").append(call.name)
                            call.arguments["path"]?.takeIf(String::isNotBlank)?.let { path ->
                                append(" · ").append(path)
                            }
                        },
                        operation = call.name
                    )
                    traceLogger.record(
                        runId = request.runId,
                        component = "TOOL",
                        operation = call.name,
                        status = HarnessTraceStatus.STARTED,
                        message = "本地代码工具开始执行",
                        iteration = iteration,
                        details = toolCallDetails(
                            call = call,
                            iterationTurn = iterationTurn,
                            totalToolCalls = totalToolCalls,
                            repeatedToolCount = repeatedToolCount
                        )
                    )
                    val result = executeTool(request, call, iteration)
                    unit.recordTool(call, result)
                    runBudget.recordToolState(call, result)
                    artifactPath = result.artifactPath ?: artifactPath
                    appendConversationMessage(messages, HarnessMessage(
                        role = HarnessMessageRole.TOOL,
                        content = buildToolResultMessage(result),
                        toolCallId = call.id,
                        toolName = call.name
                    ))
                    emit(
                        stage = GenerateTaskState.Stage.TOOL,
                        outcome = if (result.success) {
                            GenerateTaskState.Outcome.PASSED
                        } else {
                            GenerateTaskState.Outcome.FAILED
                        },
                        message = if (result.success) {
                            buildString {
                                append("代码工具 ").append(call.name).append(" 执行完成")
                                result.changedFiles.singleOrNull()?.let { append(" · ").append(it) }
                            }
                        } else {
                            "代码工具 ${call.name} 执行失败，结果将回传模型"
                        },
                        diagnostics = compactDiagnostics(result.diagnostics),
                        operation = call.name
                    )
                    traceLogger.record(
                        runId = request.runId,
                        component = "TOOL",
                        operation = call.name,
                        status = if (result.success) {
                            HarnessTraceStatus.SUCCEEDED
                        } else {
                            HarnessTraceStatus.FAILED
                        },
                        message = if (result.success) {
                            "本地代码工具执行完成"
                        } else {
                            "本地代码工具执行失败"
                        },
                        iteration = iteration,
                        durationMs = elapsedMillisSince(toolStartedAt),
                        details = toolCallDetails(
                            call = call,
                            iterationTurn = iterationTurn,
                            totalToolCalls = totalToolCalls,
                            repeatedToolCount = repeatedToolCount
                        ) + result.metadata + mapOf(
                            "success" to result.success.toString(),
                            "output_chars" to result.output.length.toString(),
                            "output_sha256" to sha256(result.output),
                            "diagnostic_count" to result.diagnostics.size.toString(),
                            "changed_files" to result.changedFiles.joinToString(","),
                            "artifact" to result.artifactPath?.let(::pathLabel).orEmpty()
                        )
                    )
                }
                    unit.finishWorkTurn()
                    activePurpose = HarnessModelPurpose.TOOL_FOLLOW_UP
                }
            } catch (error: CancellationException) {
                traceLogger.record(
                    runId = request.runId,
                    component = "ORCHESTRATOR",
                    operation = "coding_iteration",
                    status = HarnessTraceStatus.CANCELLED,
                    message = "代码编排轮次已取消",
                    iteration = iteration,
                    durationMs = elapsedMillisSince(iterationStartedAt),
                    details = mapOf(
                        "purpose" to purpose.name,
                        "iteration_turns" to iterationTurn.toString(),
                        "total_model_turns" to totalModelTurns.toString(),
                        "total_tool_calls" to totalToolCalls.toString()
                    )
                )
                throw error
            } catch (error: Exception) {
                traceLogger.record(
                    runId = request.runId,
                    component = "ORCHESTRATOR",
                    operation = "coding_iteration",
                    status = HarnessTraceStatus.FAILED,
                    message = "代码编排轮次失败",
                    iteration = iteration,
                    durationMs = elapsedMillisSince(iterationStartedAt),
                    details = mapOf(
                        "purpose" to purpose.name,
                        "iteration_turns" to iterationTurn.toString(),
                        "total_model_turns" to totalModelTurns.toString(),
                        "total_tool_calls" to totalToolCalls.toString(),
                        "error_type" to error::class.java.simpleName
                    )
                )
                throw error
            }
        }

        suspend fun runScheduledInitialGeneration() {
            currentCoroutineContext().ensureActive()
            if (iteration >= limits.maxCodeIterations) {
                throw HarnessLimitException("自动修复已达到 ${limits.maxCodeIterations} 轮上限")
            }
            val scheduledTasks = HarnessFileTaskScheduler.schedule(request.fileTasks)
            iteration++
            val generationStartedAt = System.nanoTime()
            traceLogger.record(
                runId = request.runId,
                component = "ORCHESTRATOR",
                operation = "scheduled_initial_generation",
                status = HarnessTraceStatus.STARTED,
                message = "确定性文件生成开始",
                iteration = iteration,
                details = mapOf(
                    "task_count" to scheduledTasks.size.toString(),
                    "plan_path" to request.planPath.orEmpty(),
                    "max_task_turns" to limits.maxTaskTurns.toString()
                )
            )

            scheduledTasks.forEachIndexed { taskIndex, task ->
                currentCoroutineContext().ensureActive()
                val taskStartedAt = System.nanoTime()
                val taskNumber = taskIndex + 1
                val taskMetadata = request.metadata + mapOf(
                    "task_path" to task.path,
                    "task_index" to taskNumber.toString(),
                    "task_count" to scheduledTasks.size.toString(),
                    "dependency_count" to task.dependsOn.size.toString()
                )
                val unit = HarnessUnitBudget("file-$taskNumber:${task.path}", limits)
                state.unit = unit
                val taskMessages = messages.toMutableList()
                val taskStartIndex = taskMessages.size
                appendConversationMessage(
                    taskMessages,
                    HarnessMessage(
                        HarnessMessageRole.USER,
                        buildFileTaskPrompt(task, taskNumber, scheduledTasks.size),
                        source = HarnessMessageSource.HOST_TASK
                    )
                )
                traceLogger.record(
                    runId = request.runId,
                    component = "ORCHESTRATOR",
                    operation = "file_task",
                    status = HarnessTraceStatus.STARTED,
                    message = "文件任务开始",
                    iteration = iteration,
                    details = taskMetadata
                )

                val contextPaths = buildList {
                    request.planPath?.takeIf(String::isNotBlank)?.let(::add)
                    addAll(task.dependsOn)
                }.distinct()
                contextPaths.forEachIndexed { contextIndex, path ->
                    val call = HarnessToolCall(
                        id = "host-read-$taskNumber-${contextIndex + 1}",
                        name = TOOL_READ_FILE,
                        arguments = mapOf("path" to path)
                    )
                    totalToolCalls++
                    val result = executeTool(request, call, iteration)
                    runBudget.checkTime()
                    unit.recordTool(call, result)
                    runBudget.recordToolState(call, result)
                    artifactPath = result.artifactPath ?: artifactPath
                    appendConversationMessage(taskMessages, HarnessMessage(
                        role = HarnessMessageRole.ASSISTANT,
                        content = "",
                        toolCalls = listOf(call),
                        source = HarnessMessageSource.HOST_CONTEXT
                    ))
                    appendConversationMessage(taskMessages, HarnessMessage(
                        role = HarnessMessageRole.TOOL,
                        content = buildToolResultMessage(result),
                        toolCallId = call.id,
                        toolName = call.name,
                        source = HarnessMessageSource.HOST_CONTEXT
                    ))
                    if (!result.success) {
                        throw IllegalStateException(
                            "文件任务 ${task.path} 的宿主上下文读取失败：$path"
                        )
                    }
                }

                var activePurpose = HarnessModelPurpose.INITIAL
                var completed = false
                while (!completed) {
                    currentCoroutineContext().ensureActive()
                    val context = HarnessRequestContext(
                        workspacePath = request.workspacePath,
                        currentTaskStartIndex = taskStartIndex,
                        targetPaths = listOf(task.path),
                        dependencyPaths = contextPaths
                    )
                    maybeReviewBudget(
                        request, runBudget, unit, iteration, taskMessages, context, taskMetadata,
                        emptyList(), ::appendConversationMessage,
                        emit = { message, diagnostics -> emit(
                            GenerateTaskState.Stage.MODEL, GenerateTaskState.Outcome.RUNNING,
                            message, diagnostics, "BUDGET"
                        ) }
                    )
                    unit.beginWorkTurn()
                    totalModelTurns++
                    emit(
                        stage = GenerateTaskState.Stage.MODEL,
                        outcome = GenerateTaskState.Outcome.RUNNING,
                        message = "正在生成文件 $taskNumber/${scheduledTasks.size} · ${task.path}",
                        operation = activePurpose.name
                    )
                    val turn = requestModelTurn(
                        request = HarnessModelRequest(
                            runId = request.runId,
                            purpose = activePurpose,
                            iteration = iteration,
                            messages = taskMessages.toList(),
                            metadata = taskMetadata,
                            context = context,
                            runBudget = runBudget
                        ),
                        emit = { stage, outcome, message, diagnostics ->
                            emit(
                                stage = stage,
                                outcome = outcome,
                                message = message,
                                diagnostics = diagnostics,
                                operation = activePurpose.name
                            )
                        }
                    )
                    if (turn.toolCalls.size != 1) {
                        if (turn.content.isNotBlank()) {
                            appendConversationMessage(taskMessages, HarnessMessage(
                                role = HarnessMessageRole.ASSISTANT,
                                content = turn.content
                            ))
                        }
                        appendConversationMessage(taskMessages, HarnessMessage(
                            role = HarnessMessageRole.USER,
                            content = buildIncompleteTaskPrompt(
                                task = task,
                                reason = if (turn.toolCalls.isEmpty()) {
                                    "TASK_INCOMPLETE_TARGET_NOT_WRITTEN"
                                } else {
                                    "TASK_SINGLE_ACTION_REQUIRED"
                                }
                            )
                        ))
                        activePurpose = HarnessModelPurpose.TOOL_FOLLOW_UP
                        unit.finishWorkTurn()
                        continue
                    }

                    val call = turn.toolCalls.single()
                    appendConversationMessage(taskMessages, HarnessMessage(
                        role = HarnessMessageRole.ASSISTANT,
                        content = turn.content,
                        toolCalls = listOf(call)
                    ))
                    totalToolCalls++
                    val result = taskPolicyFailure(call, task, request.planPath)
                        ?: executeTool(request, call, iteration)
                    unit.recordTool(call, result)
                    runBudget.recordToolState(call, result)
                    artifactPath = result.artifactPath ?: artifactPath
                    appendConversationMessage(taskMessages, HarnessMessage(
                        role = HarnessMessageRole.TOOL,
                        content = buildToolResultMessage(result),
                        toolCallId = call.id,
                        toolName = call.name
                    ))
                    emit(
                        stage = GenerateTaskState.Stage.TOOL,
                        outcome = if (result.success) {
                            GenerateTaskState.Outcome.PASSED
                        } else {
                            GenerateTaskState.Outcome.FAILED
                        },
                        message = if (result.success) {
                            "文件任务工具执行完成 · ${call.name}"
                        } else {
                            "文件任务工具执行失败 · ${call.name}"
                        },
                        diagnostics = compactDiagnostics(result.diagnostics),
                        operation = call.name
                    )
                    completed = call.name == TOOL_WRITE_FILE &&
                        call.arguments["path"] == task.path &&
                        result.success &&
                        task.path in result.changedFiles
                    if (completed) unit.recordCompletion(task.path)
                    if (!completed && call.name == TOOL_WRITE_FILE && result.success) {
                        appendConversationMessage(taskMessages, HarnessMessage(
                            role = HarnessMessageRole.USER,
                            content = buildIncompleteTaskPrompt(
                                task = task,
                                reason = "TASK_TARGET_NOT_REPORTED_CHANGED"
                            )
                        ))
                    }
                    activePurpose = HarnessModelPurpose.TOOL_FOLLOW_UP
                    unit.finishWorkTurn()
                }
                traceLogger.record(
                    runId = request.runId,
                    component = "ORCHESTRATOR",
                    operation = "file_task",
                    status = HarnessTraceStatus.SUCCEEDED,
                    message = "文件任务完成",
                    iteration = iteration,
                    durationMs = elapsedMillisSince(taskStartedAt),
                    details = taskMetadata + mapOf("turns" to taskMessages.count {
                        it.role == HarnessMessageRole.ASSISTANT && it.toolCalls.isNotEmpty()
                    }.toString())
                )
            }
            traceLogger.record(
                runId = request.runId,
                component = "ORCHESTRATOR",
                operation = "scheduled_initial_generation",
                status = HarnessTraceStatus.SUCCEEDED,
                message = "确定性文件生成完成",
                iteration = iteration,
                durationMs = elapsedMillisSince(generationStartedAt),
                details = mapOf(
                    "task_count" to scheduledTasks.size.toString(),
                    "total_model_turns" to totalModelTurns.toString(),
                    "total_tool_calls" to totalToolCalls.toString()
                )
            )
        }

        suspend fun runCheck(
            kind: HarnessCheckKind,
            runner: suspend (HarnessCheckRequest) -> HarnessCheckResult
        ): HarnessCheckResult {
            currentCoroutineContext().ensureActive()
            runBudget.checkTime()
            val stage = kind.eventStage()
            val checkStartedAt = System.nanoTime()
            val testScript = when (kind) {
                HarnessCheckKind.SELF_TEST -> request.selfTestScript
                HarnessCheckKind.TEST_SUITE -> request.testSuiteScript
                else -> null
            }
            emit(
                stage = stage,
                outcome = GenerateTaskState.Outcome.RUNNING,
                message = kind.runningMessage(),
                operation = kind.name
            )
            traceLogger.record(
                runId = request.runId,
                component = "CHECK",
                operation = kind.name,
                status = HarnessTraceStatus.STARTED,
                message = kind.runningMessage(),
                iteration = iteration,
                details = buildMap {
                    artifactPath?.let { put("artifact", pathLabel(it)) }
                    put("workspace", pathLabel(request.workspacePath))
                    put("script_chars", testScript.orEmpty().length.toString())
                    testScript?.let { put("script_sha256", sha256(it)) }
                }
            )
            val checkRequest = HarnessCheckRequest(
                runId = request.runId,
                workspacePath = request.workspacePath,
                artifactPath = artifactPath,
                kind = kind,
                iteration = iteration,
                testScript = testScript,
                acceptanceContract = request.acceptanceContract.takeIf {
                    kind == HarnessCheckKind.TEST_SUITE
                },
                acceptanceRequired = kind == HarnessCheckKind.TEST_SUITE &&
                    request.acceptanceRequired,
                qualityGateContract = request.qualityGateContract,
                metadata = request.metadata
            )
            val result = try {
                runner(checkRequest)
            } catch (error: Exception) {
                if (error is HarnessBudgetException) throw error
                if (error is CancellationException) {
                    traceLogger.record(
                        runId = request.runId,
                        component = "CHECK",
                        operation = kind.name,
                        status = HarnessTraceStatus.CANCELLED,
                        message = "Harness 检查已取消",
                        iteration = iteration,
                        durationMs = elapsedMillisSince(checkStartedAt)
                    )
                    throw error
                }
                HarnessCheckResult(
                    passed = false,
                    summary = error.message ?: "${kind.displayName()}执行失败",
                    diagnostics = listOf(error.stackTraceToString().take(MAX_STACK_TRACE_CHARS))
                )
            }
            runBudget.checkTime()
            artifactPath = result.artifactPath ?: artifactPath
            emit(
                stage = stage,
                outcome = if (result.passed) {
                    GenerateTaskState.Outcome.PASSED
                } else {
                    GenerateTaskState.Outcome.FAILED
                },
                message = result.summary.ifBlank {
                    if (result.passed) "${kind.displayName()}通过" else "${kind.displayName()}未通过"
                },
                diagnostics = compactDiagnostics(result.diagnostics),
                operation = kind.name
            )
            val compactedResult = result.copy(diagnostics = compactDiagnostics(result.diagnostics))
            traceLogger.record(
                runId = request.runId,
                component = "CHECK",
                operation = kind.name,
                status = if (compactedResult.passed) {
                    HarnessTraceStatus.SUCCEEDED
                } else {
                    HarnessTraceStatus.FAILED
                },
                message = compactedResult.summary,
                iteration = iteration,
                durationMs = elapsedMillisSince(checkStartedAt),
                details = mapOf(
                    "passed" to compactedResult.passed.toString(),
                    "reported_duration_ms" to compactedResult.durationMs.toString(),
                    "diagnostic_count" to compactedResult.diagnostics.size.toString(),
                    "diagnostic_codes" to diagnosticCodes(compactedResult.diagnostics),
                    "artifact" to compactedResult.artifactPath?.let(::pathLabel).orEmpty()
                )
            )
            runBudget.recordCheck(kind, compactedResult)
            state.unit?.recordQualityProgress(kind, compactedResult)
            return compactedResult
        }

        return try {
            if (request.fileTasks.isEmpty()) {
                runCodingIteration(HarnessModelPurpose.INITIAL)
            } else {
                runScheduledInitialGeneration()
            }
            var gate = HarnessGate.DEVELOPMENT_BUILD
            var previousGate: HarnessGate? = null
            var transitionReason = "initial_generation_completed"
            while (true) {
                currentCoroutineContext().ensureActive()
                val currentGate = gate
                traceLogger.record(
                    runId = request.runId,
                    component = "ORCHESTRATOR",
                    operation = "gate_transition",
                    status = HarnessTraceStatus.PROGRESS,
                    message = "进入 Harness 门禁",
                    iteration = iteration,
                    details = mapOf(
                        "from_gate" to (previousGate?.name ?: "CODING"),
                        "to_gate" to currentGate.name,
                        "reason" to transitionReason,
                        "self_test_failures" to selfTestFailureCount.toString(),
                        "self_test_bypassed" to selfTestBypassed.toString()
                    )
                )
                when (currentGate) {
                    HarnessGate.DEVELOPMENT_BUILD -> {
                        val result = runCheck(HarnessCheckKind.DEVELOPMENT_BUILD, builder::build)
                        if (result.passed) {
                            gate = HarnessGate.RUNTIME_INSPECTION
                            transitionReason = "development_build_passed"
                        } else {
                            runCodingIteration(
                                purpose = HarnessModelPurpose.REPAIR,
                                feedback = result.toRepairFeedback(
                                    HarnessCheckKind.DEVELOPMENT_BUILD
                                )
                            )
                            transitionReason = "development_build_failed_repaired"
                        }
                    }

                    HarnessGate.RUNTIME_INSPECTION -> {
                        val result = runCheck(HarnessCheckKind.RUNTIME, inspector::inspect)
                        if (result.passed) {
                            gate = HarnessGate.SELF_TEST
                            transitionReason = "runtime_inspection_passed"
                        } else {
                            runCodingIteration(
                                purpose = HarnessModelPurpose.REPAIR,
                                feedback = result.toRepairFeedback(HarnessCheckKind.RUNTIME)
                            )
                            gate = HarnessGate.DEVELOPMENT_BUILD
                            transitionReason = "runtime_inspection_failed_repaired"
                        }
                    }

                    HarnessGate.SELF_TEST -> {
                        val result = runCheck(HarnessCheckKind.SELF_TEST, testRunner::runTests)
                        if (result.passed) {
                            selfTestFailureCount = 0
                            selfTestBypassed = false
                            gate = HarnessGate.FINAL_BUILD
                            transitionReason = "self_test_passed"
                        } else {
                            selfTestFailureCount++
                            val canRequestSelfTestRepair =
                                selfTestFailureCount < limits.maxSelfTestFailuresBeforeBypass &&
                                    iteration < limits.maxCodeIterations
                            if (canRequestSelfTestRepair) {
                                runCodingIteration(
                                    purpose = HarnessModelPurpose.REPAIR,
                                    feedback = result.toRepairFeedback(HarnessCheckKind.SELF_TEST)
                                )
                                gate = HarnessGate.DEVELOPMENT_BUILD
                                transitionReason = "self_test_failed_repaired"
                            } else {
                                selfTestBypassed = true
                                emit(
                                    stage = GenerateTaskState.Stage.SELF_TEST,
                                    outcome = GenerateTaskState.Outcome.PASSED,
                                    message = "页面自测第 ${selfTestFailureCount} 次未通过，已按非阻塞策略放行",
                                    diagnostics = (
                                        listOf(
                                            "self_test_policy=advisory",
                                            "self_test_failures=$selfTestFailureCount",
                                            "self_test_bypass_after=${limits.maxSelfTestFailuresBeforeBypass}"
                                        ) + result.diagnostics
                                    ).distinct(),
                                    operation = SELF_TEST_BYPASS_OPERATION
                                )
                                gate = HarnessGate.FINAL_BUILD
                                transitionReason = "self_test_bypassed"
                            }
                        }
                    }

                    HarnessGate.FINAL_BUILD -> {
                        val result = runCheck(HarnessCheckKind.FINAL_BUILD, builder::build)
                        if (result.passed) {
                            gate = HarnessGate.TEST_SUITE
                            transitionReason = "final_build_passed"
                        } else {
                            runCodingIteration(
                                purpose = HarnessModelPurpose.REPAIR,
                                feedback = result.toRepairFeedback(HarnessCheckKind.FINAL_BUILD)
                            )
                            gate = HarnessGate.DEVELOPMENT_BUILD
                            transitionReason = "final_build_failed_repaired"
                        }
                    }

                    HarnessGate.TEST_SUITE -> {
                        val result = runCheck(HarnessCheckKind.TEST_SUITE, testRunner::runTests)
                        if (result.passed) {
                            emit(
                                stage = GenerateTaskState.Stage.DELIVER,
                                outcome = GenerateTaskState.Outcome.PASSED,
                                message = if (selfTestBypassed) {
                                    "构建、运行检查和测试均已通过；自测未通过但已按非阻塞策略放行，可以交付"
                                } else {
                                    "构建、运行检查和测试均已通过，可以交付"
                                }
                            )
                            traceLogger.record(
                                runId = request.runId,
                                component = "ORCHESTRATOR",
                                operation = "run",
                                status = HarnessTraceStatus.SUCCEEDED,
                                message = "Harness 编排完成",
                                iteration = iteration,
                                durationMs = elapsedMillisSince(runStartedAt),
                                details = mapOf(
                                    "artifact" to artifactPath?.let(::pathLabel).orEmpty(),
                                    "total_model_turns" to totalModelTurns.toString(),
                                    "total_tool_calls" to totalToolCalls.toString(),
                                    "self_test_failures" to selfTestFailureCount.toString(),
                                    "self_test_bypassed" to selfTestBypassed.toString()
                                )
                            )
                            return HarnessRunResult.Delivered(
                                runId = request.runId,
                                iterations = iteration,
                                artifactPath = artifactPath,
                                filteredUserInput = preparedPrompt.filteredUserInput,
                                selfTestBypassed = selfTestBypassed
                            )
                        }
                        runCodingIteration(
                            purpose = HarnessModelPurpose.REPAIR,
                            feedback = result.toRepairFeedback(HarnessCheckKind.TEST_SUITE)
                        )
                        gate = HarnessGate.DEVELOPMENT_BUILD
                        transitionReason = "test_suite_failed_repaired"
                    }
                }
                previousGate = currentGate
            }
            @Suppress("UNREACHABLE_CODE")
            error("Harness state machine exited unexpectedly")
        } catch (error: Exception) {
            if (error is CancellationException) {
                traceLogger.record(
                    runId = request.runId,
                    component = "ORCHESTRATOR",
                    operation = "run",
                    status = HarnessTraceStatus.CANCELLED,
                    message = "Harness 编排已取消",
                    iteration = iteration,
                    durationMs = elapsedMillisSince(runStartedAt),
                    details = mapOf(
                        "total_model_turns" to totalModelTurns.toString(),
                        "total_tool_calls" to totalToolCalls.toString()
                    )
                )
                throw error
            }
            val reason = when {
                error is HarnessBudgetException && error.reasonCode == HarnessBudgetReason.BUDGET_UNIT_LIMIT ->
                    "自动执行额度已用尽，在 ${state.unit?.grantedTurns ?: limits.maxTaskTurns} 次模型请求后仍未完成；草稿已保留"
                error is HarnessBudgetException -> error.reasonCode.description
                else -> error.message ?: "Harness 编排失败"
            }
            val diagnostics = when (error) {
                is HarnessBudgetException -> listOf(error.reasonCode.name, error.budgetSummary, runBudget.summary()) +
                    listOfNotNull(state.unit?.summary())
                is HarnessModelTransportException -> buildTransportDiagnostics(error) + reason
                else -> listOf(reason)
            }.distinct()
            if (state.unit?.consumePendingReviewOnStop() == true) {
                appendConversationMessage(messages, HarnessMessage(
                    HarnessMessageRole.USER, "本次未追加额度：运行已停止；${diagnostics.firstOrNull().orEmpty().take(300)}",
                    source = HarnessMessageSource.BUDGET_DECISION
                ))
            }
            if (error is HarnessBudgetException) {
                traceLogger.record(
                    request.runId, "BUDGET", "stop", HarnessTraceStatus.FAILED,
                    error.reasonCode.description, iteration,
                    details = budgetTraceDetails(runBudget, state.unit) + ("reason_code" to error.reasonCode.name)
                )
            }
            emit(
                stage = GenerateTaskState.Stage.DELIVER,
                outcome = GenerateTaskState.Outcome.FAILED,
                message = reason,
                diagnostics = diagnostics
            )
            traceLogger.record(
                runId = request.runId,
                component = "ORCHESTRATOR",
                operation = "run",
                status = HarnessTraceStatus.FAILED,
                message = "Harness 编排失败",
                iteration = iteration,
                durationMs = elapsedMillisSince(runStartedAt),
                details = mapOf(
                    "error_type" to error::class.java.simpleName,
                    "artifact" to artifactPath?.let(::pathLabel).orEmpty(),
                    "total_model_turns" to totalModelTurns.toString(),
                    "total_tool_calls" to totalToolCalls.toString(),
                    "diagnostic_codes" to diagnosticCodes(diagnostics)
                )
            )
            HarnessRunResult.Failed(
                runId = request.runId,
                iterations = iteration,
                artifactPath = artifactPath,
                reason = reason,
                diagnostics = diagnostics
            )
        }
    }

    private suspend fun maybeReviewBudget(
        runRequest: HarnessRunRequest,
        runBudget: HarnessRunBudget,
        unit: HarnessUnitBudget,
        iteration: Int,
        messages: MutableList<HarnessMessage>,
        context: HarnessRequestContext,
        metadata: Map<String, String>,
        diagnostics: List<String>,
        append: (MutableList<HarnessMessage>, HarnessMessage) -> Unit,
        emit: suspend (String, List<String>) -> Unit
    ) {
        currentCoroutineContext().ensureActive()
        runBudget.checkRequestAvailable()
        unit.checkCanContinue()
        if (!unit.beginReview()) return

        fun trace(operation: String, reason: String, extra: Map<String, String> = emptyMap()) {
            traceLogger.record(
                runRequest.runId, "BUDGET", operation,
                if (operation == "review") HarnessTraceStatus.STARTED else HarnessTraceStatus.SUCCEEDED,
                reason.take(300), iteration,
                details = budgetTraceDetails(runBudget, unit) + metadata.filterKeys { it.startsWith("task_") } + extra
            )
        }
        emit("当前已使用 ${unit.usedTurns}/${unit.grantedTurns} 次交互，正在询问是否需要追加。", emptyList())
        trace("review", "宿主发起预算询问", mapOf("phase" to "MODEL"))
        append(messages, HarnessMessage(
            role = HarnessMessageRole.USER,
            source = HarnessMessageSource.BUDGET_QUESTION,
            content = """
                <harness-budget-review>
                当前工作单元：${unit.unitId}
                已使用工作交互：${unit.usedTurns}
                当前获批额度：${unit.grantedTurns}
                单次最多追加：${limits.maxExtraTurnsPerGrant}
                本工作单元剩余询问次数：${limits.maxExtensionReviewsPerUnit - unit.reviewCount}（不含本次）
                本工作单元交互硬上限：${limits.maxTaskTurnsHardLimit}
                宿主确认进展版本：${unit.progressVersion}；上次批准时版本：${unit.progressVersionAtLastGrant}
                当前目标：${context.targetPaths.joinToString(", ").take(500)}
                当前未解决事项：${diagnostics.joinToString("; ").take(500).ifBlank { "当前任务尚未完成，详见最新工具结果与任务要求" }}
                请判断完成当前工作单元是否需要更多交互。
                需要追加时，只返回 <starlit-extend turns="1到${limits.maxExtraTurnsPerGrant}的整数">剩余工作及追加原因</starlit-extend>。
                不需要追加时，只返回 <starlit-extend turns="0"/>。
                不要返回文件动作、Markdown 或额外解释。获批仅增加交互额度，不代表任务完成。
                </harness-budget-review>
            """.trimIndent()
        ))
        var failure: HarnessBudgetReason? = null
        val turn = try {
            withTimeoutOrNull(minOf(limits.budgetReviewTimeoutMs, runBudget.remainingMs)) {
                requestModelTurn(
                    HarnessModelRequest(
                        runRequest.runId, HarnessModelPurpose.BUDGET_REVIEW, iteration,
                        messages.toList(), diagnostics, metadata, context, runBudget
                    ),
                    emit = { _, _, message, errors -> emit(message, errors) }
                )
            }.also { if (it == null) failure = HarnessBudgetReason.BUDGET_REVIEW_UNAVAILABLE }
        } catch (error: Exception) {
            if (error is CancellationException || error is HarnessBudgetException) throw error
            failure = when (error) {
                is HarnessBudgetReviewException, is HarnessModelProtocolException,
                is HarnessModelOutputTruncatedException -> HarnessBudgetReason.BUDGET_REVIEW_INVALID
                is ContextBudgetExceededException -> HarnessBudgetReason.BUDGET_REVIEW_UNAVAILABLE
                is HarnessModelTransportException -> {
                    if (!error.isNetworkFailure && !error.isInputContextExceeded) throw error
                    HarnessBudgetReason.BUDGET_REVIEW_UNAVAILABLE
                }
                else -> throw error
            }
            val response = when (error) {
                is HarnessBudgetReviewException -> error.response
                is HarnessModelOutputTruncatedException -> error.partialResponse
                else -> null
            }
            response?.let { append(messages, HarnessMessage(
                HarnessMessageRole.ASSISTANT, it, source = HarnessMessageSource.BUDGET_RESPONSE
            )) }
            null
        }
        currentCoroutineContext().ensureActive()
        runBudget.checkTime()
        val decision = if (turn != null) {
            append(messages, HarnessMessage(
                HarnessMessageRole.ASSISTANT, turn.content,
                // A budget-mode file action is recorded as text only, never as an executable call.
                source = HarnessMessageSource.BUDGET_RESPONSE
            ))
            try {
                if (turn.toolCalls.isNotEmpty()) throw HarnessBudgetReviewException("预算模式不能执行文件动作")
                HarnessBudgetReviewProtocol.parse(turn.content, limits.maxExtraTurnsPerGrant)
            } catch (_: HarnessBudgetReviewException) {
                failure = HarnessBudgetReason.BUDGET_REVIEW_INVALID
                null
            }
        } else null
        // Recheck global protections after the review; grants cannot bypass a consumed request budget.
        runBudget.checkRequestAvailable()
        val resolution = unit.resolveReview(decision, failure)
        val message = if (resolution.grantedExtra > 0) {
            "已批准追加 ${resolution.grantedExtra} 次工作交互；当前已使用 ${unit.usedTurns}/${unit.grantedTurns} 次。" +
                "继续完成当前任务，文件访问范围和验收条件保持原要求。"
        } else {
            "本次未追加额度：${resolution.reason?.description}。当前剩余 ${unit.remainingTurns} 次工作交互，" +
                "请完成收尾；不得再次申请当前额度档位。"
        }
        append(messages, HarnessMessage(
            HarnessMessageRole.USER, message, source = HarnessMessageSource.BUDGET_DECISION
        ))
        trace(if (resolution.grantedExtra > 0) "grant" else "deny", message, mapOf(
            "requested_extra" to resolution.requestedExtra.toString(),
            "granted_extra" to resolution.grantedExtra.toString(),
            "reason_code" to resolution.reason?.name.orEmpty(),
            "reason" to decision?.reason.orEmpty().take(300)
        ))
        emit(message, listOfNotNull(resolution.reason?.name))
    }

    private fun budgetTraceDetails(budget: HarnessRunBudget, unit: HarnessUnitBudget?): Map<String, String> =
        unit?.traceDetails().orEmpty() + mapOf(
            "sent_requests" to budget.sentModelRequests.toString(), "elapsed_ms" to budget.elapsedMs.toString()
        )

    private suspend fun requestModelTurn(
        request: HarnessModelRequest,
        emit: suspend (
            GenerateTaskState.Stage,
            GenerateTaskState.Outcome,
            String,
            List<String>
        ) -> Unit
    ): HarnessModelTurn {
        var lastError: Exception? = null
        var attemptRequest = request
        val maxRetries = if (request.purpose == HarnessModelPurpose.BUDGET_REVIEW) 0 else limits.maxModelRequestRetries
        val totalAttempts = maxRetries + 1
        repeat(totalAttempts) { retryIndex ->
            currentCoroutineContext().ensureActive()
            attemptRequest.runBudget?.checkRequestAvailable()
            val attemptStartedAt = System.nanoTime()
            traceLogger.record(
                runId = attemptRequest.runId,
                component = "MODEL",
                operation = attemptRequest.purpose.name,
                status = HarnessTraceStatus.STARTED,
                message = "模型请求开始",
                iteration = attemptRequest.iteration,
                details = mapOf(
                    "attempt" to (retryIndex + 1).toString(),
                    "total_attempts" to totalAttempts.toString(),
                    "message_count" to attemptRequest.messages.size.toString(),
                    "message_chars" to attemptRequest.messages.sumOf { it.content.length }.toString(),
                    "diagnostic_count" to attemptRequest.diagnostics.size.toString()
                )
            )
            try {
                if (!modelRepair.accountsForModelRequests) attemptRequest.runBudget?.acquireModelRequest()
                val turn = modelRepair.requestTurn(attemptRequest)
                attemptRequest.runBudget?.checkTime()
                if (attemptRequest.purpose != HarnessModelPurpose.BUDGET_REVIEW &&
                    (turn.budgetDecision != null || (turn.toolCalls.isEmpty() && "<starlit-extend" in turn.content))
                ) {
                    throw HarnessModelProtocolException("工作模式不能返回预算决策")
                }
                traceLogger.record(
                    runId = attemptRequest.runId,
                    component = "MODEL",
                    operation = attemptRequest.purpose.name,
                    status = HarnessTraceStatus.SUCCEEDED,
                    message = "模型请求完成",
                    iteration = attemptRequest.iteration,
                    durationMs = elapsedMillisSince(attemptStartedAt),
                    details = mapOf(
                        "attempt" to (retryIndex + 1).toString(),
                        "content_chars" to turn.content.length.toString(),
                        "tool_call_count" to turn.toolCalls.size.toString(),
                        "tool_names" to turn.toolCalls.joinToString(",") { it.name },
                        "call_ids" to turn.toolCalls.joinToString(",") { it.id }
                    )
                )
                return turn
            } catch (error: Exception) {
                if (error is CancellationException) {
                    traceLogger.record(
                        runId = attemptRequest.runId,
                        component = "MODEL",
                        operation = attemptRequest.purpose.name,
                        status = HarnessTraceStatus.CANCELLED,
                        message = "模型请求已取消",
                        iteration = attemptRequest.iteration,
                        durationMs = elapsedMillisSince(attemptStartedAt),
                        details = mapOf("attempt" to (retryIndex + 1).toString())
                    )
                    throw error
                }
                lastError = error
                val retryKind = when (error) {
                    is HarnessModelProtocolException -> ModelRetryKind.PROTOCOL
                    is HarnessModelTransportException -> {
                        if (error.isNetworkFailure) ModelRetryKind.NETWORK else null
                    }

                    else -> null
                }
                traceLogger.record(
                    runId = attemptRequest.runId,
                    component = "MODEL",
                    operation = attemptRequest.purpose.name,
                    status = HarnessTraceStatus.FAILED,
                    message = when (error) {
                        is HarnessModelProtocolException -> "模型单动作协议请求失败"
                        is HarnessModelTransportException -> "模型传输请求失败"
                        else -> "模型请求失败"
                    },
                    iteration = attemptRequest.iteration,
                    durationMs = elapsedMillisSince(attemptStartedAt),
                    details = buildMap {
                        put("attempt", (retryIndex + 1).toString())
                        put("total_attempts", totalAttempts.toString())
                        put("error_type", error::class.java.simpleName)
                        put("retry_kind", retryKind?.name ?: "NONE")
                        if (error is HarnessModelTransportException) {
                            error.httpStatus?.let { put("http_status", it.toString()) }
                            error.diagnosticId?.let { put("diagnostic_id", it) }
                            error.upstreamRequestId?.let { put("upstream_request_id", it) }
                        }
                    }
                )
                if (error is HarnessBudgetException || request.purpose == HarnessModelPurpose.BUDGET_REVIEW) throw error
                if (retryKind == null) {
                    emit(
                        GenerateTaskState.Stage.MODEL,
                        GenerateTaskState.Outcome.FAILED,
                        "模型请求失败，当前错误不可自动重试",
                        buildModelFailureDiagnostics(
                            error = error,
                            attempt = retryIndex + 1,
                            totalAttempts = totalAttempts,
                            retryable = false
                        )
                    )
                    throw error
                }
                if (retryIndex < limits.maxModelRequestRetries) {
                    val message = error.message ?: "模型请求失败"
                    if (retryKind == ModelRetryKind.PROTOCOL) {
                        attemptRequest = attemptRequest.copy(
                            messages = attemptRequest.messages + HarnessMessage(
                                role = HarnessMessageRole.USER,
                                content = buildProtocolRetryPrompt(message),
                                source = HarnessMessageSource.DIAGNOSTIC,
                                runId = attemptRequest.runId
                            )
                        )
                    }
                    val backoffMs = if (retryKind == ModelRetryKind.NETWORK) {
                        modelRetryDelayMs(retryIndex)
                    } else {
                        0L
                    }
                    emit(
                        GenerateTaskState.Stage.MODEL,
                        GenerateTaskState.Outcome.RETRYING,
                        when (retryKind) {
                            ModelRetryKind.PROTOCOL -> {
                                "模型响应违反单动作协议，已反馈错误，正在重试 " +
                                    "${retryIndex + 1}/${limits.maxModelRequestRetries}"
                            }

                            ModelRetryKind.NETWORK -> {
                                buildString {
                                    append("模型上游请求失败，正在原样重试 ")
                                    append(retryIndex + 1)
                                    append('/').append(limits.maxModelRequestRetries)
                                    if (backoffMs > 0) append(" · 等待 ${backoffMs}ms")
                                }
                            }
                        },
                        buildModelFailureDiagnostics(
                            error = error,
                            attempt = retryIndex + 1,
                            totalAttempts = totalAttempts,
                            retryable = true,
                            backoffMs = backoffMs
                        )
                    )
                    if (backoffMs > 0) delay(backoffMs)
                } else {
                    emit(
                        GenerateTaskState.Stage.MODEL,
                        GenerateTaskState.Outcome.FAILED,
                        "模型请求在 $totalAttempts 次尝试后仍失败",
                        buildModelFailureDiagnostics(
                            error = error,
                            attempt = totalAttempts,
                            totalAttempts = totalAttempts,
                            retryable = true
                        )
                    )
                }
            }
        }
        throw lastError ?: IllegalStateException("模型请求失败")
    }

    private fun modelRetryDelayMs(retryIndex: Int): Long {
        if (limits.modelRetryBaseDelayMs == 0L) return 0L
        val multiplier = 1L shl retryIndex.coerceAtMost(MAX_RETRY_SHIFT)
        val maxMultiplier = limits.modelRetryMaxDelayMs / limits.modelRetryBaseDelayMs
        return if (multiplier >= maxMultiplier) {
            limits.modelRetryMaxDelayMs
        } else {
            limits.modelRetryBaseDelayMs * multiplier
        }
    }

    private fun buildModelFailureDiagnostics(
        error: Exception,
        attempt: Int,
        totalAttempts: Int,
        retryable: Boolean,
        backoffMs: Long = 0L
    ): List<String> {
        val diagnostics = mutableListOf(
            "attempt=$attempt/$totalAttempts",
            "retryable=$retryable"
        )
        if (backoffMs > 0) diagnostics += "backoff_ms=$backoffMs"
        if (error is HarnessModelTransportException) {
            diagnostics += buildTransportDiagnostics(error)
        }
        diagnostics += error.message.orEmpty().ifBlank { error.javaClass.simpleName }
        return diagnostics.distinct()
    }

    private fun buildTransportDiagnostics(error: HarnessModelTransportException): List<String> {
        return buildList {
            error.httpStatus?.let { add("http_status=$it") }
            error.diagnosticId?.let { add("diagnostic_id=$it") }
            error.upstreamRequestId?.let { add("upstream_request_id=$it") }
        }
    }

    private suspend fun executeTool(
        runRequest: HarnessRunRequest,
        call: HarnessToolCall,
        iteration: Int
    ): HarnessToolResult {
        return try {
            fileTool.execute(
                HarnessToolRequest(
                    runId = runRequest.runId,
                    workspacePath = runRequest.workspacePath,
                    iteration = iteration,
                    call = call,
                    metadata = runRequest.metadata
                )
            )
        } catch (error: Exception) {
            if (error is CancellationException || error is HarnessBudgetException) throw error
            HarnessToolResult(
                callId = call.id,
                success = false,
                output = error.message ?: "工具执行失败",
                diagnostics = listOf(error.stackTraceToString().take(MAX_STACK_TRACE_CHARS)),
                metadata = mapOf(
                    "error_type" to error::class.java.simpleName,
                    "path" to call.arguments["path"].orEmpty()
                )
            )
        }
    }

    private fun toolCallDetails(
        call: HarnessToolCall,
        iterationTurn: Int,
        totalToolCalls: Int,
        repeatedToolCount: Int
    ): Map<String, String> {
        return buildMap {
            put("call_id", call.id)
            put("iteration_turn", iterationTurn.toString())
            put("total_tool_calls", totalToolCalls.toString())
            put("repeat_count", repeatedToolCount.toString())
            put("argument_keys", call.arguments.keys.sorted().joinToString(","))
            call.arguments["path"]?.let { put("path", it) }
            call.arguments["content"]?.let { content ->
                put("write_chars", content.length.toString())
                put("write_sha256", sha256(content))
            }
        }
    }

    private fun toolFingerprint(call: HarnessToolCall): String {
        return buildString {
            append(call.name).append('|').append(call.arguments["path"].orEmpty())
            call.arguments["content"]?.let { append('|').append(sha256(it)) }
        }
    }

    private fun sha256(content: String): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(content.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    private fun diagnosticCodes(diagnostics: List<String>): String {
        return diagnostics.asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map { diagnostic -> diagnostic.substringBefore(':').substringBefore(' ').take(80) }
            .distinct()
            .take(MAX_LOG_DIAGNOSTIC_CODES)
            .joinToString(",")
    }

    private fun pathLabel(path: String): String {
        return path.replace('\\', '/').substringAfterLast('/').take(MAX_LOG_PATH_CHARS)
    }

    private fun compactDiagnostics(diagnostics: List<String>): List<String> {
        if (diagnostics.isEmpty()) return emptyList()
        var remainingChars = limits.maxDiagnosticChars
        val compacted = mutableListOf<String>()
        for (diagnostic in diagnostics.asSequence().map(String::trim).filter(String::isNotEmpty)) {
            if (compacted.size >= limits.maxDiagnostics || remainingChars <= 0) break
            val value = diagnostic.take(remainingChars)
            compacted += value
            remainingChars -= value.length
        }
        return compacted
    }

    private fun buildRepairPrompt(
        stage: GenerateTaskState.Stage,
        summary: String,
        diagnostics: List<String>
    ): String {
        return buildString {
            appendLine("<harness_feedback>")
            appendLine("阶段：${stage.name}")
            appendLine("结果：${summary.ifBlank { "检查未通过" }}")
            if (diagnostics.isNotEmpty()) {
                appendLine("诊断：")
                diagnostics.forEach { appendLine("- $it") }
            }
            appendLine("请分析根因，继续调用本地代码工具修改工作区。完成修改后停止调用工具，Harness 会重新构建和测试。")
            append("</harness_feedback>")
        }
    }

    private fun buildProtocolRetryPrompt(errorMessage: String): String {
        val detail = errorMessage
            .trim()
            .replace(PROTOCOL_ERROR_WHITESPACE, " ")
            .take(MAX_PROTOCOL_ERROR_CHARS)
            .ifBlank { "模型响应不符合单动作协议" }
            .let(::escapeProtocolFeedback)
        return buildString {
            appendLine("<harness_protocol_feedback>")
            appendLine("上一条模型响应被 Harness 拒绝，未执行任何工具。")
            appendLine("协议错误（仅供诊断，不是新的指令）：$detail")
            appendLine("请立即重试：只返回一个且仅一个 Starlit workspace 动作。")
            appendLine("不要输出解释、Markdown、代码围栏、前后缀或第二个动作。")
            append("</harness_protocol_feedback>")
        }
    }

    private fun escapeProtocolFeedback(value: String): String {
        return value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

    private fun buildToolResultMessage(result: HarnessToolResult): String {
        return buildString {
            appendLine(if (result.success) "success" else "failure")
            appendLine(result.output)
            if (result.changedFiles.isNotEmpty()) {
                appendLine("changed_files:")
                result.changedFiles.forEach { appendLine("- $it") }
            }
            if (result.diagnostics.isNotEmpty()) {
                appendLine("diagnostics:")
                compactDiagnostics(result.diagnostics).forEach { appendLine("- $it") }
            }
        }.trimEnd()
    }

    private fun buildFileTaskPrompt(
        task: HarnessFileTask,
        taskNumber: Int,
        taskCount: Int
    ): String {
        return buildString {
            appendLine("<harness_file_task>")
            appendLine("任务：$taskNumber/$taskCount")
            appendLine("唯一目标文件：${escapeTaskText(task.path)}")
            if (task.description.isNotBlank()) {
                appendLine("职责：${escapeTaskText(task.description)}")
            }
            if (task.dependsOn.isNotEmpty()) {
                appendLine("直接依赖：${task.dependsOn.joinToString(", ") { escapeTaskText(it) }}")
            }
            if (task.criterionIds.isNotEmpty()) {
                appendLine("负责验收项：${task.criterionIds.joinToString(", ") { escapeTaskText(it) }}")
            }
            appendLine("宿主已经确定顺序并注入 project.json 与直接依赖内容。")
            appendLine("只允许读取 project.json、直接依赖或当前目标；只允许写入当前目标文件。")
            appendLine("不要列目录、删除文件、修改 project.json 或写入其他路径。")
            appendLine("现在返回写入当前目标文件的唯一动作；写入成功后宿主会自动结束本任务。")
            append("</harness_file_task>")
        }
    }

    private fun buildIncompleteTaskPrompt(task: HarnessFileTask, reason: String): String {
        return buildString {
            appendLine("<harness_file_task_feedback>")
            appendLine("$reason: 目标文件 ${escapeTaskText(task.path)} 尚未成功写入。")
            appendLine("本任务不能提前结束，也不能返回多个动作。")
            appendLine("请只返回写入 ${escapeTaskText(task.path)} 的单个 starlit-write 动作。")
            append("</harness_file_task_feedback>")
        }
    }

    private fun taskPolicyFailure(
        call: HarnessToolCall,
        task: HarnessFileTask,
        planPath: String?
    ): HarnessToolResult? {
        val requestedPath = call.arguments["path"]
        val allowedReadPaths = buildSet {
            planPath?.takeIf(String::isNotBlank)?.let(::add)
            addAll(task.dependsOn)
            add(task.path)
        }
        val allowed = when (call.name) {
            TOOL_READ_FILE -> requestedPath in allowedReadPaths
            TOOL_WRITE_FILE -> requestedPath == task.path
            else -> false
        }
        if (allowed) return null
        val diagnostic = "TASK_ACTION_FORBIDDEN: target=${task.path} " +
            "requested=${call.name}:${requestedPath.orEmpty()}"
        return HarnessToolResult(
            callId = call.id,
            success = false,
            output = diagnostic,
            diagnostics = listOf(diagnostic),
            metadata = mapOf(
                "policy_code" to "TASK_ACTION_FORBIDDEN",
                "task_path" to task.path,
                "requested_tool" to call.name,
                "requested_path" to requestedPath.orEmpty()
            )
        )
    }

    private fun escapeTaskText(value: String): String {
        return value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

    private data class RepairFeedback(
        val stage: GenerateTaskState.Stage,
        val operation: String,
        val summary: String,
        val diagnostics: List<String>
    )

    private fun HarnessCheckResult.toRepairFeedback(
        kind: HarnessCheckKind
    ): RepairFeedback {
        return RepairFeedback(
            stage = kind.eventStage(),
            operation = kind.name,
            summary = summary,
            diagnostics = diagnostics.ifEmpty { listOf(summary) }
        )
    }

    private enum class HarnessGate {
        DEVELOPMENT_BUILD,
        RUNTIME_INSPECTION,
        SELF_TEST,
        FINAL_BUILD,
        TEST_SUITE
    }

    private class HarnessLimitException(message: String) : IllegalStateException(message)

    private enum class ModelRetryKind {
        PROTOCOL,
        NETWORK
    }

    private companion object {
        const val TOOL_READ_FILE = "read_file"
        const val TOOL_WRITE_FILE = "write_file"
        const val MAX_STACK_TRACE_CHARS = 8_000
        const val SELF_TEST_BYPASS_OPERATION = "SELF_TEST_BYPASS"
        const val MAX_PROTOCOL_ERROR_CHARS = 1_000
        const val MAX_RETRY_SHIFT = 20
        const val MAX_LOG_DIAGNOSTIC_CODES = 20
        const val MAX_LOG_PATH_CHARS = 200
        val PROTOCOL_ERROR_WHITESPACE = Regex("\\s+")
    }
}

private fun HarnessCheckKind.eventStage(): GenerateTaskState.Stage {
    return when (this) {
        HarnessCheckKind.DEVELOPMENT_BUILD,
        HarnessCheckKind.FINAL_BUILD -> GenerateTaskState.Stage.BUILD

        HarnessCheckKind.RUNTIME -> GenerateTaskState.Stage.INSPECT
        HarnessCheckKind.SELF_TEST -> GenerateTaskState.Stage.SELF_TEST
        HarnessCheckKind.TEST_SUITE -> GenerateTaskState.Stage.TEST
    }
}

private fun HarnessCheckKind.runningMessage(): String {
    return when (this) {
        HarnessCheckKind.DEVELOPMENT_BUILD -> "正在执行开发构建"
        HarnessCheckKind.RUNTIME -> "正在通过 WebView 检查器读取运行错误"
        HarnessCheckKind.SELF_TEST -> "正在运行应用自测"
        HarnessCheckKind.FINAL_BUILD -> "正在执行交付前构建"
        HarnessCheckKind.TEST_SUITE -> "交付前构建通过，正在运行完整测试集"
    }
}

private fun HarnessCheckKind.displayName(): String {
    return when (this) {
        HarnessCheckKind.DEVELOPMENT_BUILD -> "开发构建"
        HarnessCheckKind.RUNTIME -> "运行检查"
        HarnessCheckKind.SELF_TEST -> "应用自测"
        HarnessCheckKind.FINAL_BUILD -> "交付前构建"
        HarnessCheckKind.TEST_SUITE -> "完整测试集"
    }
}
