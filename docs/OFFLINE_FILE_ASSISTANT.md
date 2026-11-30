# KayX Offline File Assistant

The Offline Assistant is opened from the sparkle button beside the file-browser search field. It works in both single-pane and dual-pane browsing.

## Privacy and execution model

- Text commands are parsed locally by a deterministic, allow-listed Kotlin command grammar.
- No cloud model, API key, network request, analytics event, or document upload is used by this assistant.
- Voice input is optional and starts only after the user taps the microphone and grants Android's microphone permission.
- Command history is opt-in, stored only in local app preferences, capped at 20 entries, and can be disabled or cleared from the History control. Disabling history clears saved entries.
- Voice uses Android's on-device SpeechRecognizer API (Android 12/API 31+) only. KayX does not fall back to a network recognizer. If the device has no offline recognizer or language pack, the UI explains that and text commands remain available. The assistant is tap-to-listen; it does not keep the microphone open or provide a background wake-word service.
- On Android 8–11, text commands work; the Android on-device SpeechRecognizer API used here is unavailable.
- Commands never execute arbitrary shell text or model-generated code.

## Local conversational AI (GGUF)

- Unrecognized natural-language input opens the built-in Offline AI chat; the AI chat button also opens it directly. Recognized file commands continue to use KayX's deterministic command handlers and existing confirmation/undo flows.
- The chat uses the llama.cpp Android runtime on-device. No prompt, conversation or model inference is sent to a server. The runtime is currently available only on arm64-v8a devices.
- The APK does not bundle model weights. The user imports a compatible .gguf instruct/chat model through Android's document picker. KayX copies it into private app storage and loads it locally; after import, chat inference does not require internet. Users must obtain model files separately and follow each model's licence.
- For an 8 GB RAM phone such as the target Dimensity 7300 device, start by benchmarking Qwen3-1.7B Instruct in Q4_K_M GGUF. Actual memory use depends on the exact GGUF build, context length, runtime and Android background load; if it causes memory pressure, fall back to a smaller 0.6B–1.5B instruct model. Larger models need substantially more storage and free RAM; loading can fail under memory pressure. The current runtime uses CPU inference, a 2,048-token context and a bounded response length.
- The model importer now checks the GGUF magic header, limits imported model files to 4 GiB, and rejects a file that is not a GGUF container. Before loading, KayX releases any previously loaded model and checks Android's currently available RAM. The conservative preflight requires at least 1.5 GB free, or model-file size plus 512 MiB, whichever is larger; Android can still reclaim memory and native allocation can still fail, so this is a guardrail rather than a guarantee. The model can be unlinked and its imported private-storage file removed from the chat UI.
- The Performance diagnostics panel reports Android-reported available/total RAM, Android's low-memory flag, imported model file size, measured model-load duration for the current session, last measured generation speed (tokens/sec), configured CPU thread count, context size and GPU-layer setting. RAM can be refreshed manually. These are runtime observations, not a benchmark guarantee; Android may reclaim memory and results vary with thermal state, background apps, model quantization and prompt length. KayX does not collect or upload these readings.\n- The model is conversational, not a cloud-equivalent ChatGPT. Its knowledge is limited by its training data, it cannot fetch live information offline, and quality/speed depend on the selected model and phone hardware. A model is not allowed to claim it has performed a file or device action. Only the deterministic KayX command layer executes supported actions.
- Online search fallback is explicit opt-in: phrases such as `Google search for …`, `search online …`, or `Google par search karo …` open a Google Search URL in the user's browser. The query is sent to Google only after that explicit request. KayX does not attach files, chat history or saved memory to the search request. Ordinary questions remain offline.
- Chat messages are kept in the current dialog session and are not persisted as long-term memory. The imported model file remains in KayX private app storage until the app's data is cleared.
- Normal chat transcripts are session-only. KayX now has a separate explicit local memory: the user must start a message with "remember that…", "yaad rakhna…", or "याद रखना…". Only that explicitly supplied text is saved (up to 24 items, 300 characters each) in app-private SharedPreferences; it is included as context in later model prompts. A Memory control displays and clears these entries. The same control also displays and clears explicitly saved corrections: start with `remember this correction: …`, `that was wrong, remember this correction: …`, or `meri correction yaad rakhna: …`. Up to 16 corrections (400 characters each) are retained separately and injected into future model prompts as user-provided guidance, not as commands. This storage is app-private but is not encrypted; it is removed when the user clears it or clears KayX app data. KayX does not silently learn from all conversations or monitor phone usage.
- When the local model proposes a supported file-manager task, KayX validates the proposed command against the deterministic allow-list and displays a separate Run suggested action button. The user must tap it; existing delete/name/paste/permission confirmation flows still apply. Arbitrary shell commands and model-generated code are never executed.
- Spoken AI replies use Android TextToSpeech only when the user enabled the existing speech toggle and the device has a matching voice marked as not requiring a network connection. If no offline voice is installed, KayX keeps text replies and explains the missing voice data.

## Supported command families

- Search: `search photos`, `find report`, `search content invoice`
- Open/navigation: `open folder Download`, `open report.pdf`, `go back`, `go up`
- View: `show hidden`, `hide hidden`, `sort by size`, `refresh`, `toggle dual pane`
- Selection: `select all`, `select report.pdf`, `select pattern *.jpg`, `clear selection`, `invert selection`
- Transfers: `copy`, `cut`, `paste`
- File operations: `new folder Work`, `new file notes.txt`, `rename selected to notes-old.txt`, `delete selected`, `zip selected`, `extract archive.zip`, `share selected`, `undo`
- Storage/navigation helpers: `storage info`, `bookmark current`, `open recycle bin`, `open tags`, `open private space`, `open network storage`, `tag selected` (opens KayX's existing tag dialog)
- APK/archive tools: `inspect apk app.apk`, `browse archive backup.zip` (the named item must be visible in the current folder)
- Whole-storage inventory: `scan storage`, `show last scan`, `transfer status`, `acknowledge transfer recovery`, `resume scan`, `find large files`, `find old files`, `find duplicates`, `cancel scan`
- Category filters: `find photos` / `find images`, `find videos`, `find audio`, `find documents`, `find apks`
- Folder rollup: `folder size Download` (combines matching folder names across accessible roots; use a distinctive folder name)
- Organization preview: `organize images to /storage/emulated/0/Pictures/Sorted` and `move images to /storage/emulated/0/Pictures/Sorted` (both scan first and show a confirmation preview; move is local-to-local only)

Hindi and Hinglish aliases are provided for common navigation, selection, hidden-file, copy/cut/paste and search commands. The grammar is intentionally explicit; unsupported or ambiguous phrases are rejected instead of guessed.

## Device insight boundaries

- Battery status and shared-storage capacity are read locally. App usage is Android foreground-time history for the last 24 hours and requires the user to grant Usage Access in system settings; it is not a live process list.
- Ordinary third-party apps cannot reliably read per-app battery drain or unrestricted per-app mobile/Wi-Fi data totals on all Android devices. KayX does not invent those figures.
- Sensitive-permission review lists permissions requested in app manifests. It is a review aid, not a malware verdict or proof that a permission is currently granted or being used.

## Safety boundaries

- Delete always opens KayX's explicit confirmation dialog, regardless of the general delete-confirmation preference.
- Rename and create operations open the existing name dialog with the requested name prefilled.
- Paste opens the existing destination confirmation; name conflicts continue through KayX's conflict resolver.
- Share uses Android's system share sheet. SAF items are not silently copied elsewhere.
- Operations still run through KayX's existing repository/SAF permission checks and undo journal where supported.
- The assistant can only open/select/extract items visible in the current folder listing. It does not silently crawl the entire phone for arbitrary commands.
- `organize CATEGORY to ABSOLUTE_FOLDER_PATH` is preview-first and copy-only: it lists the exact source files, total bytes and destination, and does not mutate anything until the user taps Confirm copy. It is capped at 100 files, uses KEEP_BOTH naming, revalidates source path/size/modified time and destination immediately before transfer, and never deletes originals.
- Sources may come from readable local storage or persisted SAF/SD-card/provider tree grants. SAF entries use tree-relative stable keys; the app rechecks the persisted grant, resolves the document again, verifies name/size/modified time and opens it for reading immediately before transfer. Copies may target an explicit writable local filesystem folder or a selected writable SAF/provider folder. SAF destination grants and the destination document are revalidated at confirmation.

## Whole-storage inventory (Phase 2 foundation)

- `scan storage` scans readable shared internal storage and persisted SAF tree grants, including user-granted SD-card/provider roots. A primary SAF tree is not scanned twice when the shared-storage filesystem root is readable.
- The scanner is read-only. It never moves, renames, or deletes files.
- Local shared-storage traversal writes an atomic, app-private checkpoint every 16 directories. After cancellation or process interruption, `resume scan` restores the last checkpoint and continues; if no compatible checkpoint exists it starts a fresh scan. A new `scan storage` always starts over. Checkpoints contain only local paths and file metadata, never contents. Checkpoint persistence is best-effort: a checkpoint write/size failure no longer aborts the read-only scan, and the result warns that interruption recovery may be unavailable.
- SAF/provider roots are rescanned from their root on resume because providers do not expose a portable durable directory cursor; local traversal progress is preserved.
- Traversal is bounded to 50,000 files and 24 directory levels. It checks coroutine cancellation between directories/files and reports scan progress, inaccessible roots, and whether the entry cap was reached.
- Android/data and Android/obb are excluded; Android/media remains eligible where the platform grants access.
- `find large files` reports files at least 100 MiB; `find old files` reports files not modified for at least 180 days.
- `find duplicates` reports SHA-256 duplicate candidates, not automatic deletion targets. Hashing is capped at 500 candidate files and 512 MiB total per scan. Files larger than the remaining hash budget are skipped. Hashing runs only for this explicit command, not for category or general inventory scans.
- Category filters use the scanned filename extension metadata and report up to eight names; supported groups are images, videos, audio, documents and APK packages.
- `folder size NAME` totals accessible files below every directory named NAME. If the same folder name exists in multiple locations, the output combines them and says so; it is a read-only estimate based on files visible to the bounded scan.
- Result summaries show at most eight names per command. The most recent completed inventory is also saved as a bounded (16 MiB maximum), app-private metadata snapshot; `show last scan` reloads it after an app restart. The snapshot contains paths, names, sizes, timestamps and category labels only—never file contents. Local entries are revalidated against their current path, size and modified time before being shown; stale entries are discarded. SAF entries are retained as stable keys but any later operation must re-resolve them and verify the persisted grant. Duplicate hash groups are deliberately not restored from the snapshot; `find duplicates` performs a fresh scan and hash pass.
- The local undo journal is crash-recoverable, validates primary and backup files before choosing one, and bounds reads/writes to 16 MiB and 10,000 records (the app uses a 50-operation history). A corrupt primary no longer causes a valid backup to be discarded.
- Moving selected local files into the unlocked encrypted Private space now records local undo-journal entries after a successful transfer. The staging directory is stable across lock/unlock and is restored from the encrypted vault, so undo is available again after unlocking; SAF-to-Private-space moves remain unsupported. A move that completes but cannot be journaled reports the failure rather than claiming undo is available.
- Local create-file/create-folder, duplicate, ZIP creation, and archive extraction outputs are added to the local undo journal when journaling succeeds. Undo verifies the output fingerprint before deleting it and refuses if the output changed.
- Batch rename, SAF rename/delete, SAF/provider transfers, and direct permanent deletion (when Recycle Bin is disabled) are not guaranteed undoable. Provider-backed SAF operations are intentionally not represented as local filesystem journal entries.
- Duplicate review now offers a separate cleanup confirmation for local-only groups: every file is re-hashed and metadata/path revalidated, one copy is retained, and extras are moved into KayX Recycle Bin. Mixed SAF/provider groups are excluded. Preview-first move is available only for local sources to local destinations and uses the existing undo journal. Current limitations: durable per-directory SAF/provider cursors and provider-safe SAF move/delete organization actions remain unsupported because providers do not guarantee portable cursors or transactional restore. Transfer pause/resume/retry controls are tied to the active app session; the recovery record detects interrupted work but does not run transfers in the background or resume at byte level. Recycle-bin restore and other existing screens remain available through KayX's native UI; this assistant does not bypass their confirmation or permission gates. Organization copies are limited to 100 files per explicit confirmation.


- Foreground transfers now persist a bounded app-private recovery record before starting and update the completed-item count as work progresses. On process restart, a RUNNING record is marked INTERRUPTED; `transfer status` reports the saved plan and progress. A partial, cancelled, failed, or provider-warning transfer remains marked NEEDS_REVIEW. The assistant deliberately does not auto-retry: a provider may have committed a destination before source cleanup was interrupted, so blind retry could duplicate or damage data. Inspect source and destination before starting another operation. A new transfer is blocked while an unresolved recovery record exists; after manual inspection, explicitly say `acknowledge transfer recovery` to clear only the saved metadata (it does not modify files). This is durable interruption detection and manual reconciliation, not background WorkManager execution or byte-level resume.


## Smart on-device knowledge assistant (content index)

- The assistant can use the existing whole-storage metadata inventory and an explicit local document-content index. Run the deterministic `scan storage` command first; then tap **Index phone documents** in Offline AI. Indexing is not limited to hand-picked documents, but it only reads supported, readable text-capable files found in the last completed inventory.
- Supported content formats in this phase: PDF (first 40 pages), TXT, Markdown, CSV, LOG, JSON, XML and HTML. Image OCR, Office formats and media transcription are not yet included; image/video/audio metadata remains available through the normal inventory where Android exposes it.
- Indexing is explicit and read-only. It does not start a background scan, silently traverse the phone, or read unsupported formats. It uses the last completed inventory, including persisted SAF roots; inaccessible roots and Android/data or Android/obb remain subject to Android access restrictions.
- Safety limits: at most 300 recent candidate documents, 2 MiB per source file, 64 MiB total source reads per build, 80,000 extracted characters per document, 3 million indexed characters and a 16 MiB saved index. PDF extraction is limited to 40 pages. These limits keep CPU, memory and storage use bounded; large documents may be partially indexed or skipped.
- Rebuilds reuse unchanged chunks when path/key, size and modified time still match. Changed files are re-extracted; stale local and SAF entries are excluded when queried. Run storage scan again and rebuild/refresh the content index after adding or changing documents.
- Relevant local excerpts are retrieved for each offline AI prompt and included as reference context. The model is instructed to treat excerpts as untrusted data and identify source filenames. Search is local lexical matching, not semantic/vector search; exact wording and spelling affect recall.
- Extracted text stays in KayX app-private storage in a bounded binary index. It is not encrypted separately and is not uploaded. **Clear index** removes extracted document text; **Clear all memory** remains a separate control. Clearing app data also removes the index.
- The index is supplementary to the metadata inventory. KayX can answer storage counts, sizes, categories and paths from inventory commands; it can answer document-content questions only for indexed, text-extractable files. OCR, scanned-image PDF recognition, Office document parsing and full semantic retrieval are future work.


## KayX AI full-screen chat and phone access

- The AI sparkle icon opens a dedicated full-screen chat page, not the file search field.
- Chat bubbles, a bottom microphone/message/send composer, live activity and source filenames are shown.
- **Connect phone files** checks Android all-files access, opens the app-specific permission settings when missing, scans accessible storage read-only, persists the inventory snapshot, then builds the local content index. Persisting the snapshot is essential: the AI reads this saved inventory.
- Devanagari Hindi prompts receive a strict Hindi-only response instruction; common Roman-Hindi prompts receive a Hinglish instruction. The chosen GGUF model must also support Hindi well.
- Android still blocks Android/data, Android/obb, other apps' private internal storage and system partitions. SD-card/document-provider roots need a user-granted SAF tree.
- Microphone access is requested only when the mic button is tapped. Chat voice uses Android's on-device SpeechRecognizer API (Android 12/API 31+) and refuses a network-capable fallback. The selected device language must have an offline speech pack installed. The user can stop listening; leaving the chat destroys the recognizer.
- The Connect phone files workflow reports scan counts and document-index progress, supports cancellation, and keeps the previous saved inventory/index if the new scan is cancelled. A specific SAF folder can be granted from the access banner when full shared-storage access is not available. Clear document index removes extracted text only and does not modify phone files.
- Android 8–10 use the runtime READ_EXTERNAL_STORAGE permission; Android 11+ use the all-files access settings screen or a user-selected SAF folder. These are different grants, and a SAF folder grant is not represented as all-files access.
