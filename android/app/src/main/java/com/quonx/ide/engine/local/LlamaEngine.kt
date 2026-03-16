package com.quonx.ide.engine.local

/**
 * LlamaEngine
 *
 * JNI bridge to the native llama.cpp library (llama-android.so).
 * The native library is compiled from `src/main/cpp/llama-bridge.cpp`.
 *
 * Usage:
 *   val engine = LlamaEngine()
 *   if (engine.initModel("/data/user/0/.../models/codellama-7b.gguf")) {
 *       val response = engine.generate("Write a hello world in Kotlin")
 *       engine.release()
 *   }
 *
 * When the native library is not present (simulator, CI, partial builds)
 * the class gracefully stubs all calls and returns placeholder text so the
 * rest of the app remains functional.
 */
class LlamaEngine {

    private var modelLoaded = false

    private val nativeAvailable: Boolean by lazy {
        try {
            System.loadLibrary("llama-android")
            true
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    /**
     * Load a GGUF model file from [modelPath].
     * Returns true on success.
     */
    fun initModel(modelPath: String): Boolean {
        if (!nativeAvailable) return false
        return try {
            val result = nativeInitModel(modelPath)
            modelLoaded = result
            result
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Run inference on [prompt] and return the generated text.
     */
    fun generate(prompt: String): String {
        if (!nativeAvailable || !modelLoaded) {
            return "[llama.cpp] Native engine unavailable. " +
                    "Ensure the .so is compiled and a GGUF model is loaded."
        }
        return try {
            nativeGenerate(prompt)
        } catch (e: Exception) {
            "[llama.cpp error] ${e.message}"
        }
    }

    /**
     * Free model weights from memory.
     */
    fun release() {
        if (nativeAvailable && modelLoaded) {
            try { nativeRelease() } catch (_: Exception) {}
            modelLoaded = false
        }
    }

    fun isLoaded(): Boolean = modelLoaded && nativeAvailable

    // ── JNI declarations ───────────────────────────────────────────────────────

    private external fun nativeInitModel(modelPath: String): Boolean
    private external fun nativeGenerate(prompt: String): String
    private external fun nativeRelease()
}
