package com.hfad.starlit.data.api.chat.service

import com.google.gson.Gson
import com.hfad.starlit.data.api.chat.model.ApiMessage
import com.hfad.starlit.data.api.chat.model.ChatCallConfig
import com.hfad.starlit.data.api.chat.model.ChatRequest
import com.hfad.starlit.webapp.harness.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import okio.Timeout
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

/** Exercises both production payload builders with an offline HTTP call factory. */
class HarnessSendBoundaryTest {
    @Test
    fun localUrlAndHeaderPreparationFailuresNeverConsumeARequest() = runBlocking {
        for (format in listOf("openai", "anthropic")) {
            for (invalidUrl in listOf(false, true)) {
                val budget = HarnessRunBudget(HarnessLimits())
                val calls = mutableListOf<OfflineCall>()
                val factory = Call.Factory { OfflineCall(it).also(calls::add) }
                val config = config(format).copy(
                    baseUrl = if (invalidUrl) "" else "https://example.invalid",
                    apiKey = if (invalidUrl) "key" else "invalid\nheader"
                )
                val request = request().copy(beforeSendListener = budget::acquireModelRequest)
                val result = runCatching { StreamingApiService.streamChatCompletion(config, request, factory).toList() }
                assertTrue(result.isFailure || result.getOrThrow().any { it is StreamingApiService.StreamEvent.Error })
                assertEquals(0, budget.sentModelRequests)
                assertTrue(calls.isEmpty())
            }
        }
    }

    @Test
    fun bothProvidersAcquireExactlyAtEnqueueAndPropagateBudgetStops() = runBlocking {
        for (format in listOf("openai", "anthropic")) {
            val budget = HarnessRunBudget(HarnessLimits(maxRunModelRequests = 1))
            val calls = mutableListOf<OfflineCall>()
            val factory = Call.Factory { OfflineCall(it).also(calls::add) }
            val request = request().copy(beforeSendListener = {
                assertEquals(0, calls.last().enqueues)
                budget.acquireModelRequest()
            })
            assertFalse(Gson().toJson(request).contains("beforeSendListener"))
            val stream = StreamingApiService.streamChatCompletion(config(format), request, factory)
            assertTrue(stream.toList().any { it is StreamingApiService.StreamEvent.Error })
            assertEquals(1, budget.sentModelRequests)
            assertEquals(1, calls.single().enqueues)
            val failure = runCatching { stream.toList() }.exceptionOrNull()
            assertTrue(failure.toString(), failure is HarnessBudgetException)
            assertEquals(HarnessBudgetReason.BUDGET_RUN_REQUEST_LIMIT, (failure as HarnessBudgetException).reasonCode)
            assertEquals(0, calls.last().enqueues)
            assertEquals(1, budget.sentModelRequests)
        }
    }

    @Test
    fun streamingHarnessUsesTheProductionSendGuardAndDoesNotChargeLocalRejection() = runBlocking {
        for (format in listOf("openai", "anthropic")) {
            val budget = HarnessRunBudget(HarnessLimits())
            val calls = mutableListOf<OfflineCall>()
            val factory = Call.Factory { OfflineCall(it).also(calls::add) }
            val repair = StreamingHarnessModelRepair(config(format).copy(baseUrl = ""),
                streamChatCompletion = { config, api -> StreamingApiService.streamChatCompletion(config, api, factory) })
            val failure = runCatching { repair.requestTurn(HarnessModelRequest(
                "local-rejection", HarnessModelPurpose.BUDGET_REVIEW, 1,
                listOf(HarnessMessage(HarnessMessageRole.USER, "review budget")), runBudget = budget
            )) }.exceptionOrNull()
            assertTrue(failure.toString(), failure is HarnessModelTransportException)
            assertEquals(0, budget.sentModelRequests)
            assertTrue(calls.isEmpty())
        }
    }

    private fun config(format: String) = ChatCallConfig("https://example.invalid", "key", "test", format)
    private fun request() = ChatRequest("test", listOf(ApiMessage("user", "test")), stream = true)

    private class OfflineCall(private val value: Request) : Call {
        var enqueues = 0
        private var cancelled = false
        override fun request() = value
        override fun execute(): Response = error("Synchronous calls are not used")
        override fun enqueue(responseCallback: Callback) {
            enqueues++
            responseCallback.onFailure(this, IOException("offline test failure"))
        }
        override fun cancel() { cancelled = true }
        override fun isExecuted() = enqueues > 0
        override fun isCanceled() = cancelled
        override fun timeout() = Timeout()
        override fun clone(): Call = OfflineCall(value)
    }
}
