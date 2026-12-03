package com.hfad.starlit.webapp.harness

import com.hfad.starlit.chat.context.ContextBudgetExceededException
import com.hfad.starlit.data.api.chat.model.ChatCallConfig
import com.hfad.starlit.data.api.chat.model.ChatRequest
import com.hfad.starlit.data.api.chat.service.StreamingApiService
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class HarnessBudgetStreamingTest {
    @Test
    fun budgetModeUsesItsOwnProtocolAndSmallOutputAcrossProvidersAndCompression() = runBlocking {
        for (format in listOf("openai", "anthropic")) for (compress in listOf(false, true)) {
            val sent = mutableListOf<ChatRequest>()
            val budget = HarnessRunBudget(HarnessLimits())
            val input = request(budget).let { if (compress) withOldHistory(it, 40_000) else it }
            val repair = StreamingHarnessModelRepair(
                config = config(format).copy(contextWindowTokens = 10_000), maxTokens = 16_000,
                streamChatCompletion = { _, api ->
                    api.beforeSendListener?.invoke()
                    sent += api
                    flowOf(StreamingApiService.StreamEvent.Content("<starlit-extend turns=\"2\">finish mobile CSS</starlit-extend>"),
                        StreamingApiService.StreamEvent.Done)
                }
            )
            val turn = repair.requestTurn(input)
            assertEquals(HarnessBudgetDecision(2, "finish mobile CSS"), turn.budgetDecision)
            assertTrue(turn.toolCalls.isEmpty())
            assertEquals(512, sent.single().maxTokens)
            val system = sent.single().messages.first().content.toString()
            assertTrue(system.contains("Return ONLY one budget decision"))
            assertFalse(system.contains("Every assistant response MUST contain exactly one action"))
            val text = sent.single().messages.joinToString("\n") { it.content.toString() }
            assertTrue(text.contains("CURRENT_BUDGET_QUESTION"))
            assertTrue(text.contains("LATEST_HOST_BUDGET_DECISION"))
            if (compress) assertFalse(text.contains("old-content-".repeat(100)))
            assertEquals(1, budget.sentModelRequests)
        }
    }

    @Test
    fun respectsModelOutputCapAndCustomBudgetLimits() = runBlocking {
        var sent: ChatRequest? = null
        val budget = HarnessRunBudget(HarnessLimits(budgetReviewMaxOutputTokens = 256, maxExtraTurnsPerGrant = 2))
        val repair = StreamingHarnessModelRepair(config = config().copy(maxOutputTokens = 128), maxTokens = 8_192,
            streamChatCompletion = { _, api ->
                api.beforeSendListener?.invoke()
                sent = api
                flowOf(StreamingApiService.StreamEvent.Content("<starlit-extend turns=\"0\"/>"), StreamingApiService.StreamEvent.Done)
            })
        assertEquals(HarnessBudgetDecision(0), repair.requestTurn(request(budget)).budgetDecision)
        assertEquals(128, sent?.maxTokens)
        assertTrue(sent!!.messages.first().content.toString().contains("from 1 to 2"))
    }

    @Test
    fun projectActionInstructionsRemainReferenceDataOutsideTheBudgetSystemPrompt() = runBlocking {
        for (compress in listOf(false, true)) {
            val budget = HarnessRunBudget(HarnessLimits())
            val original = request(budget).copy(messages = request(budget).messages.map { message ->
                if (message.role == HarnessMessageRole.SYSTEM) message.copy(content =
                    "# 单动作协议\n每次响应只能返回一个 starlit-write 动作。保留现有数据格式。") else message
            })
            val input = if (compress) withOldHistory(original, 40_000) else original
            val repair = StreamingHarnessModelRepair(config = config().copy(contextWindowTokens = 10_000),
                streamChatCompletion = { _, api ->
                    api.beforeSendListener?.invoke()
                    val system = api.messages.single { it.role == "system" }.content.toString()
                    assertFalse(system.contains("每次响应只能返回一个"))
                    assertTrue(system.contains("Return ONLY one budget decision"))
                    assertTrue(api.messages.any { it.role == "user" && it.content.toString().contains("保留现有数据格式") })
                    flowOf(StreamingApiService.StreamEvent.Content("<starlit-extend turns=\"0\"/>"), StreamingApiService.StreamEvent.Done)
                })
            assertEquals(0, repair.requestTurn(input).budgetDecision?.extraTurns)
        }
    }

    @Test
    fun budgetInputRejectionNeverUsesTheNormalProviderContextRetry() {
        var sends = 0
        val budget = HarnessRunBudget(HarnessLimits())
        val repair = StreamingHarnessModelRepair(config = config(), streamChatCompletion = { _, api ->
            api.beforeSendListener?.invoke()
            sends++
            flowOf(StreamingApiService.StreamEvent.Error("context_length_exceeded", httpStatus = 400))
        })
        assertThrows(HarnessModelTransportException::class.java) { runBlocking {
            repair.requestTurn(withOldHistory(request(budget), 8_000))
        } }
        assertEquals(1, sends)
        assertEquals(1, budget.sentModelRequests)
    }

    @Test
    fun invalidAndTruncatedBudgetRepliesCannotBecomeFileActionsOrGrants() {
        for (truncated in listOf(false, true)) {
            val repair = StreamingHarnessModelRepair(config = config(), streamChatCompletion = { _, api ->
                api.beforeSendListener?.invoke()
                if (truncated) api.finishReasonListener?.invoke("length")
                flowOf(StreamingApiService.StreamEvent.Content(if (truncated)
                    "<starlit-extend turns=\"8\">work</starlit-extend>" else "<starlit-delete path=\"a.js\"/>"),
                    StreamingApiService.StreamEvent.Done)
            })
            assertThrows(if (truncated) HarnessModelOutputTruncatedException::class.java else HarnessBudgetReviewException::class.java) {
                runBlocking { repair.requestTurn(request(HarnessRunBudget(HarnessLimits()))) }
            }
        }
    }

    @Test
    fun unsentContextFailureDoesNotConsumeAnyRequest() {
        var sends = 0
        val budget = HarnessRunBudget(HarnessLimits())
        val repair = StreamingHarnessModelRepair(config = config().copy(contextWindowTokens = 512),
            streamChatCompletion = { _, _ -> sends++; error("must fail locally") })
        val input = request(budget).copy(messages = request(budget).messages +
            HarnessMessage(HarnessMessageRole.USER, "required".repeat(4_000), source = HarnessMessageSource.HOST_TASK))
        assertThrows(ContextBudgetExceededException::class.java) { runBlocking { repair.requestTurn(input) } }
        assertEquals(0, sends)
        assertEquals(0, budget.sentModelRequests)
    }

    @Test
    fun realSendEntryAllowsRequest256AndBlocks257() = runBlocking {
        var sends = 0
        val budget = HarnessRunBudget(HarnessLimits())
        repeat(255) { budget.acquireModelRequest() }
        val repair = StreamingHarnessModelRepair(config = config(), streamChatCompletion = { _, api ->
            api.beforeSendListener?.invoke()
            sends++
            flowOf(StreamingApiService.StreamEvent.Content("<starlit-extend turns=\"0\"/>"), StreamingApiService.StreamEvent.Done)
        })
        repair.requestTurn(request(budget))
        assertEquals(1, sends)
        val failure = assertThrows(HarnessBudgetException::class.java) { runBlocking { repair.requestTurn(request(budget)) } }
        assertEquals(HarnessBudgetReason.BUDGET_RUN_REQUEST_LIMIT, failure.reasonCode)
        assertEquals(1, sends)
        assertEquals(256, budget.sentModelRequests)
    }

    @Test
    fun protocolNetworkAndProviderInputRetriesAllPassThroughTheSameSendCounter() = runBlocking {
        for (maxRequests in listOf(3, 4)) {
            var sends = 0
            val repair = StreamingHarnessModelRepair(config = config(), streamChatCompletion = { _, api ->
                api.beforeSendListener?.invoke()
                sends++
                when (sends) {
                    1 -> flowOf(StreamingApiService.StreamEvent.Content("invalid action"), StreamingApiService.StreamEvent.Done)
                    2 -> flowOf(StreamingApiService.StreamEvent.Error("network unavailable", httpStatus = 503, retryable = true))
                    3 -> flowOf(StreamingApiService.StreamEvent.Error("context_length_exceeded", httpStatus = 400))
                    else -> flowOf(StreamingApiService.StreamEvent.Content("<starlit-finish/>"), StreamingApiService.StreamEvent.Done)
                }
            })
            val result = AppHarnessOrchestrator(
                repair, HarnessFileTool { error("No tool may be executed") }, HarnessBuilder { ok() },
                HarnessInspector { ok() }, HarnessTestRunner { ok() },
                limits = HarnessLimits(maxRunModelRequests = maxRequests, modelRetryBaseDelayMs = 0)
            ).run(HarnessRunRequest("retry-run", "/workspace", "system", "finish app", restoredConversation = oldHistory(8_000)))
            assertEquals(maxRequests, sends)
            if (maxRequests == 4) assertTrue(result.toString(), result is HarnessRunResult.Delivered)
            else {
                assertTrue(result is HarnessRunResult.Failed)
                assertTrue((result as HarnessRunResult.Failed).diagnostics.contains("BUDGET_RUN_REQUEST_LIMIT"))
            }
        }
    }

    private fun request(budget: HarnessRunBudget) = HarnessModelRequest(
        "stream-budget", HarnessModelPurpose.BUDGET_REVIEW, 1,
        listOf(HarnessMessage(HarnessMessageRole.SYSTEM, "system"),
            HarnessMessage(HarnessMessageRole.USER, "build app", source = HarnessMessageSource.USER_INPUT),
            HarnessMessage(HarnessMessageRole.USER, "LATEST_HOST_BUDGET_DECISION", source = HarnessMessageSource.BUDGET_DECISION),
            HarnessMessage(HarnessMessageRole.USER, "CURRENT_BUDGET_QUESTION", source = HarnessMessageSource.BUDGET_QUESTION)),
        runBudget = budget
    )
    private fun withOldHistory(input: HarnessModelRequest, size: Int): HarnessModelRequest {
        val messages = input.messages.take(1) + oldHistory(size) + input.messages.drop(1)
        return input.copy(messages = messages, context = HarnessRequestContext(currentTaskStartIndex = 3))
    }
    private fun oldHistory(size: Int) = listOf(
        HarnessMessage(HarnessMessageRole.ASSISTANT, "", toolCalls = listOf(
            HarnessToolCall("old-read", "read_file", mapOf("path" to "unrelated.js")))),
        HarnessMessage(HarnessMessageRole.TOOL, "success\n" + "old-content-".repeat(size / 12), "old-read", "read_file")
    )
    private fun config(format: String = "openai") = ChatCallConfig("https://example.invalid/v1", "key", "test", format)
    private fun ok() = HarnessCheckResult(true, "ok")
}
