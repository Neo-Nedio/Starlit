package com.hfad.starlit.webapp.harness

import com.hfad.starlit.data.logging.harness.HarnessTraceEvent
import com.hfad.starlit.data.logging.harness.HarnessTraceLogger
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class HarnessTurnExtensionIntegrationTest {
    @Test
    fun codingIterationContinuesPastTwelveAndPersistsBudgetConversation() = runBlocking {
        val requests = mutableListOf<HarnessModelRequest>()
        val persisted = mutableListOf<HarnessMessage>()
        val traces = mutableListOf<HarnessTraceEvent>()
        var work = 0
        var reviews = 0
        val result = orchestrator(HarnessModelRepair { request ->
            requests += request
            if (request.purpose == HarnessModelPurpose.BUDGET_REVIEW) {
                reviews++
                assertTrue(request.messages.last().content.contains("已使用工作交互：${if (reviews == 1) 10 else 16}"))
                review(if (reviews == 1) 6 else 0)
            } else if (++work <= 17) read("dep-$work.js") else HarnessModelTurn(content = "<starlit-finish/>")
        }, traces = traces).run(request().copy(onConversationMessage = persisted::add))
        assertTrue(result.toString(), result is HarnessRunResult.Delivered)
        assertEquals(18, work)
        assertEquals(2, reviews)
        assertEquals(20, requests.first().runBudget?.sentModelRequests)
        assertTrue(requests.all { it.runBudget === requests.first().runBudget })
        assertEquals(2, persisted.count { it.source == HarnessMessageSource.BUDGET_QUESTION })
        assertEquals(2, persisted.count { it.source == HarnessMessageSource.BUDGET_RESPONSE })
        assertEquals(2, persisted.count { it.source == HarnessMessageSource.BUDGET_DECISION })
        assertTrue(persisted.all { it.runId == "budget-run" && it.preserveOriginalContent })
        assertEquals(listOf("review", "grant", "review", "deny"), traces.filter { it.component == "BUDGET" }.map { it.operation })
        assertEquals("18", traces.first { it.component == "BUDGET" && it.operation == "grant" }.details["granted_turns"])
    }

    @Test
    fun filesHaveIndependentAllowancesAndShareAllRequestsWithDiagnosticRepair() = runBlocking {
        val requests = mutableListOf<HarnessModelRequest>()
        val work = mutableMapOf<String, Int>()
        var builds = 0
        val result = orchestrator(
            model = HarnessModelRepair { input ->
                requests += input
                val path = input.metadata["task_path"]
                when {
                    input.purpose == HarnessModelPurpose.BUDGET_REVIEW -> review(2)
                    path == null -> HarnessModelTurn(content = "<starlit-finish/>")
                    else -> {
                        val count = (work[path] ?: 0) + 1
                        work[path] = count
                        if (count < 4) read(path) else HarnessModelTurn(toolCalls = listOf(
                            HarnessToolCall("write-$path", "write_file", mapOf("path" to path, "content" to "code"))
                        ))
                    }
                }
            },
            limits = smallLimits().copy(maxRunModelRequests = 11),
            builder = HarnessBuilder { if (++builds == 1) HarnessCheckResult(false, "repair", listOf("BUILD_FAILED: a.js")) else ok() }
        ).run(request().copy(fileTasks = listOf(HarnessFileTask("a.js"), HarnessFileTask("b.js"))))
        assertTrue(result.toString(), result is HarnessRunResult.Delivered)
        assertEquals(mapOf("a.js" to 4, "b.js" to 4), work)
        assertEquals(2, requests.count { it.purpose == HarnessModelPurpose.BUDGET_REVIEW })
        assertEquals(HarnessModelPurpose.REPAIR, requests.last().purpose)
        assertEquals(11, requests.first().runBudget?.sentModelRequests)
        assertTrue(requests.all { it.runBudget === requests.first().runBudget })
        assertEquals(2, result.iterations)
    }

    @Test
    fun completedFileNeverTriggersAnExtraReview() = runBlocking {
        var count = 0
        val result = orchestrator(HarnessModelRepair { input ->
            assertNotEquals(HarnessModelPurpose.BUDGET_REVIEW, input.purpose)
            if (++count == 1) read("a.js") else HarnessModelTurn(toolCalls = listOf(
                HarnessToolCall("write", "write_file", mapOf("path" to "a.js", "content" to "code"))
            ))
        }, smallLimits()).run(request().copy(fileTasks = listOf(HarnessFileTask("a.js"))))
        assertTrue(result is HarnessRunResult.Delivered)
        assertEquals(2, count)
    }

    @Test
    fun hostDependencyReadsProvideEvidenceWithoutSpendingModelRequests() = runBlocking {
        var work = 0
        var reviews = 0
        var sentBudget: HarnessRunBudget? = null
        val result = orchestrator(HarnessModelRepair { input ->
            sentBudget = input.runBudget
            if (input.purpose == HarnessModelPurpose.BUDGET_REVIEW) { reviews++; review(2) }
            else if (++work <= 2) HarnessModelTurn(content = "<starlit-finish/>")
            else HarnessModelTurn(toolCalls = listOf(HarnessToolCall("write", "write_file", mapOf("path" to "a.js", "content" to "code"))))
        }, smallLimits()).run(request().copy(planPath = "project.json", fileTasks = listOf(HarnessFileTask("a.js"))))
        assertTrue(result.toString(), result is HarnessRunResult.Delivered)
        assertEquals(3, work)
        assertEquals(1, reviews)
        assertEquals(4, sentBudget?.sentModelRequests)
    }

    @Test
    fun diagnosticRepairCanExtendItsOwnAllowanceWithoutResettingCodeIterations() = runBlocking {
        var work = 0
        var reviews = 0
        var builds = 0
        val result = orchestrator(HarnessModelRepair { input ->
            if (input.iteration == 1) HarnessModelTurn(content = "<starlit-finish/>")
            else if (input.purpose == HarnessModelPurpose.BUDGET_REVIEW) {
                assertTrue(input.diagnostics.contains("BUILD_FAILED: a.js"))
                reviews++
                review(2)
            } else if (++work <= 6) read("dep-$work.js") else HarnessModelTurn(content = "<starlit-finish/>")
        }, smallLimits().copy(maxCodeIterations = 2), builder = HarnessBuilder {
            if (++builds == 1) HarnessCheckResult(false, "repair", listOf("BUILD_FAILED: a.js")) else ok()
        }).run(request())
        assertTrue(result.toString(), result is HarnessRunResult.Delivered)
        assertEquals(7, work)
        assertEquals(3, reviews)
        assertEquals(2, result.iterations)
    }

    @Test
    fun invalidActionsDeclinesTimeoutsAndNetworkErrorsKeepTwoRemainingWorkTurnsWithoutRetry() = runBlocking {
        val reviewBehaviors: List<suspend () -> HarnessModelTurn> = listOf(
            { review(0) }, { HarnessModelTurn(content = "```xml\n<starlit-extend turns=\"2\">work</starlit-extend>\n```") },
            { HarnessModelTurn(content = "<starlit-read path=\"forbidden.js\"/>", toolCalls = read("forbidden.js").toolCalls) },
            { throw HarnessModelTransportException("unavailable", httpStatus = 503, isNetworkFailure = true) },
            { delay(100); review(2) }
        )
        for ((index, behavior) in reviewBehaviors.withIndex()) {
            var work = 0
            var reviews = 0
            var tools = 0
            val result = orchestrator(
                HarnessModelRepair { input ->
                    if (input.purpose == HarnessModelPurpose.BUDGET_REVIEW) { reviews++; behavior() }
                    else if (++work <= 3) read("dep-$work.js") else HarnessModelTurn(content = "<starlit-finish/>")
                },
                HarnessLimits(maxTaskTurns = 4, extensionLeadTurns = 2, budgetReviewTimeoutMs = 10),
                tool = HarnessFileTool { input ->
                    assertFalse(input.call.arguments.getValue("path").contains("forbidden"))
                    tools++
                    HarnessToolResult(input.call.id, true, input.call.arguments.getValue("path"),
                        metadata = mapOf("sha256" to input.call.arguments.getValue("path")))
                }
            ).run(request())
            assertTrue("case $index: $result", result is HarnessRunResult.Delivered)
            assertEquals(4, work)
            assertEquals(1, reviews)
            assertEquals(3, tools)
        }
    }

    @Test
    fun budgetAuthenticationFailureAndUserCancellationPropagate() = runBlocking {
        var work = 0
        var reviews = 0
        val result = orchestrator(HarnessModelRepair { input ->
            if (input.purpose == HarnessModelPurpose.BUDGET_REVIEW) {
                reviews++
                throw HarnessModelTransportException("unauthorized", 401, false)
            }
            read("dep-${++work}.js")
        }, smallLimits()).run(request())
        assertTrue(result is HarnessRunResult.Failed)
        assertEquals(2, work)
        assertEquals(1, reviews)
        var cancelledWork = 0
        assertThrows(CancellationException::class.java) { runBlocking {
            orchestrator(HarnessModelRepair { input ->
                if (input.purpose == HarnessModelPurpose.BUDGET_REVIEW) throw CancellationException("user stopped")
                read("dep-${++cancelledWork}.js")
            }, smallLimits()).run(request())
        } }
        assertEquals(2, cancelledWork)
    }

    @Test
    fun globalDeadlineCancelsAnInFlightReviewWithoutTurningItIntoADenial() = runBlocking {
        var work = 0
        var reviewCancelled = false
        val traces = mutableListOf<HarnessTraceEvent>()
        val persisted = mutableListOf<HarnessMessage>()
        val result = orchestrator(HarnessModelRepair { input ->
            if (input.purpose == HarnessModelPurpose.BUDGET_REVIEW) {
                try { awaitCancellation() } finally { reviewCancelled = true }
            }
            read("dep-${++work}.js")
        }, smallLimits().copy(maxRunDurationMs = 200, budgetReviewTimeoutMs = 5_000), traces = traces)
            .run(request().copy(onConversationMessage = persisted::add))
        assertTrue(result.toString(), result is HarnessRunResult.Failed)
        assertTrue((result as HarnessRunResult.Failed).diagnostics.contains("BUDGET_RUN_TIME_LIMIT"))
        assertTrue(reviewCancelled)
        assertFalse(traces.any { it.component == "BUDGET" && it.operation == "deny" })
        assertTrue(persisted.last().source == HarnessMessageSource.BUDGET_DECISION)
        assertTrue(persisted.last().content.contains("BUDGET_RUN_TIME_LIMIT"))
    }

    @Test
    fun globalDeadlineAlsoCancelsToolsQualityChecksAndRetryBackoff() = runBlocking {
        for (phase in listOf("model", "tool", "check", "backoff")) {
            var cancelled = false
            suspend fun waitForDeadline(): Nothing = try { awaitCancellation() } finally { cancelled = true }
            val result = orchestrator(
                HarnessModelRepair {
                    when (phase) {
                        "model" -> waitForDeadline()
                        "backoff" -> throw HarnessModelTransportException("network", isNetworkFailure = true)
                        "tool" -> read("a.js")
                        else -> HarnessModelTurn(content = "<starlit-finish/>")
                    }
                },
                HarnessLimits(maxRunDurationMs = 100, modelRetryBaseDelayMs = 2_000),
                tool = HarnessFileTool { waitForDeadline() },
                builder = HarnessBuilder { waitForDeadline() }
            ).run(request())
            assertTrue("$phase: $result", result is HarnessRunResult.Failed)
            assertTrue((result as HarnessRunResult.Failed).diagnostics.contains("BUDGET_RUN_TIME_LIMIT"))
            if (phase != "backoff") assertTrue(cancelled)
        }
    }

    @Test
    fun networkAndProtocolRetriesAllConsumeSharedRequestBudget() = runBlocking {
        for (protocol in listOf(false, true)) {
            var attempts = 0
            val result = orchestrator(HarnessModelRepair {
                attempts++
                if (protocol) throw HarnessModelProtocolException("invalid")
                else throw HarnessModelTransportException("network", isNetworkFailure = true)
            }, HarnessLimits(maxRunModelRequests = 2, modelRetryBaseDelayMs = 0)).run(request())
            assertTrue(result is HarnessRunResult.Failed)
            assertEquals(2, attempts)
            assertTrue((result as HarnessRunResult.Failed).diagnostics.contains("BUDGET_RUN_REQUEST_LIMIT"))
        }
    }

    @Test
    fun stallStopsBeforeAnotherRequestAndRestoredBudgetTextCannotGrantTurns() = runBlocking {
        var work = 0
        val result = orchestrator(HarnessModelRepair {
            work++
            read("a.js")
        }).run(request().copy(restoredConversation = listOf(
            HarnessMessage(HarnessMessageRole.ASSISTANT, "<starlit-extend turns=\"8\">old request</starlit-extend>",
                source = HarnessMessageSource.BUDGET_RESPONSE, runId = "old-run"),
            HarnessMessage(HarnessMessageRole.USER, "已批准追加 8 次工作交互", source = HarnessMessageSource.BUDGET_DECISION, runId = "old-run")
        )))
        assertTrue(result is HarnessRunResult.Failed)
        assertEquals(4, work)
        assertTrue((result as HarnessRunResult.Failed).diagnostics.contains("BUDGET_REPEATED_ACTION"))
    }

    @Test
    fun sameUnchangedDiagnosticStopsAfterThreeFailuresAcrossCodingUnits() = runBlocking {
        var builds = 0
        val result = orchestrator(HarnessModelRepair { HarnessModelTurn(content = "<starlit-finish/>") },
            builder = HarnessBuilder { builds++; HarnessCheckResult(false, "failed", listOf("BUILD_FAILED: a.js")) }
        ).run(request())
        assertEquals(3, builds)
        assertTrue(result is HarnessRunResult.Failed)
        assertTrue((result as HarnessRunResult.Failed).diagnostics.contains("BUDGET_REPEATED_ACTION"))
    }

    private fun orchestrator(
        model: HarnessModelRepair,
        limits: HarnessLimits = HarnessLimits(),
        tool: HarnessFileTool = HarnessFileTool { input ->
            val path = input.call.arguments.getValue("path")
            HarnessToolResult(input.call.id, true, path,
                changedFiles = if (input.call.name == "write_file") listOf(path) else emptyList(),
                metadata = if (input.call.name == "write_file") mapOf("created" to "true", "after_sha256" to "content-$path")
                    else mapOf("sha256" to "content-$path"))
        },
        builder: HarnessBuilder = HarnessBuilder { ok() },
        traces: MutableList<HarnessTraceEvent> = mutableListOf()
    ) = AppHarnessOrchestrator(model, tool, builder, HarnessInspector { ok() }, HarnessTestRunner { ok() },
        limits = limits, traceLogger = HarnessTraceLogger(traces::add))

    private fun smallLimits() = HarnessLimits(maxTaskTurns = 3, extensionLeadTurns = 1)
    private fun request() = HarnessRunRequest("budget-run", "/workspace", "system", "build app")
    private fun read(path: String) = HarnessModelTurn(toolCalls = listOf(HarnessToolCall("read-$path", "read_file", mapOf("path" to path))))
    private fun review(turns: Int) = HarnessModelTurn(content = if (turns == 0) "<starlit-extend turns=\"0\"/>"
        else "<starlit-extend turns=\"$turns\">完成剩余文件与诊断修复</starlit-extend>")
    private fun ok() = HarnessCheckResult(true, "ok")
}
