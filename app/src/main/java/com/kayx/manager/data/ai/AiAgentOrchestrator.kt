package com.kayx.manager.data.ai

import kotlinx.coroutines.CancellationException

data class AiAgentPlan(val requestId: String, val calls: List<AiToolCall>)
data class AiAgentStep(val callId: String, val toolName: String, val result: AiToolResult)
data class AiAgentReport(val requestId: String, val steps: List<AiAgentStep>, val completed: Boolean)

/** Bounded sequential executor. Resume re-runs authorization and confirmation for each pending tool. */
class AiAgentOrchestrator(private val registry: AiToolRegistry, private val maxCalls: Int = DEFAULT_MAX_CALLS) {
    init { require(maxCalls in 1..MAX_CALLS_HARD_LIMIT) }
    suspend fun execute(plan: AiAgentPlan): AiAgentReport = executeResumable(plan, null) { }
    suspend fun executeResumable(
        plan: AiAgentPlan,
        checkpoint: AiWorkflowCheckpoint?,
        persistCheckpoint: (AiWorkflowCheckpoint?) -> Unit
    ): AiAgentReport {
        require(plan.requestId.isNotBlank() && plan.requestId.length <= 128)
        require(plan.calls.size <= maxCalls) { "Agent plan exceeds the execution budget" }
        require(plan.calls.map { it.id }.distinct().size == plan.calls.size) { "Duplicate tool call ids" }
        val start = checkpoint?.also {
            require(it.requestId == plan.requestId && it.totalCalls == plan.calls.size) { "Checkpoint does not match this plan" }
        }?.nextCallIndex ?: 0
        val steps = mutableListOf<AiAgentStep>()
        for (i in start until plan.calls.size) {
            val call = plan.calls[i]
            val result = try { registry.execute(call, AiToolExecutionContext(plan.requestId)) }
            catch (cancelled: CancellationException) { throw cancelled }
            steps += AiAgentStep(call.id, call.name, result)
            val workflowId = checkpoint?.workflowId ?: plan.requestId
            if (result !is AiToolResult.Success) {
                persistCheckpoint(AiWorkflowCheckpoint(workflowId, plan.requestId, i, plan.calls.size))
                return AiAgentReport(plan.requestId, steps.toList(), false)
            }
            persistCheckpoint(if (i + 1 == plan.calls.size) null else AiWorkflowCheckpoint(workflowId, plan.requestId, i + 1, plan.calls.size))
        }
        if (plan.calls.isEmpty()) persistCheckpoint(null)
        return AiAgentReport(plan.requestId, steps.toList(), true)
    }
    companion object { const val DEFAULT_MAX_CALLS = 4; const val MAX_CALLS_HARD_LIMIT = 8 }
}
