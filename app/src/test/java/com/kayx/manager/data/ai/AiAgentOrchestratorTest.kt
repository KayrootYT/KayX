package com.kayx.manager.data.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AiAgentOrchestratorTest {
    private class TestTool(override val spec: AiToolSpec, private val output: String = "ok") : KayXAiTool {
        var calls = 0
        override suspend fun execute(arguments: Map<String, Any?>, context: AiToolExecutionContext): String { calls++; return output }
    }
    private fun registry(vararg tools: KayXAiTool, allow: Boolean = true) = AiToolRegistry(
        tools.toList(), AiToolPermissionGate { allow }, AiDestructiveConfirmation { _, _ -> false }
    )
    private fun tool(name: String, output: String = "ok") = TestTool(AiToolSpec(name, "Test $name", emptyMap()), output)

    @Test fun executesBoundedPlanInOrder() {
        runBlocking {
            val a = tool("first"); val b = tool("second")
            val report = AiAgentOrchestrator(registry(a, b)).execute(AiAgentPlan("req-1", listOf(
                AiToolCall("1", "first", emptyMap()), AiToolCall("2", "second", emptyMap())
            )))
            assertTrue(report.completed); assertEquals(2, report.steps.size); assertEquals(1, a.calls); assertEquals(1, b.calls)
        }
    }

    @Test fun stopsAfterFirstFailure() {
        runBlocking {
            val denied = tool("first"); val later = tool("second")
            val report = AiAgentOrchestrator(registry(denied, later, allow = false)).execute(AiAgentPlan("req-1", listOf(
                AiToolCall("1", "first", emptyMap()), AiToolCall("2", "second", emptyMap())
            )))
            assertFalse(report.completed); assertEquals(1, report.steps.size); assertEquals(0, later.calls)
        }
    }

    @Test fun rejectsDuplicateIdsAndOverBudgetPlans() {
        runBlocking {
            val orchestrator = AiAgentOrchestrator(registry(tool("first")), maxCalls = 1)
            try {
                orchestrator.execute(AiAgentPlan("req", listOf(
                    AiToolCall("same", "first", emptyMap()), AiToolCall("same", "first", emptyMap())
                )))
                fail("duplicate ids must fail")
            } catch (_: IllegalArgumentException) { }
            try {
                orchestrator.execute(AiAgentPlan("req", listOf(
                    AiToolCall("1", "first", emptyMap()), AiToolCall("2", "first", emptyMap())
                )))
                fail("over-budget plan must fail")
            } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun resumesAtCheckpointAndClearsAfterCompletion() {
        runBlocking {
            val first = tool("first"); val second = tool("second")
            var saved: AiWorkflowCheckpoint? = null
            val report = AiAgentOrchestrator(registry(first, second)).executeResumable(
                AiAgentPlan("req", listOf(AiToolCall("1", "first", emptyMap()), AiToolCall("2", "second", emptyMap()))),
                AiWorkflowCheckpoint("wf", "req", 1, 2)
            ) { saved = it }
            assertTrue(report.completed); assertEquals(0, first.calls); assertEquals(1, second.calls); assertNull(saved)
        }
    }

    @Test fun failedResumedStepKeepsCheckpointAtCurrentStep() {
        runBlocking {
            val first = tool("first")
            var saved: AiWorkflowCheckpoint? = null
            val report = AiAgentOrchestrator(registry(first, allow = false)).executeResumable(
                AiAgentPlan("req", listOf(AiToolCall("1", "first", emptyMap()))),
                AiWorkflowCheckpoint("wf", "req", 0, 1)
            ) { saved = it }
            assertFalse(report.completed); assertEquals(0, first.calls); assertEquals(0, saved?.nextCallIndex)
        }
    }
}
