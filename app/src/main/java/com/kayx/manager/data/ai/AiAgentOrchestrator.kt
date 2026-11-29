package com.kayx.manager.data.ai

import kotlinx.coroutines.CancellationException

/** A bounded, deterministic execution plan. Plans are proposals, never authorization. */
data class AiAgentPlan(
    val requestId: String,
    val calls: List<AiToolCall>
)

data class AiAgentStep(
    val callId: String,
    val toolName: String,
    val result: AiToolResult
)

data class AiAgentReport(
    val requestId: String,
    val steps: List<AiAgentStep>,
    val completed: Boolean
)

/**
 * Executes only app-registered tools through AiToolRegistry. It deliberately has no shell,
 * reflection, dynamic code, network, or self-modifying planner capability.
 */
class AiAgentOrchestrator(
    private val registry: AiToolRegistry,
    private val maxCalls: Int = DEFAULT_MAX_CALLS
) {
    init { require(maxCalls in 1..MAX_CALLS_HARD_LIMIT) }

    suspend fun execute(plan: AiAgentPlan): AiAgentReport {
        require(plan.requestId.isNotBlank() && plan.requestId.length <= 128) { "Invalid request id" }
        require(plan.calls.size <= maxCalls) { "Agent plan exceeds the execution budget" }
        require(plan.calls.map { it.id }.distinct().size == plan.calls.size) { "Duplicate tool call ids" }

        val steps = mutableListOf<AiAgentStep>()
        for (call in plan.calls) {
            val result = try {
                registry.execute(call, AiToolExecutionContext(plan.requestId))
            } catch (cancelled: CancellationException) {
                throw cancelled
            }
            steps += AiAgentStep(call.id, call.name, result)
            // A failed, rejected, denied, or unconfirmed step halts the plan. Later actions
            // must not run after an earlier prerequisite or safety check has failed.
            if (result !is AiToolResult.Success) {
                return AiAgentReport(plan.requestId, steps.toList(), completed = false)
            }
        }
        return AiAgentReport(plan.requestId, steps.toList(), completed = true)
    }

    companion object {
        const val DEFAULT_MAX_CALLS = 4
        const val MAX_CALLS_HARD_LIMIT = 8
    }
}
