package com.hfad.starlit.chat.context

import com.hfad.starlit.data.api.chat.model.ApiMessage
import com.hfad.starlit.data.api.chat.model.ChatCallConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRequestBudgetTest {
    @Test
    fun documented128kWindowHasExpectedTriggerAndTarget() {
        val budget = ModelRequestBudget(config.copy(contextWindowTokens = 128_000), 256_000, 32_000, 4_096).initial
        assertEquals(8_000, budget.marginTokens)
        assertEquals(88_000, budget.inputTokens)
        assertEquals(57_200, budget.targetTokens)
        assertFalse(budget.shouldCompress(70_399))
        assertTrue(budget.shouldCompress(70_400))
    }

    @Test
    fun providerModelOutputCapAndUserContextLimitBothApplyAndMarginRoundsUp() {
        val budget = ModelRequestBudget(config.copy(contextWindowTokens = 128_000, maxOutputTokens = 16_000), 64_001, 32_000, 4_096).initial
        assertEquals(64_001, budget.windowTokens)
        assertEquals(16_000, budget.maxTokens)
        assertEquals(4_001, budget.marginTokens)
        assertEquals(44_000, budget.inputTokens)
    }

    @Test
    fun missingModelLimitsUse32kAndOnlyReduceOutputToFitRequiredInput() {
        val messages = listOf(ApiMessage("system", "system"), ApiMessage("user", "requirement"))
        val prepared = ModelRequestBudget(config, 256_000, 32_000, 4_096).prepare(messages)
        assertEquals(32_000, prepared.budget.windowTokens)
        assertEquals(2_000, prepared.budget.marginTokens)
        assertEquals(messages, prepared.messages)
        assertEquals(32_000, prepared.afterTokens + prepared.budget.maxTokens + prepared.budget.marginTokens)
    }

    private val config = ChatCallConfig("https://example.invalid", "key", "model", "openai")
}
