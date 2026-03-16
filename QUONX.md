# Quonx Evolution Log

## Vision
Quonx IDE is a high-autonomy coding engine designed to bridge the gap between human intuition ("vibes") and technical implementation.

## Current Vision
Architecting an autonomous, agentic Android IDE.

## Planned Features
- [x] Android Project Structure Setup
- [x] File Management Engine (SAF + Diff Execution)
- [x] Quonx Coding UI (Jetpack Compose)
- [x] Multi-Agent Router (Cloud/Local Delegation)
- [x] Codebase Indexer (Recursive Tree Mapping)
- [x] Room Database (Chat Persistence)
- [x] QuonxViewModel (Agent Coordination)
- [x] Local Ollama Integration (HTTP Bridge)
- [x] Context-Aware Coder (Indexer Integration)
- [x] SAF Project Selection (Local File Access)
- [x] Termux Compatibility (Shell Execution & Intent Bridge)
- [x] Visual Diff Viewer (Review & Approve)
- [x] Robust Multi-File Diff Parsing (JSON Support)
- [x] Local llama.cpp Integration (JNI Bridge)
- [x] Tree-sitter Context Indexing (Syntax-Aware)

## Architecture (v2 – Full Implementation)

```
android/app/src/main/java/com/quonx/ide/
├── engine/
│   ├── agents/         PlannerAgent · IndexerAgent · CoderAgent
│   ├── context/        RollingContextBuffer
│   ├── file/           FileManagementEngine (SAF CRUD + diff parser)
│   ├── indexer/        CodebaseIndexer · TreeSitterEngine (JNI + regex fallback)
│   ├── local/          LlamaEngine (JNI bridge stubs for llama.cpp)
│   ├── router/         RouterInterfaces · ModelProviders (OR/Gemini/Mistral/Cohere/Ollama)
│   │                   MultiAgentRouter
│   ├── shell/          TermuxEngine (RUN_COMMAND intent bridge)
│   └── storage/        Room: MessageEntity · SessionEntity · VectorEmbeddingEntity
│                       MessageDao · SessionDao · VectorEmbeddingDao · QuonxDatabase
└── ui/
    ├── MainActivity    Single-Activity host, ViewModel factory
    ├── chat/           QuonxChatScreen · QuonxViewModel · QuonxSettings
    │   └── components/ MessageBubble · DiffViewer · AgentStatusBadge · ProjectTreePanel
    ├── settings/       SettingsScreen (API keys, routing, local model config)
    └── theme/          QuonxIDETheme (dark cyber palette)
```

## Known Debt
- SAF tree permissions require runtime user interaction (ACTION_OPEN_DOCUMENT_TREE).
- Local LLM native execution (llama.cpp) requires cross-compilation for Android arm64-v8a.
- Streaming SSE for OpenRouter/Mistral uses chunked-simulation; real SSE parser can be added.
- Settings are in-memory only; DataStore persistence is wired but not yet fully connected.
- Vector embeddings stored as CSV; a real FAISS/Annoy index would improve RAG quality.
