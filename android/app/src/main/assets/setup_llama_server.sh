#!/data/data/com.termux/files/usr/bin/bash
# ─────────────────────────────────────────────────────────────────────────────
# Quonx Ultra IDE – Termux llama.cpp Server Setup Script
# ─────────────────────────────────────────────────────────────────────────────
#
# PURPOSE:
#   Install llama.cpp inside Termux and launch a local OpenAI-compatible
#   inference server on 127.0.0.1:8080 that the Quonx InferenceRouter can
#   talk to via the TermuxSocketBridge.
#
# USAGE:
#   Copy this file to your Termux home, then:
#     chmod +x setup_llama_server.sh
#     ./setup_llama_server.sh
#
# NOTES:
#   - Requires Termux with allow-external-apps = true in ~/.termux/termux.properties
#   - Model file (GGUF format) must be placed at ~/models/<model-name>.gguf
#   - Tested on Snapdragon 8 Gen 2 / Dimensity 9300 with Vulkan acceleration
#
# ─────────────────────────────────────────────────────────────────────────────

set -e

MODELS_DIR="$HOME/models"
DEFAULT_MODEL="codellama-7b-instruct.Q4_K_M.gguf"
SERVER_PORT=8080
SERVER_HOST="127.0.0.1"
NTHREADS=$(nproc 2>/dev/null || echo 4)
NCTX=4096
BATCH=512

echo "═══════════════════════════════════════════"
echo "  Quonx Ultra IDE – llama.cpp Server Setup"
echo "═══════════════════════════════════════════"
echo ""

# ── Step 1: Install dependencies ─────────────────────────────────────────────
echo "[1/4] Updating Termux packages…"
pkg update -y -q
pkg install -y -q clang cmake make git libandroid-spawn

# ── Step 2: Clone & build llama.cpp ──────────────────────────────────────────
if [ ! -d "$HOME/llama.cpp" ]; then
    echo "[2/4] Cloning llama.cpp…"
    git clone --depth 1 https://github.com/ggml-org/llama.cpp "$HOME/llama.cpp"
else
    echo "[2/4] llama.cpp already cloned, pulling latest…"
    git -C "$HOME/llama.cpp" pull --ff-only || true
fi

echo "[2/4] Building llama.cpp server (this takes ~5 min on first run)…"
cd "$HOME/llama.cpp"
cmake -B build \
    -DLLAMA_BUILD_SERVER=ON \
    -DGGML_VULKAN=ON \
    -DCMAKE_BUILD_TYPE=Release \
    2>/dev/null || cmake -B build -DLLAMA_BUILD_SERVER=ON -DCMAKE_BUILD_TYPE=Release
cmake --build build --target llama-server -j"$NTHREADS"

# ── Step 3: Model check ───────────────────────────────────────────────────────
echo "[3/4] Checking for model files…"
mkdir -p "$MODELS_DIR"
MODEL_PATH="$MODELS_DIR/$DEFAULT_MODEL"

if [ ! -f "$MODEL_PATH" ]; then
    echo ""
    echo "  ⚠  No model found at: $MODEL_PATH"
    echo ""
    echo "  Download a GGUF model and place it there. Example:"
    echo "    huggingface-cli download TheBloke/CodeLlama-7B-Instruct-GGUF \\"
    echo "      $DEFAULT_MODEL --local-dir $MODELS_DIR"
    echo ""
    echo "  Or grab a tiny test model (1.5B, ~1GB):"
    echo "    pkg install python"
    echo "    pip install huggingface_hub"
    echo "    huggingface-cli download Qwen/Qwen1.5-1.8B-Chat-GGUF \\"
    echo "      qwen1_5-1_8b-chat-q4_k_m.gguf --local-dir $MODELS_DIR"
    echo ""
    read -r -p "  Press Enter to start server without a model (chat endpoint only)…"
    MODEL_PATH=""
fi

# ── Step 4: Start server ──────────────────────────────────────────────────────
echo "[4/4] Starting llama.cpp server on $SERVER_HOST:$SERVER_PORT…"

SERVER_BIN="$HOME/llama.cpp/build/bin/llama-server"
if [ ! -f "$SERVER_BIN" ]; then
    SERVER_BIN="$HOME/llama.cpp/build/bin/server"
fi

ARGS=(
    --host "$SERVER_HOST"
    --port "$SERVER_PORT"
    --threads "$NTHREADS"
    --ctx-size "$NCTX"
    --batch-size "$BATCH"
    --chat-template llama3
    --log-disable
)

if [ -n "$MODEL_PATH" ]; then
    ARGS+=(--model "$MODEL_PATH" --n-gpu-layers 32)
fi

echo ""
echo "  Server command: $SERVER_BIN ${ARGS[*]}"
echo ""
echo "  The Quonx InferenceRouter will auto-detect this server."
echo "  Backend chip will show: 'Termux REST :$SERVER_PORT'"
echo ""
echo "  Press Ctrl+C to stop."
echo ""

exec "$SERVER_BIN" "${ARGS[@]}"
