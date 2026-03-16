#include <jni.h>
#include <string>
#include <android/log.h>

#define TAG "LlamaBridge"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

// ---------------------------------------------------------------------------
// JNI bridge for com.quonx.ide.engine.local.LlamaEngine
//
// Method signatures match the `external` declarations in LlamaEngine.kt:
//   private external fun nativeInitModel(modelPath: String): Boolean
//   private external fun nativeGenerate(prompt: String): String
//   private external fun nativeRelease()
//
// Stub implementation – returns placeholder values until a real cross-compiled
// llama.cpp library is linked against this module.
// ---------------------------------------------------------------------------

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_quonx_ide_engine_local_LlamaEngine_nativeInitModel(
        JNIEnv *env, jobject /* thiz */, jstring model_path) {
    const char *path = env->GetStringUTFChars(model_path, nullptr);
    LOGI("nativeInitModel: %s", path);
    env->ReleaseStringUTFChars(model_path, path);
    // Return JNI_FALSE until real llama.cpp is linked
    return JNI_FALSE;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_quonx_ide_engine_local_LlamaEngine_nativeGenerate(
        JNIEnv *env, jobject /* thiz */, jstring prompt) {
    const char *p = env->GetStringUTFChars(prompt, nullptr);
    LOGI("nativeGenerate (stub): %.80s", p);
    std::string response = "[llama.cpp stub] no model loaded – prompt was: ";
    response += p;
    env->ReleaseStringUTFChars(prompt, p);
    return env->NewStringUTF(response.c_str());
}

extern "C"
JNIEXPORT void JNICALL
Java_com_quonx_ide_engine_local_LlamaEngine_nativeRelease(
        JNIEnv * /* env */, jobject /* thiz */) {
    LOGI("nativeRelease (stub)");
}
