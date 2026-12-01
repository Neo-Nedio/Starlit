package com.hfad.starlit.chat.context

import com.hfad.starlit.data.api.chat.model.ApiMessage
import com.hfad.starlit.data.api.chat.model.ChatCallConfig

/** Budget the complete wire messages, including protocol and message overhead. */
internal class ModelRequestBudget(
    config: ChatCallConfig,
    contextTokenLimit: Int,
    stageMaxTokens: Int,
    minimumOutputTokens: Int
) {
    private val window = minOf(
        config.contextWindowTokens?.takeIf { it > 0 } ?: DEFAULT_CONTEXT_WINDOW,
        contextTokenLimit.also { require(it > 0) }
    )
    private val output = minOf(
        stageMaxTokens.also { require(it > 0) },
        config.maxOutputTokens?.takeIf { it > 0 } ?: stageMaxTokens
    )
    private val minimumOutput = minOf(minimumOutputTokens.also { require(it > 0) }, output)
    val initial = TokenBudget(window, output, ((window.toLong() + 15) / 16).toInt())

    fun reserve(requiredMessages: List<ApiMessage>): TokenBudget {
        val requiredInput = ContextTokenCounter.estimateApiMessages(requiredMessages)
        val availableOutput = window - initial.marginTokens - requiredInput
        if (availableOutput < minimumOutput) {
            throw ContextBudgetExceededException(
                requiredInputTokens = requiredInput,
                availableOutputTokens = availableOutput,
                minimumOutputTokens = minimumOutput,
                windowTokens = window,
                largestInputs = requiredMessages.mapIndexed { index, message ->
                    "#${index + 1} ${message.role}=" +
                        ContextTokenCounter.estimateApiMessages(listOf(message))
                }.sortedByDescending { it.substringAfterLast('=').toInt() }.take(3)
            )
        }
        return initial.copy(maxTokens = minOf(output, availableOutput))
    }

    /** Planning has no tools: an invalid previous plan is the only disposable evidence. */
    fun prepare(
        messages: List<ApiMessage>,
        optionalIndices: Set<Int> = emptySet(),
        tighterTargetTokens: Int? = null
    ): BudgetedMessages {
        val before = ContextTokenCounter.estimateApiMessages(messages)
        if (tighterTargetTokens == null && !initial.shouldCompress(before)) {
            return BudgetedMessages(messages, before, before, initial, 0)
        }
        val mandatory = messages.filterIndexed { index, _ -> index !in optionalIndices }
        val budget = reserve(mandatory)
        val selected = messages.toMutableList()
        var processed = 0
        val target = minOf(budget.targetTokens, tighterTargetTokens ?: Int.MAX_VALUE)
        optionalIndices.sortedDescending().forEach { index ->
            if (ContextTokenCounter.estimateApiMessages(selected) > target) {
                selected.removeAt(index)
                processed++
            }
        }
        return BudgetedMessages(
            selected, before, ContextTokenCounter.estimateApiMessages(selected), budget, processed
        )
    }

    companion object {
        const val DEFAULT_CONTEXT_WINDOW = 32_000
        // Conservative floors, also capped by the configured stage/model output limit.
        const val FILE_MIN_OUTPUT_TOKENS = 4_096
        const val PLAN_MIN_OUTPUT_TOKENS = 4_096
    }
}

internal data class TokenBudget(
    val windowTokens: Int,
    val maxTokens: Int,
    val marginTokens: Int
) {
    val inputTokens: Int get() = windowTokens - maxTokens - marginTokens
    val targetTokens: Int get() = (inputTokens.toLong() * 65 / 100).toInt()
    fun shouldCompress(tokens: Int): Boolean = tokens.toLong() * 100 >= inputTokens.toLong() * 80
}

internal data class BudgetedMessages(
    val messages: List<ApiMessage>,
    val beforeTokens: Int,
    val afterTokens: Int,
    val budget: TokenBudget,
    val processedBlocks: Int
) {
    fun traceDetails(): Map<String, String> = mapOf(
        "input_tokens_before" to beforeTokens.toString(),
        "input_tokens_after" to afterTokens.toString(),
        "input_tokens_saved" to (beforeTokens - afterTokens).toString(),
        "input_budget" to budget.inputTokens.toString(),
        "output_reserve" to budget.maxTokens.toString(),
        "estimation_margin" to budget.marginTokens.toString(),
        "effective_window" to budget.windowTokens.toString(),
        "processed_history_blocks" to processedBlocks.toString()
    )
}

class ContextBudgetExceededException(
    val requiredInputTokens: Int,
    val availableOutputTokens: Int,
    val minimumOutputTokens: Int,
    val windowTokens: Int,
    val largestInputs: List<String>
) : IllegalStateException(
    "上下文预算不足：必需输入 $requiredInputTokens tokens，可用输出空间 $availableOutputTokens tokens，" +
        "阶段最低输出额度 $minimumOutputTokens tokens，有效窗口 $windowTokens tokens；" +
        "主要占用项：${largestInputs.joinToString()}。请缩小依赖内容、拆分文件任务或调整模型上下文配置。"
)

internal object ModelContextErrors {
    fun isInputLimit(message: String, httpStatus: Int?): Boolean {
        if (httpStatus != null && httpStatus !in setOf(400, 413, 422)) return false
        return INPUT_LIMIT.containsMatchIn(message)
    }

    fun isOutputTruncated(reason: String?): Boolean =
        reason?.lowercase() in setOf("length", "max_tokens", "max_output_tokens")

    private val INPUT_LIMIT = Regex(
        "context_length_exceeded|context_window_exceeded|input_too_long|maximum context length|" +
            "context window.{0,60}(?:exceed|limit)|" +
            "(?:input|prompt).{0,60}(?:too long|too many tokens|exceeds? .{0,30}(?:limit|context|tokens))|" +
            "(?:上下文|输入).{0,20}(?:超出|超过).{0,20}(?:限制|上限|长度)",
        RegexOption.IGNORE_CASE
    )
}
