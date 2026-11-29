# KayX AI architecture

## Product boundary
KayX remains an offline-first Android file manager. AI is optional and user-configured:
- Local browsing and file management never require an AI account or network.
- No default provider, API key, telemetry or remote feature lock.
- AI requests require explicit user action. File excerpts require a separate per-send confirmation.
- Destructive file operations require separate user confirmation; AI output is never authorization.

## Layering
```
KayX UI -> AI use cases -> AiAgentOrchestrator -> AiToolRegistry -> app-registered local tools
                         -> McpToolProtocol (transport-neutral JSON-RPC)
                         -> AiChatClient / OpenAiCompatibleChatClient
                         -> AiCredentialVault (Android Keystore AES-GCM)
```

## Implemented foundation
- Provider-neutral configuration validates HTTPS endpoints and model identifiers.
- Credentials are encrypted with Android Keystore AES-256-GCM.
- Tool registry is a strict allow-list with typed validation, permission checks, timeouts, cancellation and destructive confirmation.
- Audit interface receives tool names and outcomes only, never prompts, arguments, credentials or results.
- Document intelligence uses explicit SAF selection, bounded local extraction and per-send confirmation for remote excerpts.
- Offline semantic search is a deterministic metadata-only vector approximation, not neural embeddings; it does not index file bodies.

## Phase 5: agent orchestration and MCP
- The orchestrator executes a bounded sequential plan, rejects duplicate call IDs, propagates cancellation and stops on any non-success.
- MCP supports transport-neutral JSON-RPC initialize, ping, tools/list and tools/call, all routed through the same registry.
- MCP opens no socket or listener. External process/app transport remains a separately gated future feature.
- Nested MCP arguments and oversized messages are rejected.

## Phase 6: opt-in memory, resumable workflows and guardrails
- Memory is OFF by default. The settings dialog exposes an explicit opt-in switch and a delete-all action.
- The memory store only accepts explicit key/value saves from a caller; it never observes chat history or file content. Values are size/count bounded and encrypted at rest with a dedicated Android Keystore AES-256-GCM key. Disabling memory clears stored entries; individual entries can be deleted.
- Workflow checkpoints are encrypted at rest and contain only workflow/request identifiers and the next call index. Prompts, tool arguments and tool results are not persisted.
- Resume requires the caller to supply the same bounded plan. The orchestrator validates checkpoint identity and re-runs every pending tool through the registry, rechecking permission and destructive confirmation.
- Checkpoints advance only after successful steps and clear after completion. Side-effecting tools should implement idempotency using request ID plus call ID: a process crash between a side effect and checkpoint persistence can otherwise cause at-least-once replay.
- There is no automatic memory capture, autonomous unbounded agent loop, shell execution, dynamic code execution or network MCP listener.

## Acceptance boundaries
Physical-device validation, provider contract tests and any external MCP transport remain separate acceptance tasks. Do not claim those from this foundation.
