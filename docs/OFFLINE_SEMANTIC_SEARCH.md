# Offline semantic search architecture

KayX's semantic-search foundation is intentionally split into two pieces:

- `OfflineEmbeddingProvider` is the strict contract for an embedding model that runs locally. Implementations must expose a stable provider ID and fixed vector dimension and must not perform network I/O.
- `OfflineVectorIndex` stores normalized vectors and ranks by cosine similarity. It has bounded entry count and byte budget, rejects malformed/non-finite/zero vectors, persists atomically, and fails closed on corrupt or incompatible index files.

The current build does **not** ship an embedding model and does not yet provide a production embedding provider. Existing keyword search remains the active search path. This foundation is not advertised as semantic search until an actual on-device embedding model is integrated and validated.

## Device constraints

For 8 GB RAM / 128 GB storage phones, keep embedding inference CPU-first, process bounded batches, make indexing cancellable, and permit the user to clear/rebuild the vector index. The embedding model must be independently selectable/importable and its memory/storage cost must be shown before use. Do not download model weights automatically.
