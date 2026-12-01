package com.hfad.starlit.webapp.harness

import org.junit.Assert.*
import org.junit.Test

class HarnessBudgetControllerTest {
    @Test
    fun budgetProtocolAcceptsOnlyCompleteDecisions() {
        assertEquals(HarnessBudgetDecision(6, "完成导航样式和联动修复"), HarnessBudgetReviewProtocol.parse(
            " \n<starlit-extend turns=\"6\">完成导航样式和联动修复</starlit-extend>\n", 8
        ))
        assertEquals(HarnessBudgetDecision(0), HarnessBudgetReviewProtocol.parse("<starlit-extend turns=\"0\"/>", 8))
        val invalid = listOf(
            "<starlit-extend turns=\"0\"></starlit-extend>",
            "<starlit-extend turns=\"0\" />", "<starlit-extend turns=\"1\"/>",
            "<starlit-extend turns=\"1\"> \n </starlit-extend>",
            "<starlit-extend turns=\"1\">${"x".repeat(301)}</starlit-extend>",
            "<starlit-extend turns=\"1\"><b>work</b></starlit-extend>",
            "<starlit-extend turns=\"1\" turns=\"2\">work</starlit-extend>",
            "<starlit-extend turns=\"1\" foo=\"bar\">work</starlit-extend>",
            "<starlit-read path=\"a.js\"/>", "<starlit-write path=\"a.js\">x</starlit-write>",
            "<starlit-finish/>", "<?xml version=\"1.0\"?><starlit-extend turns=\"0\"/>",
            "<!DOCTYPE x><starlit-extend turns=\"0\"/>",
            "```xml\n<starlit-extend turns=\"0\"/>\n```", "Here: <starlit-extend turns=\"0\"/>",
            "<starlit-extend turns=\"0\"/><starlit-extend turns=\"0\"/>"
        ) + listOf("-1", "1.5", "9", "999999999999999999999999", "01", "+1", "１").map {
            "<starlit-extend turns=\"$it\">work</starlit-extend>"
        }
        invalid.forEach { response ->
            assertThrows(response, HarnessBudgetReviewException::class.java) { HarnessBudgetReviewProtocol.parse(response, 8) }
        }
        assertThrows(HarnessModelProtocolException::class.java) {
            HarnessSingleActionProtocol.parse("<starlit-extend turns=\"6\">work</starlit-extend>", "work")
        }
    }

    @Test
    fun asksAtTenOfTwelveThenSixteenOfEighteenAndConsumesEachReviewOnce() {
        val unit = HarnessUnitBudget("modify", HarnessLimits())
        repeat(10) { index ->
            assertFalse(unit.beginReview())
            progressTurn(unit, index)
        }
        assertTrue(unit.beginReview())
        assertFalse(unit.beginReview())
        val grant = unit.resolveReview(HarnessBudgetDecision(6, "finish files"))
        assertEquals(6, grant.grantedExtra)
        assertEquals(10, unit.usedTurns)
        assertEquals(18, unit.grantedTurns)
        assertEquals(8, unit.remainingTurns)
        assertThrows(IllegalStateException::class.java) { unit.resolveReview(HarnessBudgetDecision(6, "replay")) }
        repeat(6) { index ->
            assertFalse(unit.beginReview())
            progressTurn(unit, index + 10)
        }
        assertTrue(unit.beginReview())
    }

    @Test
    fun declineInvalidAndUnavailableDoNotSpendRemainingTurnsOrAskAgain() {
        listOf(null, HarnessBudgetReason.BUDGET_REVIEW_INVALID, HarnessBudgetReason.BUDGET_REVIEW_UNAVAILABLE).forEach { failure ->
            val unit = HarnessUnitBudget("file", HarnessLimits())
            repeat(10) { progressTurn(unit, it) }
            assertTrue(unit.beginReview())
            val result = unit.resolveReview(if (failure == null) HarnessBudgetDecision(0) else null, failure)
            assertEquals(failure ?: HarnessBudgetReason.BUDGET_MODEL_DECLINED, result.reason)
            assertEquals(2, unit.remainingTurns)
            assertEquals(1, unit.reviewCount)
            repeat(2) { progressTurn(unit, it + 10); assertFalse(unit.beginReview()) }
            assertEquals(HarnessBudgetReason.BUDGET_UNIT_LIMIT,
                assertThrows(HarnessBudgetException::class.java) { unit.beginWorkTurn() }.reasonCode)
        }
    }

    @Test
    fun reviewAndHardCapsAndOverflowSafeClamping() {
        val unit = HarnessUnitBudget("file", HarnessLimits())
        repeat(36) { index ->
            if (unit.beginReview()) assertEquals(8, unit.resolveReview(HarnessBudgetDecision(8, "work")).grantedExtra)
            progressTurn(unit, index)
        }
        assertEquals(36, unit.grantedTurns)
        assertEquals(3, unit.reviewCount)
        assertEquals(3, unit.grantCount)
        assertFalse(unit.beginReview())
        assertThrows(HarnessBudgetException::class.java) { unit.beginWorkTurn() }

        val huge = HarnessUnitBudget("large", HarnessLimits(
            maxTaskTurns = 3, extensionLeadTurns = 2, maxExtraTurnsPerGrant = Int.MAX_VALUE,
            maxTaskTurnsHardLimit = Int.MAX_VALUE
        ))
        progressTurn(huge, 0)
        assertTrue(huge.beginReview())
        assertEquals(Int.MAX_VALUE - 3, huge.resolveReview(HarnessBudgetDecision(Int.MAX_VALUE, "work")).grantedExtra)
        assertEquals(Int.MAX_VALUE, huge.grantedTurns)
    }

    @Test
    fun onlyHostEvidencePermitsAReviewAndEachGrantRequiresNewEvidence() {
        val unit = HarnessUnitBudget("file", HarnessLimits(maxTaskTurns = 3, extensionLeadTurns = 2))
        unit.beginWorkTurn(); unit.finishWorkTurn()
        assertFalse(unit.beginReview())
        unit.recordTool(read("host-dependency.js"), result("dependency"))
        assertTrue(unit.beginReview())
        unit.resolveReview(HarnessBudgetDecision(1, "work"))
        assertFalse(unit.beginReview())
        progressTurn(unit, 9)
        assertTrue(unit.beginReview())
        // More recent model prose cannot manufacture progress between these calls.
        unit.resolveReview(HarnessBudgetDecision(0))
        assertFalse(unit.beginReview())
    }

    @Test
    fun writesNeedActualChangesAndReturningToSeenContentCannotManufactureProgress() {
        val unit = HarnessUnitBudget("modify", HarnessLimits())
        fun write(before: String, after: String) = unit.recordTool(
            HarnessToolCall("write", "write_file", mapOf("path" to "./src/app.js", "content" to "model claim")),
            HarnessToolResult("write", true, "ok", changedFiles = listOf("src/app.js"),
                metadata = mapOf("before_sha256" to before, "after_sha256" to after))
        )
        write("A", "A")
        assertEquals(0L, unit.progressVersion)
        write("A", "B")
        assertEquals(1L, unit.progressVersion)
        write("B", "A")
        assertEquals(1L, unit.progressVersion)
        unit.recordTool(read("src/app.js"), result("A", mapOf("sha256" to "A")))
        assertEquals(1L, unit.progressVersion)
        unit.recordTool(HarnessToolCall("delete", "delete_file", mapOf("path" to "src/app.js")),
            HarnessToolResult("delete", true, "deleted", metadata = mapOf("deleted_sha256" to "A")))
        assertEquals(2L, unit.progressVersion)
        write("<missing>", "A")
        assertEquals(2L, unit.progressVersion)
    }

    @Test
    fun repeatedReadsDirectoriesAndAlternatingActionsStopWithStableFingerprints() {
        val unit = HarnessUnitBudget("file", HarnessLimits())
        unit.recordTool(read("a.js"), result("a"))
        unit.recordTool(read("b.js"), result("b"))
        repeat(5) { index ->
            unit.beginWorkTurn()
            unit.recordTool(read(if (index % 2 == 0) "./a.js" else "b.js", "id-$index"), result(if (index % 2 == 0) "a" else "b"))
            unit.finishWorkTurn()
        }
        assertEquals(HarnessBudgetReason.BUDGET_REPEATED_ACTION,
            assertThrows(HarnessBudgetException::class.java) { unit.checkCanContinue() }.reasonCode)
        val directories = HarnessUnitBudget("dir", HarnessLimits())
        repeat(4) { index -> directories.recordTool(HarnessToolCall("$index", "list_files", mapOf("path" to ".")),
            result("{\"files\":[\"a.js\"],\"timestamp\":$index,\"call_id\":\"$index\"}", mapOf("evidence_sha256" to "same-directory"))) }
        assertEquals(1L, directories.progressVersion)
        assertThrows(HarnessBudgetException::class.java) { directories.checkCanContinue() }
    }

    @Test
    fun noProgressStopsAndNewEvidenceResetsConsecutiveTurns() {
        val unit = HarnessUnitBudget("file", HarnessLimits())
        repeat(5) { unit.beginWorkTurn(); unit.finishWorkTurn() }
        progressTurn(unit, 1)
        assertEquals(0, unit.consecutiveNoProgressTurns)
        repeat(6) { unit.beginWorkTurn(); unit.finishWorkTurn() }
        assertEquals(HarnessBudgetReason.BUDGET_STALLED,
            assertThrows(HarnessBudgetException::class.java) { unit.checkCanContinue() }.reasonCode)
    }

    @Test
    fun missingStructuredHashesAndVolatileReadOutputCannotManufactureProgress() {
        val unit = HarnessUnitBudget("file", HarnessLimits(maxTaskTurns = 3, extensionLeadTurns = 2))
        repeat(2) { index ->
            unit.beginWorkTurn()
            unit.recordTool(read("a.js", "read-$index"), HarnessToolResult("read-$index", true,
                "{\"content\":\"same\",\"timestamp\":$index,\"call_id\":\"read-$index\"}"))
            unit.recordTool(HarnessToolCall("list-$index", "list_files", mapOf("path" to ".")),
                HarnessToolResult("list-$index", true, "[\"a.js\",\"$index\"]"))
            unit.finishWorkTurn()
        }
        assertEquals(0L, unit.progressVersion)
        assertFalse(unit.beginReview())
        unit.recordTool(read("a.js"), result("first output", mapOf("sha256" to "actual-content")))
        unit.recordTool(read("a.js"), result("second output with a timestamp", mapOf("sha256" to "actual-content")))
        assertEquals(1L, unit.progressVersion)
    }

    @Test
    fun failingSameActionIgnoresCallIdsAndUnrelatedReadsDoNotResetFailures() {
        val unit = HarnessUnitBudget("file", HarnessLimits())
        repeat(3) { index ->
            unit.recordTool(read("different-$index.js"), result("content-$index"))
            unit.recordTool(read("broken.js", "id-$index"), HarnessToolResult("id-$index", false,
                "failed at 2026-12-01T12:00:0$index", diagnostics = listOf("READ_FAILED: missing")))
        }
        assertThrows(HarnessBudgetException::class.java) { unit.checkCanContinue() }
    }

    @Test
    fun evidenceCacheNeverEvictsOldStatesToGrantMoreTurns() {
        val unit = HarnessUnitBudget("file", HarnessLimits())
        repeat(10) { progressTurn(unit, it) }
        repeat(HarnessUnitBudget.MAX_EVIDENCE_STATES - 10 + 1) { index ->
            unit.recordTool(read("a.js"), result("", mapOf("sha256" to "$index")))
        }
        assertTrue(unit.evidenceCapacityReached)
        assertEquals(HarnessUnitBudget.MAX_EVIDENCE_STATES.toLong(), unit.progressVersion)
        assertFalse(unit.beginReview())
    }

    @Test
    fun runBudgetAllows256SendsAndUsesInjectedMonotonicTime() {
        var time = 50L
        val budget = HarnessRunBudget(HarnessLimits()) { time }
        repeat(256) { budget.acquireModelRequest() }
        assertEquals(256, budget.sentModelRequests)
        assertEquals(HarnessBudgetReason.BUDGET_RUN_REQUEST_LIMIT,
            assertThrows(HarnessBudgetException::class.java) { budget.acquireModelRequest() }.reasonCode)
        time += 30 * 60 * 1_000
        assertEquals(0L, budget.remainingMs)
        assertEquals(HarnessBudgetReason.BUDGET_RUN_TIME_LIMIT,
            assertThrows(HarnessBudgetException::class.java) { budget.checkTime() }.reasonCode)
    }

    @Test
    fun relatedContentChangesAndImprovedDiagnosticsResetRepeatedFailureChecks() {
        val budget = HarnessRunBudget(HarnessLimits())
        fun state(path: String, hash: String) = budget.recordToolState(read(path), result("", mapOf("sha256" to hash)))
        val failed = HarnessCheckResult(false, "failed", listOf("BUILD_FAILED: a.js"))
        state("a.js", "A")
        repeat(2) { budget.recordCheck(HarnessCheckKind.DEVELOPMENT_BUILD, failed) }
        state("a.js", "B")
        repeat(2) { budget.recordCheck(HarnessCheckKind.DEVELOPMENT_BUILD, failed) }
        state("unrelated.js", "new state")
        assertThrows(HarnessBudgetException::class.java) { budget.recordCheck(HarnessCheckKind.DEVELOPMENT_BUILD, failed) }

        val improving = HarnessRunBudget(HarnessLimits())
        val twoFailures = failed.copy(diagnostics = failed.diagnostics + "OTHER_FAILED: a.js")
        repeat(2) { improving.recordCheck(HarnessCheckKind.RUNTIME, twoFailures) }
        improving.recordCheck(HarnessCheckKind.RUNTIME, failed)
        improving.recordCheck(HarnessCheckKind.RUNTIME, HarnessCheckResult(true, "passed"))
        repeat(2) { improving.recordCheck(HarnessCheckKind.RUNTIME, failed) }

        val absolute = HarnessRunBudget(HarnessLimits())
        absolute.recordToolState(read("scripts/a.js"), result("", mapOf("sha256" to "A")))
        val absoluteFailure = failed.copy(diagnostics = listOf("BUILD_FAILED: file:///workspace/scripts/a.js"))
        repeat(2) { absolute.recordCheck(HarnessCheckKind.RUNTIME, absoluteFailure) }
        absolute.recordToolState(read("scripts/a.js"), result("", mapOf("sha256" to "B")))
        repeat(2) { absolute.recordCheck(HarnessCheckKind.RUNTIME, absoluteFailure) }
    }

    @Test
    fun validatesLimitsAndDisabledExtensionKeepsFixedAllowance() {
        listOf<() -> HarnessLimits>(
            { HarnessLimits(maxTaskTurns = 2) }, { HarnessLimits(maxTaskTurnsHardLimit = 11) },
            { HarnessLimits(extensionLeadTurns = 0) }, { HarnessLimits(maxExtraTurnsPerGrant = 0) },
            { HarnessLimits(maxExtensionReviewsPerUnit = -1) }, { HarnessLimits(maxRunModelRequests = 0) },
            { HarnessLimits(maxRunDurationMs = 0) }, { HarnessLimits(budgetReviewTimeoutMs = 0) },
            { HarnessLimits(budgetReviewMaxOutputTokens = 0) }, { HarnessLimits(maxConsecutiveNoProgressTurns = -1) },
            { HarnessLimits(maxRepeatedActionResults = 0) }
        ).forEach { invalid -> assertThrows(IllegalArgumentException::class.java) { invalid() } }
        val unit = HarnessUnitBudget("file", HarnessLimits(maxTaskTurns = 2, enableTurnExtension = false))
        repeat(2) { progressTurn(unit, it); assertFalse(unit.beginReview()) }
        assertThrows(HarnessBudgetException::class.java) { unit.beginWorkTurn() }
        assertEquals(0, unit.reviewCount)
    }

    private fun progressTurn(unit: HarnessUnitBudget, index: Int) {
        unit.beginWorkTurn()
        unit.recordTool(read("dep-$index.js"), result("content-$index"))
        unit.finishWorkTurn()
    }
    private fun read(path: String, id: String = "read") = HarnessToolCall(id, "read_file", mapOf("path" to path))
    private fun result(output: String, metadata: Map<String, String> = mapOf("sha256" to output)) =
        HarnessToolResult("read", true, output, metadata = metadata)
}
