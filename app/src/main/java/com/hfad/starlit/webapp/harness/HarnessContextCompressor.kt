package com.hfad.starlit.webapp.harness

import com.hfad.starlit.chat.context.BudgetedMessages
import com.hfad.starlit.chat.context.ContextTokenCounter
import com.hfad.starlit.chat.context.ModelRequestBudget
import java.io.File
import java.security.MessageDigest

/** Select original evidence on copies; JSONL and the orchestrator's event list are never changed. */
internal class HarnessContextCompressor(private val policy: ModelRequestBudget) {
    fun prepare(request: HarnessModelRequest, tighterTargetTokens: Int? = null): BudgetedMessages {
        val originals = request.messages.map { it.copy(preserveOriginalContent = true) }
        val maxExtra = request.runBudget?.limits?.maxExtraTurnsPerGrant ?: 8
        fun toApi(messages: List<HarnessMessage>) = HarnessSingleActionProtocol.toApiMessages(messages, request.purpose, maxExtra)
        val originalApi = toApi(originals)
        val before = ContextTokenCounter.estimateApiMessages(originalApi)
        if (tighterTargetTokens == null && !policy.initial.shouldCompress(before)) {
            return BudgetedMessages(originalApi, before, before, policy.initial, 0)
        }

        val blocks = blocks(originals)
        val start = request.context.currentTaskStartIndex
        val currentEvidence = originals.drop(start).filter {
            it.source == HarnessMessageSource.USER_INPUT || it.source == HarnessMessageSource.DIAGNOSTIC ||
                (it.role == HarnessMessageRole.USER && it.source == null)
        }.joinToString("\n") { it.content }
        val paths = request.context.targetPaths + request.context.dependencyPaths +
            PATH.findAll(currentEvidence).map { it.value }.toList()
        val diagnosticCodes = (request.diagnostics + currentEvidence)
            .flatMap { DIAGNOSTIC_CODE.findAll(it).map { m -> m.value } }
        val terms = (paths + diagnosticCodes).filter(String::isNotBlank).distinct()
        val latestTool = blocks.lastOrNull { it.call != null && it.first >= start }
        val latestDiagnostic = blocks.lastOrNull {
            it.first >= start && it.messages.any { message -> message.source == HarnessMessageSource.DIAGNOSTIC }
        }
        val latestBudgetQuestion = blocks.lastOrNull { block ->
            block.first >= start && block.messages.any { it.source == HarnessMessageSource.BUDGET_QUESTION }
        }
        val latestBudgetDecision = blocks.lastOrNull { block ->
            block.first >= start && block.messages.any { it.source == HarnessMessageSource.BUDGET_DECISION }
        }
        val latestReads = blocks.filter { it.call?.name == "read_file" && it.first >= start && it.success }
            .associateBy { it.path }
        val latestActions = blocks.filter { it.call != null && it.first >= start }
            .associateBy { it.call?.name to it.path }

        blocks.forEach { block ->
            val readableWrite = block.call?.name == "write_file" && block.success &&
                canReadWorkspaceFile(request.context.workspacePath, block.path)
            block.required = block.uncertain || block == latestTool || block == latestDiagnostic ||
                block == latestBudgetQuestion || block == latestBudgetDecision ||
                block.messages.any { message ->
                    message.role == HarnessMessageRole.SYSTEM ||
                        (message.role == HarnessMessageRole.USER &&
                            (message.source == null || message.source == HarnessMessageSource.USER_INPUT)) ||
                        (block.first >= start && message.source in setOf(
                            HarnessMessageSource.HOST_TASK, HarnessMessageSource.HOST_CONTEXT
                        ))
                } || (latestReads[block.path] == block && block.path in paths) ||
                (latestActions[block.call?.name to block.path] == block && !block.success)
            val evidence = block.messages.joinToString("\n") { it.content } + "\n" + block.path.orEmpty()
            block.score = terms.count { it in evidence } * 100 +
                (if (block.call != null && !block.success) 20 else 0)
            // Only confirmed successful writes that are readable from this workspace may be omitted.
            if (readableWrite && block.call?.arguments?.get("content").orEmpty().length > 256) {
                block.messages = block.messages.map { message ->
                    if (message.role == HarnessMessageRole.ASSISTANT) {
                        message.copy(preserveOriginalContent = false)
                    } else message
                }
            }
        }

        // Adjacent, complete actions are paired before deduplication. Reused host IDs cannot cross runs.
        val seenReads = mutableMapOf<Pair<String?, String>, Block>()
        blocks.asReversed().forEach { block ->
            if (block.call?.name == "read_file" && block.success) {
                val key = block.path to sha256(block.messages.last().content)
                val latest = seenReads.putIfAbsent(key, block)
                if (latest != null) {
                    // Equal evidence can satisfy a current dependency at its latest original position.
                    latest.required = latest.required || block.required
                    block.required = false
                    block.duplicate = true
                }
            }
        }

        fun assemble(selected: Collection<Block>) = toApi(selected.flatMap { it.messages })
        val mandatory = blocks.filter { it.required }
        val budget = policy.reserve(assemble(mandatory))
        val target = minOf(budget.targetTokens, tighterTargetTokens ?: Int.MAX_VALUE)
        val selected = blocks.filterNot { it.duplicate }.toMutableSet()
        // Evict whole actions, low relevance first and oldest first at equal relevance.
        val candidates = selected.filterNot { it.required }
            .sortedWith(compareBy<Block> { it.score }.thenBy { it.first }).iterator()
        var apiMessages = assemble(selected)
        var after = ContextTokenCounter.estimateApiMessages(apiMessages)
        while (after > target && candidates.hasNext()) {
            // Estimate evictions in a batch, then reassemble and verify the exact complete list.
            // This avoids repeatedly rendering the entire long history for each discarded action.
            var remaining = after
            do {
                val block = candidates.next()
                selected.remove(block)
                remaining -= ContextTokenCounter.estimateApiMessages(
                    toApi(block.messages).drop(1)
                )
            } while (remaining > target && candidates.hasNext())
            apiMessages = assemble(selected)
            after = ContextTokenCounter.estimateApiMessages(apiMessages)
        }
        val processed = blocks.count { block ->
            block !in selected || block.messages != originals.subList(block.first, block.first + block.messages.size)
        }
        return BudgetedMessages(apiMessages, before, after, budget, processed)
    }

    private fun blocks(messages: List<HarnessMessage>): List<Block> {
        val result = mutableListOf<Block>()
        var index = 0
        while (index < messages.size) {
            val message = messages[index]
            val next = messages.getOrNull(index + 1)
            val call = if (message.role == HarnessMessageRole.ASSISTANT) {
                message.toolCalls.singleOrNull() ?: if (message.toolCalls.isEmpty() &&
                    next?.role == HarnessMessageRole.TOOL && next.toolCallId != null
                ) {
                    runCatching { HarnessSingleActionProtocol.parse(message.content, next.toolCallId) }
                        .getOrNull()?.toolCalls?.singleOrNull()
                } else null
            } else null
            if (call != null && next?.role == HarnessMessageRole.TOOL &&
                next.toolCallId == call.id && next.toolName == call.name &&
                (message.runId == next.runId) &&
                (message.toolCalls.size <= 1)
            ) {
                result += Block(index, listOf(message, next), call)
                index += 2
            } else {
                // Never guess about incomplete/ambiguous tools or orphan results.
                result += Block(index, listOf(message), uncertain =
                    message.role == HarnessMessageRole.TOOL || message.toolCalls.isNotEmpty() ||
                        (message.role == HarnessMessageRole.ASSISTANT && "<starlit-" in message.content &&
                            message.source != HarnessMessageSource.BUDGET_RESPONSE))
                index++
            }
        }
        return result
    }

    private fun canReadWorkspaceFile(workspace: String?, path: String?): Boolean = runCatching {
        if (workspace.isNullOrBlank() || path.isNullOrBlank()) return false
        val root = File(workspace).canonicalFile
        val file = File(root, path).canonicalFile
        file.toPath().startsWith(root.toPath()) && file != root && file.isFile && file.canRead()
    }.getOrDefault(false)

    private class Block(
        val first: Int,
        var messages: List<HarnessMessage>,
        val call: HarnessToolCall? = null,
        val uncertain: Boolean = false,
        var required: Boolean = false,
        var duplicate: Boolean = false,
        var score: Int = 0
    ) {
        val path: String? get() = call?.arguments?.get("path")
        val success: Boolean get() = call != null && messages.last().content.lineSequence().firstOrNull() == "success"
    }

    private companion object {
        val DIAGNOSTIC_CODE = Regex("\\b[A-Z][A-Z0-9]+(?:_[A-Z0-9]+)+\\b")
        val PATH = Regex("[A-Za-z0-9_-]+(?:/[A-Za-z0-9_.-]+)*\\.[A-Za-z0-9]{1,10}")
        fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
