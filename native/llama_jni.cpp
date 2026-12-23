// JNI bridge (Android and desktop) to pico_llama.h. Kotlin side: com.picochat.llama.LlamaBridge.
// Strings that may hold emoji travel as UTF-8 byte arrays: JNI's own string functions use
// "modified UTF-8" and would corrupt them.
#include <jni.h>

#include <string>
#include <vector>

#include "pico_llama.h"

namespace {

std::string to_string(JNIEnv *env, jbyteArray arr) {
    if (!arr) return {};
    jsize n = env->GetArrayLength(arr);
    std::string s(static_cast<size_t>(n), '\0');
    if (n > 0) env->GetByteArrayRegion(arr, 0, n, reinterpret_cast<jbyte *>(&s[0]));
    return s;
}

std::vector<std::string> to_strings(JNIEnv *env, jobjectArray arr) {
    std::vector<std::string> out;
    const jsize n = arr ? env->GetArrayLength(arr) : 0;
    for (jsize i = 0; i < n; i++) {
        auto item = static_cast<jbyteArray>(env->GetObjectArrayElement(arr, i));
        out.push_back(to_string(env, item));
        env->DeleteLocalRef(item);
    }
    return out;
}

std::vector<const char *> pointers(const std::vector<std::string> &v) {
    std::vector<const char *> out;
    for (const auto &s : v) out.push_back(s.c_str());
    return out;
}

void throw_state(JNIEnv *env, const char *msg) {
    if (env->ExceptionCheck()) return;
    jclass c = env->FindClass("java/lang/IllegalStateException");
    if (c) env->ThrowNew(c, msg);
}

struct Callback {
    JNIEnv *env;
    jobject target;
    jmethodID on_token;
};

bool forward_token(const char *bytes, int length, void *user) {
    auto *cb = static_cast<Callback *>(user);
    jbyteArray arr = cb->env->NewByteArray(length);
    if (!arr) return false;
    cb->env->SetByteArrayRegion(arr, 0, length, reinterpret_cast<const jbyte *>(bytes));
    jboolean go = cb->env->CallBooleanMethod(cb->target, cb->on_token, arr);
    cb->env->DeleteLocalRef(arr);
    return !cb->env->ExceptionCheck() && go;
}

pico_llama *handle_of(jlong h) { return reinterpret_cast<pico_llama *>(h); }

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL Java_com_picochat_llama_LlamaBridge_systemInfo(JNIEnv *env, jclass) {
    return env->NewStringUTF(pico_llama_system_info());
}

JNIEXPORT jlong JNICALL Java_com_picochat_llama_LlamaBridge_nativeLoad(JNIEnv *env, jclass, jbyteArray path, jbyteArray projector,
                                                                       jint contextSize, jint threads, jint gpu, jint compress) {
    char error[256] = "";
    const std::string p = to_string(env, path), proj = to_string(env, projector);
    const pico_load_options options{contextSize, threads, gpu, compress};
    pico_llama *h = pico_llama_load(p.c_str(), proj.empty() ? nullptr : proj.c_str(), &options, error, sizeof(error));
    if (!h) throw_state(env, error);
    return reinterpret_cast<jlong>(h);
}

JNIEXPORT jstring JNICALL Java_com_picochat_llama_LlamaBridge_nativeSummary(JNIEnv *env, jclass, jlong handle) {
    return env->NewStringUTF(pico_llama_summary(handle_of(handle)));
}

JNIEXPORT jboolean JNICALL Java_com_picochat_llama_LlamaBridge_nativeHasVision(JNIEnv *, jclass, jlong handle) {
    return pico_llama_has_vision(handle_of(handle));
}

JNIEXPORT void JNICALL Java_com_picochat_llama_LlamaBridge_nativeStop(JNIEnv *, jclass, jlong handle) { pico_llama_stop(handle_of(handle)); }

JNIEXPORT void JNICALL Java_com_picochat_llama_LlamaBridge_nativeFree(JNIEnv *, jclass, jlong handle) { pico_llama_free(handle_of(handle)); }

JNIEXPORT void JNICALL Java_com_picochat_llama_LlamaBridge_nativeGenerate(JNIEnv *env, jclass, jlong handle, jobjectArray roles,
                                                                          jobjectArray contents, jobjectArray images, jfloat temperature,
                                                                          jint topK, jfloat topP, jfloat minP, jfloat repeatPenalty, jint seed,
                                                                          jint maxTokens, jboolean side, jboolean eco, jobject callback) {
    jmethodID on_token = env->GetMethodID(env->GetObjectClass(callback), "onToken", "([B)Z");
    if (!on_token) return;  // NoSuchMethodError is already pending
    const auto r = to_strings(env, roles), c = to_strings(env, contents), i = to_strings(env, images);
    Callback cb{env, callback, on_token};
    const pico_sampling sampling{temperature, topK, topP, minP, repeatPenalty, seed};
    char error[256] = "";
    if (!pico_llama_generate(handle_of(handle), pointers(r).data(), pointers(c).data(), static_cast<int>(r.size()), pointers(i).data(),
                             static_cast<int>(i.size()), &sampling, maxTokens, side, eco, forward_token, &cb, error, sizeof(error))) {
        throw_state(env, error);
    }
}

}  // extern "C"
