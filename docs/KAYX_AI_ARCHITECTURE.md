# KayX AI architecture

## Product boundary
KayX remains an offline-first Android file manager. AI is an optional, user-configured capability:
- Local browsing, search, copy/move, archive tools and other existing features never require an AI account or network.
- No default provider, API key, telemetry, analytics, subscription or remote feature lock is introduced.
- AI requests are only made after an explicit user action.
- File contents must not be uploaded automatically. RAG requests must show the selected sources and require a separate, per-send confirmation before sending retrieved excerpts.
- Destructive file operations must require a separate user confirmation; an AI response is never authorization.

## Layering

```
KayX UI
  -> AI feature/use cases
    -> AiAgentOrchestrator (bounded deterministic execution plan)
      -> AiToolRegistry (strict app-code allow-list, typed validation, permission + confirmation gates)
        -> app-registered local tools only
    -> McpToolProtocol (transport-neutral MCP JSON-RPC tools endpoint)
    -> AiChatClient / AiToolChatClient
      -> OpenAiCompatibleChatClient (explicit HTTPS provider transport)
    -> AiCredentialVault (Android Keystore AES-GCM)
```

## Current foundation
- Provider-neutral `AiProviderConfig` validates HTTPS endpoints and model identifiers.
- `AiCredentialVault` encrypts API credentials with a non-exportable Android Keystore AES-256-GCM key.
- `AiChatClient` separates feature logic from transport implementation.
- `OpenAiCompatibleChatClient` sends bounded, non-streaming Chat Completions requests over HTTPS and does not log prompts, response bodies, or credentials.
- Transport errors are deliberately sanitized before reaching the UI.

## Implemented capabilities
- Function calling is available through `AiToolChatClient`; only app-registered `AiToolSpec` definitions are sent to the provider.
- `AiToolRegistry` rejects unknown tools/arguments and wrong types, checks declared permissions, enforces timeouts/cancellation, and requires explicit confirmation for destructive tools.
- Audit events contain tool names/outcomes only; arguments, prompts, credentials and results are not passed to the audit interface.
- No file-operation tools are registered by default. The registry is infrastructure, not permission to access user files.
- Document intelligence uses explicit SAF document selection, bounded text ingestion, in-memory chunking, local retrieval and source labels. Remote excerpt transfer requires a separate per-send confirmation.
- PDF and Office extraction are supported through bounded local extraction. Physical-device/provider validation remains a separate acceptance task.
- Offline semantic search uses a persistent metadata-only deterministic vector approximation. It is not a neural embedding model and never indexes file bodies.

## Phase 5: agent orchestration and MCP
- `AiAgentOrchestrator` executes a caller-supplied, bounded plan sequentially through the strict registry. It enforces a hard call budget, rejects duplicate call IDs, propagates cancellation, and stops immediately on any non-success result.
- The orchestrator is intentionally deterministic; it does not create an autonomous open-ended LLM loop or invent tools.
- `McpToolProtocol` implements the transport-neutral MCP JSON-RPC initialize, ping, tools/list and tools/call methods. MCP calls route through the same registry permission checks, timeouts and destructive confirmation gate.
- The MCP protocol class opens no socket, listener, shell or network connection. A future transport must be separately opt-in, authenticated, locally scoped and lifecycle-managed by the app.
- Nested MCP arguments are rejected; payload size, argument count, schemas and tool output remain bounded.
- Tests cover plan budgets, duplicate IDs, fail-stop behavior, MCP initialization/list/call, malformed payloads and notifications.

## Not yet implemented
- Phase 6: opt-in persistent AI memory, resumable workflows and additional security guardrails.
- A production MCP transport/server lifecycle and UI controls. The current protocol layer is transport-neutral only; it does not expose tools to other apps/processes.
- Physical-device validation and provider contract tests.

These are separate acceptance-gated phases. Do not claim them from the existence of this foundation.
