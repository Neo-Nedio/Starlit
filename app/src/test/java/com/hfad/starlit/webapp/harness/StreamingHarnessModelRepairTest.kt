package com.hfad.starlit.webapp.harness

import com.google.gson.Gson
import com.hfad.starlit.chat.context.ContextBudgetExceededException
import com.hfad.starlit.chat.context.ContextTokenCounter
import com.hfad.starlit.data.logging.chat.HarnessConversationStore
import com.hfad.starlit.data.logging.harness.HarnessTraceEvent
import com.hfad.starlit.data.logging.harness.HarnessTraceLogger
import com.hfad.starlit.data.api.chat.model.ChatCallConfig
import com.hfad.starlit.data.api.chat.model.ChatRequest
import com.hfad.starlit.data.api.chat.service.StreamingApiService
import com.hfad.starlit.data.database.provider.ProviderEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class StreamingHarnessModelRepairTest {

    @Test
    fun parsesWriteAndPreservesRawBody() {
        val body = """

            <!doctype html>
            <html><body data-value="a & b">Hello</body></html>

        """.trimIndent()

        val turn = HarnessSingleActionProtocol.parse(
            "<starlit-write path=\"app/index.html\">$body</starlit-write>",
            callId = "call-1"
        )

        val call = turn.toolCalls.single()
        assertEquals("call-1", call.id)
        assertEquals("write_file", call.name)
        assertEquals("app/index.html", call.arguments["path"])
        assertEquals(body, call.arguments["content"])
        assertTrue(turn.content.isEmpty())
    }

    @Test
    fun parsesReadListDeleteAndFinishActions() {
        val read = HarnessSingleActionProtocol.parse(
            "<starlit-read path=\"src/app.js\"/>",
            "read-1"
        )
        val list = HarnessSingleActionProtocol.parse(
            "<starlit-list path=\".\" />",
            "list-1"
        )
        val delete = HarnessSingleActionProtocol.parse(
            "<starlit-delete path=\"src/old.js\"/>",
            "delete-1"
        )
        val finish = HarnessSingleActionProtocol.parse("<starlit-finish />", "finish-1")

        assertEquals("read_file", read.toolCalls.single().name)
        assertEquals("src/app.js", read.toolCalls.single().arguments["path"])
        assertEquals("list_files", list.toolCalls.single().name)
        assertEquals(".", list.toolCalls.single().arguments["path"])
        assertEquals("delete_file", delete.toolCalls.single().name)
        assertEquals("src/old.js", delete.toolCalls.single().arguments["path"])
        assertTrue(finish.toolCalls.isEmpty())
        assertEquals("<starlit-finish/>", finish.content)
    }

    @Test
    fun decodesSupportedEntitiesInPath() {
        val turn = HarnessSingleActionProtocol.parse(
            "<starlit-read path=\"docs/a&amp;b.txt\"/>",
            "read-1"
        )

        assertEquals("docs/a&b.txt", turn.toolCalls.single().arguments["path"])
    }

    @Test
    fun rejectsProseMultipleActionsAndUnsafePaths() {
        assertThrows(HarnessModelProtocolException::class.java) {
            HarnessSingleActionProtocol.parse(
                "I will read it. <starlit-read path=\"app.html\"/>",
                "call-1"
            )
        }
        assertThrows(HarnessModelProtocolException::class.java) {
            HarnessSingleActionProtocol.parse(
                "<starlit-read path=\"a\"/><starlit-read path=\"b\"/>",
                "call-2"
            )
        }
        assertThrows(HarnessModelProtocolException::class.java) {
            HarnessSingleActionProtocol.parse(
                "<starlit-delete path=\"../outside.html\"/>",
                "call-3"
            )
        }
        assertThrows(HarnessModelProtocolException::class.java) {
            HarnessSingleActionProtocol.parse(
                "<starlit-write path=\"app.html\">x<starlit-finish/></starlit-write>",
                "call-4"
            )
        }
        assertThrows(HarnessModelProtocolException::class.java) {
            HarnessSingleActionProtocol.parse(
                "<starlit-read path=\"src/./app.js\"/>",
                "call-5"
            )
        }
    }

    @Test
    fun compactsWriteBodiesInAssistantHistory() {
        val originalBody = "x".repeat(4_096)
        val apiMessages = HarnessSingleActionProtocol.toApiMessages(
            listOf(
                HarnessMessage(HarnessMessageRole.SYSTEM, "system"),
                HarnessMessage(HarnessMessageRole.USER, "build"),
                HarnessMessage(
                    role = HarnessMessageRole.ASSISTANT,
                    content = "",
                    toolCalls = listOf(
                        HarnessToolCall(
                            id = "write-1",
                            name = "write_file",
                            arguments = mapOf(
                                "path" to "index.html",
                                "content" to originalBody
                            )
                        )
                    )
                ),
                HarnessMessage(
                    role = HarnessMessageRole.TOOL,
                    content = "success",
                    toolCallId = "write-1",
                    toolName = "write_file"
                )
            )
        )

        val assistantHistory = apiMessages.first { it.role == "assistant" }.content as String
        assertTrue(assistantHistory.contains("<starlit-history-omitted chars=\"4096\""))
        assertTrue(assistantHistory.contains("sha256=\""))
        assertFalse(assistantHistory.contains(originalBody))
        assertTrue((apiMessages.first().content as String).contains("exactly one action"))
        assertTrue(
            (apiMessages.last().content as String).contains(
                "<starlit-tool-result call-id=\"write-1\" name=\"write_file\">"
            )
        )
    }

    @Test
    fun streamsThinkingReportsProgressAndUsesMaxTokens() = runBlocking {
        var capturedRequest: ChatRequest? = null
        val thinking = mutableListOf<String>()
        val progress = mutableListOf<HarnessModelStreamProgress>()
        val repair = StreamingHarnessModelRepair(
            config = testConfig(),
            maxTokens = 12_345,
            onThinking = thinking::add,
            onProgress = progress::add,
            streamChatCompletion = { _, request ->
                capturedRequest = request
                events(
                    StreamingApiService.StreamEvent.Start,
                    StreamingApiService.StreamEvent.Thinking("checking"),
                    StreamingApiService.StreamEvent.Content("<starlit-read "),
                    StreamingApiService.StreamEvent.Content("path=\"index.html\"/>"),
                    StreamingApiService.StreamEvent.Done
                )
            }
        )

        val turn = repair.requestTurn(modelRequest())

        assertEquals(12_345, capturedRequest?.maxTokens)
        assertEquals(listOf("checking"), thinking)
        assertEquals("read_file", turn.toolCalls.single().name)
        assertEquals(
            listOf(
                HarnessModelStreamPhase.STARTED,
                HarnessModelStreamPhase.THINKING,
                HarnessModelStreamPhase.RECEIVING,
                HarnessModelStreamPhase.RECEIVING,
                HarnessModelStreamPhase.COMPLETED
            ),
            progress.map(HarnessModelStreamProgress::phase)
        )
        assertEquals("<starlit-read path=\"index.html\"/>".length, progress.last().receivedChars)
    }

    @Test
    fun transportErrorsAreThrownAndReported() = runBlocking {
        val progress = mutableListOf<HarnessModelStreamProgress>()
        val repair = StreamingHarnessModelRepair(
            config = testConfig(),
            onProgress = progress::add,
            streamChatCompletion = { _, _ ->
                events(
                    StreamingApiService.StreamEvent.Start,
                    StreamingApiService.StreamEvent.Error("unauthorized")
                )
            }
        )

        val error = assertThrows(HarnessModelTransportException::class.java) {
            runBlocking { repair.requestTurn(modelRequest()) }
        }
        assertFalse(error.isNetworkFailure)
        assertEquals(HarnessModelStreamPhase.FAILED, progress.last().phase)
        assertEquals("unauthorized", progress.last().error)
    }

    @Test
    fun retryableHttpErrorsPreserveRequestDiagnostics() = runBlocking {
        val repair = StreamingHarnessModelRepair(
            config = testConfig(),
            streamChatCompletion = { _, _ ->
                events(
                    StreamingApiService.StreamEvent.Error(
                        message = "请求失败 (502) upstream_error",
                        httpStatus = 502,
                        retryable = true,
                        diagnosticId = "mt-trace-1",
                        upstreamRequestId = "provider-request-1"
                    )
                )
            }
        )

        val error = assertThrows(HarnessModelTransportException::class.java) {
            runBlocking { repair.requestTurn(modelRequest()) }
        }

        assertTrue(error.isNetworkFailure)
        assertEquals(502, error.httpStatus)
        assertEquals("mt-trace-1", error.diagnosticId)
        assertEquals("provider-request-1", error.upstreamRequestId)
    }

    @Test
    fun structuredHttpStatusControlsDefaultRetryClassification() {
        assertTrue(
            HarnessModelTransportException(
                message = "gateway unavailable",
                httpStatus = 502
            ).isNetworkFailure
        )
        assertFalse(
            HarnessModelTransportException(
                message = "unauthorized",
                httpStatus = 401
            ).isNetworkFailure
        )
    }

    @Test
    fun belowThresholdSendsCompleteOriginalHistoryAndTracesSameApiEstimate() = runBlocking {
        val history = action("write", "write_file", "cart.js", "x".repeat(2_000))
        val input = modelRequest().copy(messages = modelRequest().messages + history)
        val requests = mutableListOf<ChatRequest>()
        val traces = mutableListOf<HarnessTraceEvent>()
        capturingRepair(requests, traces).requestTurn(input)
        val expected = HarnessSingleActionProtocol.toApiMessages(input.messages.map {
            it.copy(preserveOriginalContent = true)
        })
        assertEquals(expected, requests.single().messages)
        val trace = traces.single { it.component == "MODEL_CONTEXT" }
        assertEquals(ContextTokenCounter.estimateApiMessages(expected).toString(), trace.details["input_tokens_before"])
        assertEquals("0", trace.details["input_tokens_saved"])
    }

    @Test
    fun restoredLongHistoryCompactsWritesPreservingConstraintsDependenciesAndDiagnosticsAndJsonl() = runBlocking {
        val workspace = Files.createTempDirectory("harness-context").toFile()
        try {
            workspace.resolve("cart.js").writeText("function checkout() { return 'current'; }")
            val body = "old implementation ".repeat(7_000)
            val old = listOf(HarnessMessage(HarnessMessageRole.USER, "checkout() 的调用方式保持原样")) +
                action("write", "write_file", "cart.js", body) +
                listOf(HarnessMessage(HarnessMessageRole.ASSISTANT, "cart.js 决策：继续使用 checkout()"))
            val current = listOf(
                HarnessMessage(HarnessMessageRole.USER, "修复 cart.js 结算跳转", source = HarnessMessageSource.USER_INPUT),
                HarnessMessage(HarnessMessageRole.USER, "验收：结算跳转到付款页", source = HarnessMessageSource.HOST_TASK)
            ) + action("host-plan", "read_file", "project.json", "project contract", HarnessMessageSource.HOST_CONTEXT) +
                action("host-dep", "read_file", "router.js", "export function route() {}", HarnessMessageSource.HOST_CONTEXT) +
                listOf(HarnessMessage(HarnessMessageRole.USER, "CHECKOUT_ROUTE_FAILED: cart.js", source = HarnessMessageSource.DIAGNOSTIC)) +
                action("failed", "read_file", "cart.js", "CHECKOUT_ROUTE_FAILED", success = false)
            val input = modelRequest().copy(
                messages = listOf(HarnessMessage(HarnessMessageRole.SYSTEM, "system")) + old + current,
                diagnostics = listOf("CHECKOUT_ROUTE_FAILED"),
                context = HarnessRequestContext(workspace.path, 1 + old.size, listOf("cart.js"), listOf("project.json", "router.js"))
            )
            val jsonl = workspace.resolve("history.jsonl")
            jsonl.writeText(old.joinToString("\n") { Gson().toJson(it) } + "\n")
            val storedBefore = jsonl.readText()
            val requests = mutableListOf<ChatRequest>()
            val traces = mutableListOf<HarnessTraceEvent>()
            capturingRepair(requests, traces, maxTokens = 8_000).requestTurn(input)
            val sent = requests.single().messages.joinToString("\n") { it.content.toString() }
            assertTrue(sent.contains("starlit-history-omitted"))
            assertTrue(sent.contains("checkout() 的调用方式保持原样"))
            assertTrue(sent.contains("cart.js 决策"))
            assertTrue(sent.contains("project contract"))
            assertTrue(sent.contains("export function route() {}"))
            assertTrue(sent.contains("CHECKOUT_ROUTE_FAILED"))
            assertTrue(sent.contains("验收：结算跳转到付款页"))
            assertFalse(sent.contains(body))
            assertEquals(body, input.messages[2].toolCalls.single().arguments["content"])
            assertEquals(storedBefore, jsonl.readText())
            val reloaded = HarnessConversationStore.readMessages(jsonl)
            assertEquals(body, reloaded[1].toolCalls.single().arguments["content"])
            assertTrue(reloaded.all { it.preserveOriginalContent })
            assertEquals(null, reloaded.first().source)
            val trace = traces.single { it.component == "MODEL_CONTEXT" }
            val after = ContextTokenCounter.estimateApiMessages(requests.single().messages)
            assertEquals(after.toString(), trace.details["input_tokens_after"])
            assertTrue(trace.details.getValue("input_tokens_saved").toInt() > 40_000)
            assertEquals(8_000, requests.single().maxTokens)
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun pairedReadsDeduplicateByPathAndContentAcrossReusedIdsAndKeepEvidenceOrder() = runBlocking {
        val old = action("host-read-1-1", "read_file", "cart.js", "VERSION_ONE") +
            listOf(HarnessMessage(HarnessMessageRole.USER, "VERSION_ONE 原始诊断", source = HarnessMessageSource.DIAGNOSTIC)) +
            action("host-read-1-1", "read_file", "cart.js", "VERSION_TWO") +
            action("host-read-1-1", "read_file", "cart.js", "VERSION_ONE")
        val messages = modelRequest().messages.take(1) + old + modelRequest().messages.last()
        val input = modelRequest().copy(messages = messages, context = HarnessRequestContext(currentTaskStartIndex = messages.lastIndex))
        val prepared = HarnessContextCompressor(com.hfad.starlit.chat.context.ModelRequestBudget(
            testConfig(), 32_000, 4_096, 4_096
        )).prepare(input, tighterTargetTokens = 20_000)
        val sent = prepared.messages.joinToString("\n") { it.content.toString() }
        assertEquals(2, Regex("starlit-tool-result call-id=").findAll(sent).count())
        assertTrue(sent.indexOf("VERSION_ONE 原始诊断") < sent.indexOf("VERSION_TWO"))
        assertTrue(sent.indexOf("VERSION_TWO") < sent.lastIndexOf("VERSION_ONE"))
        assertEquals(1, prepared.processedBlocks)
    }

    @Test
    fun ambiguousCrossRunToolPairIsProtectedAndFailsLocallyInsteadOfDroppingBody() {
        val pair = action("reused", "write_file", "cart.js", "x".repeat(80_000))
        val input = modelRequest().copy(messages = modelRequest().messages + listOf(
            pair[0].copy(runId = "first"), pair[1].copy(runId = "second")
        ))
        val requests = mutableListOf<ChatRequest>()
        assertThrows(ContextBudgetExceededException::class.java) {
            runBlocking { capturingRepair(requests).requestTurn(input) }
        }
        assertTrue(requests.isEmpty())
    }

    @Test
    fun successfulLatestWriteMayOmitItsBodyWhilePreservingTheAwaitedToolResult() = runBlocking {
        val workspace = Files.createTempDirectory("harness-latest-write").toFile()
        try {
            val body = "const item = 1;\n".repeat(8_000)
            workspace.resolve("cart.js").writeText(body)
            val messages = modelRequest().messages + action("latest-write", "write_file", "cart.js", body)
            val requests = mutableListOf<ChatRequest>()
            capturingRepair(requests, maxTokens = 8_000).requestTurn(modelRequest().copy(
                messages = messages, context = HarnessRequestContext(workspace.path, 1, listOf("cart.js"))
            ))
            val sent = requests.single().messages.joinToString("\n") { it.content.toString() }
            assertTrue(sent.contains("starlit-history-omitted"))
            assertTrue(sent.contains("starlit-tool-result call-id=\"latest-write\""))
            assertFalse(sent.contains(body))
            assertEquals(8_000, requests.single().maxTokens)
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun obsoleteWriteWithoutReadableWorkspaceFileIsEvictedAsACompleteAction() = runBlocking {
        val old = action("obsolete-write", "write_file", "deleted.js", "x".repeat(100_000))
        val messages = modelRequest().messages.take(1) + old + modelRequest().messages.last()
        val requests = mutableListOf<ChatRequest>()
        capturingRepair(requests).requestTurn(modelRequest().copy(
            messages = messages, context = HarnessRequestContext(currentTaskStartIndex = messages.lastIndex)
        ))
        val sent = requests.single().messages.joinToString("\n") { it.content.toString() }
        assertFalse(sent.contains("deleted.js"))
        assertFalse(sent.contains("obsolete-write"))
        assertFalse(sent.contains("<starlit-history-omitted chars="))
        assertTrue(sent.contains("build an app"))
    }

    @Test
    fun duplicateCurrentDependencyKeepsOnlyTheLatestEquivalentCompleteRead() {
        val messages = modelRequest().messages +
            action("host", "read_file", "router.js", "current source", HarnessMessageSource.HOST_CONTEXT) +
            action("model", "read_file", "router.js", "current source")
        val prepared = HarnessContextCompressor(com.hfad.starlit.chat.context.ModelRequestBudget(
            testConfig(), 32_000, 4_096, 4_096
        )).prepare(modelRequest().copy(
            messages = messages, context = HarnessRequestContext(currentTaskStartIndex = 1, dependencyPaths = listOf("router.js"))
        ), tighterTargetTokens = 20_000)
        val sent = prepared.messages.joinToString("\n") { it.content.toString() }
        assertFalse(sent.contains("call-id=\"host\""))
        assertTrue(sent.contains("call-id=\"model\""))
        assertTrue(sent.contains("current source"))
    }

    @Test
    fun mandatoryInputAboveTargetButWithinBudgetStillSendsWithoutReducingOutput() = runBlocking {
        val requests = mutableListOf<ChatRequest>()
        val input = modelRequest().copy(messages = listOf(
            HarnessMessage(HarnessMessageRole.SYSTEM, "system"),
            HarnessMessage(HarnessMessageRole.USER, "requirement ".repeat(1_250))
        ))
        capturingRepair(requests, maxTokens = 1_000, config = testConfig().copy(contextWindowTokens = 10_000)).requestTurn(input)
        val sent = requests.single()
        val estimate = ContextTokenCounter.estimateApiMessages(sent.messages)
        assertTrue(estimate > (10_000 - 625 - 1_000) * 65 / 100)
        assertTrue(estimate <= 10_000 - 625 - 1_000)
        assertEquals(1_000, sent.maxTokens)
    }

    @Test
    fun requiredInputAndMinimumOutputOverflowMakesZeroProviderRequests() {
        val requests = mutableListOf<ChatRequest>()
        val input = modelRequest().copy(messages = listOf(
            HarnessMessage(HarnessMessageRole.SYSTEM, "system"),
            HarnessMessage(HarnessMessageRole.USER, "x".repeat(20_000))
        ))
        val failure = assertThrows(ContextBudgetExceededException::class.java) {
            runBlocking {
                capturingRepair(requests, maxTokens = 8_000, config = testConfig().copy(contextWindowTokens = 10_000)).requestTurn(input)
            }
        }
        assertTrue(requests.isEmpty())
        assertTrue(failure.availableOutputTokens < failure.minimumOutputTokens)
        assertTrue(failure.message.orEmpty().contains("主要占用项"))
    }

    @Test
    fun reducedOutputReplaysACompleteLargeFileActionAndHonorsUserAndModelLimits() = runBlocking {
        val requests = mutableListOf<ChatRequest>()
        val body = "const checkout = () => 1;\n".repeat(300)
        val repair = StreamingHarnessModelRepair(
            config = testConfig().copy(contextWindowTokens = 20_000),
            contextTokenLimit = 10_000,
            maxTokens = 8_000,
            streamChatCompletion = { _, request ->
                requests += request
                assertTrue(ContextTokenCounter.estimateText(body) < request.maxTokens)
                events(StreamingApiService.StreamEvent.Content("<starlit-write path=\"cart.js\">$body</starlit-write>"), StreamingApiService.StreamEvent.Done)
            }
        )
        val turn = repair.requestTurn(modelRequest().copy(messages = listOf(
            HarnessMessage(HarnessMessageRole.SYSTEM, "system"),
            HarnessMessage(HarnessMessageRole.USER, "x".repeat(9_000))
        )))
        assertEquals(body, turn.toolCalls.single().arguments["content"])
        val sent = requests.single()
        assertTrue(sent.maxTokens in 4_096 until 8_000)
        assertEquals(10_000, ContextTokenCounter.estimateApiMessages(sent.messages) + sent.maxTokens + 625)

        val capped = mutableListOf<ChatRequest>()
        capturingRepair(capped, maxTokens = 32_000, config = testConfig().copy(maxOutputTokens = 2_048)).requestTurn(modelRequest())
        assertEquals(2_048, capped.single().maxTokens)
    }

    @Test
    fun explicitProviderInputLimitRetriesOnlyOnceWithStrictlySmallerHistory() = runBlocking {
        val requests = mutableListOf<ChatRequest>()
        val old = action("old-read", "read_file", "unrelated.js", "x".repeat(8_000))
        val messages = modelRequest().messages.take(1) + old + modelRequest().messages.last()
        val input = modelRequest().copy(messages = messages, context = HarnessRequestContext(currentTaskStartIndex = messages.lastIndex))
        val repair = StreamingHarnessModelRepair(
            config = testConfig(),
            streamChatCompletion = { _, request ->
                requests += request
                events(StreamingApiService.StreamEvent.Error(
                    message = "context_length_exceeded attempt ${requests.size}", httpStatus = 400,
                    upstreamRequestId = "provider-${requests.size}", diagnosticId = "diag-${requests.size}"
                ))
            }
        )
        val failure = assertThrows(HarnessModelTransportException::class.java) {
            runBlocking { repair.requestTurn(input) }
        }
        assertEquals(2, requests.size)
        assertTrue(ContextTokenCounter.estimateApiMessages(requests[1].messages) < ContextTokenCounter.estimateApiMessages(requests[0].messages))
        assertTrue(requests[1].messages.any { it.content == "build an app" })
        assertFalse(failure.isNetworkFailure)
        assertEquals("provider-2", failure.upstreamRequestId)
        assertTrue(failure.message.orEmpty().contains("attempt 1"))
        assertTrue(failure.message.orEmpty().contains("本地输入估算"))
    }

    @Test
    fun providerInputLimitDoesNotRetryWhenOnlyMandatoryMessagesRemain() {
        var calls = 0
        val repair = StreamingHarnessModelRepair(config = testConfig(), streamChatCompletion = { _, _ ->
            calls++
            events(StreamingApiService.StreamEvent.Error("maximum context length exceeded", httpStatus = 400))
        })
        assertThrows(HarnessModelTransportException::class.java) { runBlocking { repair.requestTurn(modelRequest()) } }
        assertEquals(1, calls)
    }

    @Test
    fun explicitOutputTruncationDiscardsEvenAParseableWriteBeforeReturningAnAction() {
        listOf("length", "max_tokens", "max_output_tokens").forEach { reason ->
            val progress = mutableListOf<HarnessModelStreamProgress>()
            val repair = StreamingHarnessModelRepair(
                config = testConfig(), onProgress = progress::add,
                streamChatCompletion = { _, request ->
                    request.finishReasonListener?.invoke(reason)
                    events(StreamingApiService.StreamEvent.Content("<starlit-write path=\"cart.js\">partial</starlit-write>"), StreamingApiService.StreamEvent.Done)
                }
            )
            val failure = assertThrows(HarnessModelOutputTruncatedException::class.java) { runBlocking { repair.requestTurn(modelRequest()) } }
            assertEquals(reason, failure.finishReason)
            assertEquals(HarnessModelStreamPhase.FAILED, progress.last().phase)
        }
    }

    private fun capturingRepair(
        requests: MutableList<ChatRequest>,
        traces: MutableList<HarnessTraceEvent> = mutableListOf(),
        maxTokens: Int = 4_096,
        config: ChatCallConfig = testConfig()
    ) = StreamingHarnessModelRepair(
        config = config, maxTokens = maxTokens, traceLogger = HarnessTraceLogger(traces::add),
        streamChatCompletion = { _, request ->
            requests += request
            events(StreamingApiService.StreamEvent.Content("<starlit-finish/>"), StreamingApiService.StreamEvent.Done)
        }
    )

    private fun action(
        id: String, name: String, path: String, body: String,
        source: HarnessMessageSource? = null, success: Boolean = true
    ): List<HarnessMessage> {
        val arguments = if (name == "write_file") mapOf("path" to path, "content" to body) else mapOf("path" to path)
        return listOf(
            HarnessMessage(HarnessMessageRole.ASSISTANT, "", toolCalls = listOf(HarnessToolCall(id, name, arguments)), source = source),
            HarnessMessage(HarnessMessageRole.TOOL, (if (success) "success\n" else "failure\n") + body.takeIf { name != "write_file" }.orEmpty(), toolCallId = id, toolName = name, source = source)
        )
    }

    private fun modelRequest(): HarnessModelRequest {
        return HarnessModelRequest(
            runId = "run-1",
            purpose = HarnessModelPurpose.INITIAL,
            iteration = 1,
            messages = listOf(
                HarnessMessage(HarnessMessageRole.SYSTEM, "system"),
                HarnessMessage(HarnessMessageRole.USER, "build an app")
            )
        )
    }

    private fun testConfig(): ChatCallConfig {
        return ChatCallConfig(
            baseUrl = "https://example.com/v1",
            apiKey = "key",
            model = "test-model",
            apiFormat = ProviderEntity.API_FORMAT_OPENAI
        )
    }

    private fun events(vararg events: StreamingApiService.StreamEvent): Flow<StreamingApiService.StreamEvent> {
        return flowOf(*events)
    }
}
