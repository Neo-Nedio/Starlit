package com.hfad.starlit.webapp.harness

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import java.security.MessageDigest

enum class HarnessBudgetReason(val description: String) {
    BUDGET_MODEL_DECLINED("模型无需追加"),
    BUDGET_REVIEW_INVALID("回复格式无效或输出被截断"),
    BUDGET_REVIEW_UNAVAILABLE("预算询问不可用或超时"),
    BUDGET_NO_NEW_PROGRESS("自上次批准后没有新的有效进展"),
    BUDGET_UNIT_LIMIT("自动执行额度已用尽，草稿已保留"),
    BUDGET_REVIEW_LIMIT("预算询问次数已用尽"),
    BUDGET_RUN_REQUEST_LIMIT("运行总模型请求额度已用尽，草稿已保留"),
    BUDGET_RUN_TIME_LIMIT("自动执行已达到运行时限，草稿已保留"),
    BUDGET_STALLED("连续工作交互未取得有效进展，草稿已保留"),
    BUDGET_REPEATED_ACTION("动作或失败结果持续重复，未取得新进展")
}

class HarnessBudgetException(val reasonCode: HarnessBudgetReason, val budgetSummary: String) :
    IllegalStateException("${reasonCode.name}: ${reasonCode.description}；$budgetSummary")

/** One instance per run. Use a monotonic millisecond clock, never wall time. */
class HarnessRunBudget(
    val limits: HarnessLimits,
    private val monotonicClock: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private val startedAt = monotonicClock()
    private val diagnosticFailures = mutableMapOf<String, Int>()
    private val previousDiagnosticCounts = mutableMapOf<HarnessCheckKind, Int>()
    private val workspaceStates = mutableMapOf<String, String>()
    var sentModelRequests: Int = 0
        private set
    val elapsedMs: Long get() = (monotonicClock() - startedAt).coerceAtLeast(0)
    val remainingMs: Long get() = (limits.maxRunDurationMs - elapsedMs).coerceAtLeast(0)

    fun checkTime() {
        if (remainingMs == 0L) throw HarnessBudgetException(HarnessBudgetReason.BUDGET_RUN_TIME_LIMIT, summary())
    }

    @Synchronized fun checkRequestAvailable() {
        checkTime()
        if (sentModelRequests >= limits.maxRunModelRequests) {
            throw HarnessBudgetException(HarnessBudgetReason.BUDGET_RUN_REQUEST_LIMIT, summary())
        }
    }

    /** A failed or cancelled send is not refunded. Local preparation must finish first. */
    @Synchronized fun acquireModelRequest() {
        checkRequestAvailable()
        sentModelRequests++
    }

    fun summary(): String = "sent_requests=$sentModelRequests/${limits.maxRunModelRequests}, elapsed_ms=$elapsedMs"

    internal fun recordToolState(call: HarnessToolCall, result: HarnessToolResult) {
        if (!result.success) return
        val path = HarnessUnitBudget.normalizePath(result.metadata["path"] ?: call.arguments["path"].orEmpty())
        val state = when (call.name) {
            "read_file" -> result.metadata["sha256"]
            "write_file" -> result.metadata["after_sha256"]
            "delete_file" -> result.metadata["deleted_sha256"]?.let { "<missing>" }
            else -> null
        } ?: return
        if (workspaceStates.size < HarnessUnitBudget.MAX_EVIDENCE_STATES || path in workspaceStates) workspaceStates[path] = state
    }

    /** Checks occur between coding units; keep repeated diagnostic protection across those units. */
    internal fun recordCheck(kind: HarnessCheckKind, result: HarnessCheckResult) {
        val prefix = "${kind.name}:"
        if (result.passed) {
            diagnosticFailures.keys.removeAll { it.startsWith(prefix) }
            previousDiagnosticCounts.remove(kind)
            return
        }
        val diagnostics = result.diagnostics.ifEmpty { listOf(result.summary) }
        val previousCount = previousDiagnosticCounts.put(kind, diagnostics.size)
        if (previousCount != null && diagnostics.size < previousCount) {
            diagnosticFailures.keys.removeAll { it.startsWith(prefix) }
        }
        val paths = Regex("[A-Za-z0-9_-]+(?:/[A-Za-z0-9_.-]+)*\\.[A-Za-z0-9]{1,10}")
            .findAll(diagnostics.joinToString("\n").replace('\\', '/'))
            .map { HarnessUnitBudget.normalizePath(it.value) }.toSet()
        val states = if (paths.isEmpty()) workspaceStates else workspaceStates.filterKeys { known ->
            paths.any { path -> path == known || path.endsWith("/$known") || known.endsWith("/$path") }
        }
        val key = prefix + HarnessUnitBudget.digest(diagnostics.map(HarnessUnitBudget::stableOutput).sorted().joinToString("|") +
            ":" + states.toSortedMap().toString())
        val count = (diagnosticFailures[key] ?: 0) + 1
        if (diagnosticFailures.size < HarnessUnitBudget.MAX_EVIDENCE_STATES || key in diagnosticFailures) diagnosticFailures[key] = count
        if (count >= limits.maxRepeatedActionResults) {
            throw HarnessBudgetException(HarnessBudgetReason.BUDGET_REPEATED_ACTION, "check=${kind.name}, repeated_failures=$count, ${summary()}")
        }
    }
}

data class HarnessBudgetResolution(
    val requestedExtra: Int,
    val grantedExtra: Int,
    val reason: HarnessBudgetReason? = null
)

/** All evidence comes from host tool results. Model prose cannot update any of these counters. */
class HarnessUnitBudget(val unitId: String, private val limits: HarnessLimits) {
    var usedTurns = 0
        private set
    var grantedTurns = limits.maxTaskTurns
        private set
    var reviewCount = 0
        private set
    var grantCount = 0
        private set
    var lastReviewedGrantedTurns: Int? = null
        private set
    var progressVersion = 0L
        private set
    var progressVersionAtLastGrant = 0L
        private set
    var consecutiveNoProgressTurns = 0
        private set
    var evidenceCapacityReached = false
        private set
    private var pendingReview = false
    private var turnStartProgress = 0L
    private val seenEvidenceStates = mutableSetOf<String>()
    private val fileStates = mutableMapOf<String, String>()
    private val qualityFailureCounts = mutableMapOf<HarnessCheckKind, Int>()
    private val recentActionResults = ArrayDeque<String>()
    private val repeatedResults = mutableMapOf<String, Int>()
    private data class FailureKey(val tool: String, val path: String, val state: String?, val diagnostic: String)
    private val failures = mutableMapOf<FailureKey, Int>()
    private var repeatedAction = false
    val remainingTurns: Int get() = grantedTurns - usedTurns

    internal fun consumePendingReviewOnStop(): Boolean {
        val pending = pendingReview
        pendingReview = false
        return pending
    }

    fun checkCanContinue() {
        val reason = when {
            repeatedAction -> HarnessBudgetReason.BUDGET_REPEATED_ACTION
            consecutiveNoProgressTurns >= limits.maxConsecutiveNoProgressTurns -> HarnessBudgetReason.BUDGET_STALLED
            else -> null
        }
        if (reason != null) throw HarnessBudgetException(reason, summary())
    }

    fun beginWorkTurn() {
        checkCanContinue()
        if (remainingTurns <= 0) throw HarnessBudgetException(
            HarnessBudgetReason.BUDGET_UNIT_LIMIT, "在 $grantedTurns 次模型请求后仍未完成；${summary()}"
        )
        usedTurns++
        turnStartProgress = progressVersion
    }

    fun finishWorkTurn() {
        consecutiveNoProgressTurns = if (progressVersion > turnStartProgress) 0 else consecutiveNoProgressTurns + 1
    }

    /** Mark before suspending, including failed reviews; only the current pending review may resolve. */
    fun beginReview(): Boolean {
        checkCanContinue()
        if (!limits.enableTurnExtension || remainingTurns > limits.extensionLeadTurns ||
            grantedTurns >= limits.maxTaskTurnsHardLimit || reviewCount >= limits.maxExtensionReviewsPerUnit ||
            lastReviewedGrantedTurns == grantedTurns || pendingReview || evidenceCapacityReached ||
            progressVersion <= progressVersionAtLastGrant
        ) return false
        lastReviewedGrantedTurns = grantedTurns
        reviewCount++
        pendingReview = true
        return true
    }

    fun resolveReview(decision: HarnessBudgetDecision?, failure: HarnessBudgetReason? = null): HarnessBudgetResolution {
        check(pendingReview) { "No pending host budget review" }
        pendingReview = false
        checkCanContinue()
        val requested = decision?.extraTurns ?: 0
        val denied = when {
            failure != null -> failure
            decision == null || requested !in 0..limits.maxExtraTurnsPerGrant ||
                (requested > 0 && (decision.reason.isBlank() || decision.reason.length > 300)) ->
                HarnessBudgetReason.BUDGET_REVIEW_INVALID
            requested == 0 -> HarnessBudgetReason.BUDGET_MODEL_DECLINED
            evidenceCapacityReached || progressVersion <= progressVersionAtLastGrant -> HarnessBudgetReason.BUDGET_NO_NEW_PROGRESS
            grantedTurns >= limits.maxTaskTurnsHardLimit -> HarnessBudgetReason.BUDGET_UNIT_LIMIT
            else -> null
        }
        if (denied != null) return HarnessBudgetResolution(requested, 0, denied)
        val extra = minOf(requested, limits.maxTaskTurnsHardLimit - grantedTurns)
        grantedTurns += extra // Subtraction before addition avoids overflow even with custom Int.MAX_VALUE limits.
        grantCount++
        progressVersionAtLastGrant = progressVersion
        return HarnessBudgetResolution(requested, extra)
    }

    fun recordTool(call: HarnessToolCall, result: HarnessToolResult) {
        val path = normalizePath(result.metadata["path"] ?: call.arguments["path"].orEmpty())
        val versionBefore = progressVersion
        if (result.success) failures.keys.removeAll { it.tool == call.name && it.path == path }
        if (result.success) when (call.name) {
            "read_file" -> {
                result.metadata["sha256"]?.takeIf(String::isNotBlank)?.let { hash ->
                    recordFileState(path, hash, evidence = true)
                }
            }
            "list_files" -> result.metadata["evidence_sha256"]?.takeIf(String::isNotBlank)?.let { hash ->
                evidence("directory:$path:$hash")
            }
            "write_file" -> {
                // No inference from changedFiles or the requested content: use actual host before/after hashes.
                val after = result.metadata["after_sha256"]
                val before = result.metadata["before_sha256"] ?: if (result.metadata["created"] == "true") MISSING else null
                if (before != null && after != null) {
                    recordFileState(path, before, evidence = false)
                    recordFileState(path, after, evidence = before != after)
                }
            }
            "delete_file" -> result.metadata["deleted_sha256"]?.let { before ->
                recordFileState(path, before, evidence = false)
                recordFileState(path, MISSING, evidence = true)
            }
        }
        if (progressVersion > versionBefore) {
            recentActionResults.clear()
            repeatedResults.clear()
        }
        val action = actionFingerprint(call)
        val resultKey = digest(listOf(
            action, result.success.toString(), stableOutput(withoutCallId(result.output, result.callId)),
            result.diagnostics.joinToString("|") { stableOutput(withoutCallId(it, result.callId)) }
        ).joinToString("\u0000"))
        if (progressVersion == versionBefore) {
            val count = (repeatedResults[resultKey] ?: 0) + 1
            if (repeatedResults.size < MAX_EVIDENCE_STATES || resultKey in repeatedResults) repeatedResults[resultKey] = count
            if (count >= limits.maxRepeatedActionResults) repeatedAction = true
            recentActionResults.addLast(resultKey)
            if (recentActionResults.size > 6) recentActionResults.removeFirst()
            val recent = recentActionResults.toList()
            for (period in 1..2) {
                val length = period * limits.maxRepeatedActionResults.toLong()
                if (length <= recent.size && recent.takeLast(length.toInt()).let { tail ->
                        tail.indices.all { tail[it] == tail[it % period] }
                    }) repeatedAction = true
            }
        }
        if (!result.success) {
            val failureKey = FailureKey(call.name, path, fileStates[path], digest(
                result.metadata["policy_code"].orEmpty() + result.metadata["error_type"].orEmpty() +
                    result.diagnostics.joinToString("|") { withoutCallId(it, result.callId).substringBefore(':').take(100) }))
            val count = (failures[failureKey] ?: 0) + 1
            if (failures.size < MAX_EVIDENCE_STATES || failureKey in failures) failures[failureKey] = count
            if (count >= limits.maxRepeatedActionResults) repeatedAction = true
        }
    }

    fun recordCompletion(path: String) = evidence("completed:${normalizePath(path)}")

    fun recordQualityProgress(kind: HarnessCheckKind, result: HarnessCheckResult) {
        val failures = if (result.passed) 0 else result.diagnostics.size.coerceAtLeast(1)
        val previous = qualityFailureCounts.put(kind, failures)
        if (result.passed || (previous != null && failures < previous)) {
            evidence("quality:${kind.name}:$failures")
        }
    }

    private fun recordFileState(path: String, hash: String, evidence: Boolean) {
        if (path !in fileStates && fileStates.size >= MAX_EVIDENCE_STATES) {
            evidenceCapacityReached = true
            return
        }
        fileStates[path] = hash
        val key = "file:$path:$hash"
        if (evidence) evidence(key) else remember(key)
    }

    private fun evidence(key: String) {
        if (remember(key)) progressVersion++
    }

    private fun remember(key: String): Boolean {
        if (key in seenEvidenceStates) return false
        if (seenEvidenceStates.size >= MAX_EVIDENCE_STATES) {
            evidenceCapacityReached = true
            return false
        }
        val added = seenEvidenceStates.add(key)
        if (seenEvidenceStates.size >= MAX_EVIDENCE_STATES) evidenceCapacityReached = true
        return added
    }

    fun summary(): String = "unit=$unitId, used_turns=$usedTurns/$grantedTurns, reviews=$reviewCount, " +
        "grants=$grantCount, progress_version=$progressVersion, no_progress_turns=$consecutiveNoProgressTurns"

    fun traceDetails(): Map<String, String> = mapOf(
        "unit_id" to unitId, "used_turns" to usedTurns.toString(), "granted_turns" to grantedTurns.toString(),
        "review_count" to reviewCount.toString(), "grant_count" to grantCount.toString(),
        "progress_version" to progressVersion.toString(), "no_progress_turns" to consecutiveNoProgressTurns.toString()
    )

    companion object {
        internal const val MAX_EVIDENCE_STATES = 4_096
        private const val MISSING = "<missing>"
        internal fun normalizePath(path: String): String = path.replace('\\', '/').split('/')
            .filter { it.isNotBlank() && it != "." }.joinToString("/").ifBlank { "." }
        internal fun actionFingerprint(call: HarnessToolCall): String = digest(call.name + "\u0000" +
            call.arguments.toSortedMap().entries.joinToString("\u0000") { (key, value) ->
                "$key:${digest(if (key == "path") normalizePath(value) else value)}"
            })
        private val volatileKeys = setOf("id", "callid", "call_id", "timestamp", "timestampms", "timestamp_ms", "durationms", "duration_ms", "request_id")
        private val timestamp = Regex("\\b\\d{4}-\\d{2}-\\d{2}[T ][0-9:.]+(?:Z|[+-][0-9:]+)?")
        private fun withoutCallId(text: String, callId: String): String =
            if (callId.isBlank()) text else text.replace(callId, "<call-id>")
        internal fun stableOutput(output: String): String {
            fun canonical(element: JsonElement): String = when {
                element.isJsonObject -> element.asJsonObject.entrySet().filter { it.key.lowercase() !in volatileKeys }
                    .sortedBy { it.key }.joinToString(prefix = "{", postfix = "}") { "${it.key}:${canonical(it.value)}" }
                element.isJsonArray -> element.asJsonArray.joinToString(prefix = "[", postfix = "]") { canonical(it) }
                else -> element.toString()
            }
            return runCatching { canonical(JsonParser.parseString(output)) }.getOrElse { timestamp.replace(output, "<time>") }
        }
        internal fun digest(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
