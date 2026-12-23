#include <jni.h>
#include <android/log.h>
#include "llama.h"

#include <atomic>
#include <chrono>
#include <cstring>
#include <memory>
#include <mutex>
#include <sstream>
#include <string>
#include <vector>

#define LOG_TAG "MagnitudeLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct EngineInstance {
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
    const llama_vocab* vocab = nullptr;
    int n_threads = 4;
    std::atomic<bool> cancel_requested{false};
    std::mutex gen_mutex;
};

static std::once_flag g_backend_init_flag;
static std::mutex g_error_mutex;
static std::string g_last_error;

void setLastError(const std::string& msg) {
    std::lock_guard<std::mutex> lock(g_error_mutex);
    g_last_error = msg;
}

std::string getLastErrorStr() {
    std::lock_guard<std::mutex> lock(g_error_mutex);
    return g_last_error;
}

void androidLlamaLog(enum ggml_log_level level, const char* text, void* /* user_data */) {
    if (!text) return;
    int prio = ANDROID_LOG_INFO;
    if (level == GGML_LOG_LEVEL_ERROR) {
        prio = ANDROID_LOG_ERROR;
        setLastError(text);
    } else if (level == GGML_LOG_LEVEL_WARN) {
        prio = ANDROID_LOG_WARN;
    }
    __android_log_print(prio, LOG_TAG, "%s", text);
}

void ensureBackendInitialized() {
    std::call_once(g_backend_init_flag, []() {
        llama_log_set(androidLlamaLog, nullptr);
        llama_backend_init();
        LOGI("llama_backend_init completed");
    });
}

std::string jsonEscape(const std::string& input) {
    std::string out;
    out.reserve(input.size() + 8);
    for (unsigned char c : input) {
        switch (c) {
            case '"':  out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out += static_cast<char>(c);
                }
                break;
        }
    }
    return out;
}

} // namespace

extern "C" JNIEXPORT void JNICALL
Java_dev_magnitude_android_nativebridge_NativeInference_initBackend(
        JNIEnv* /* env */,
        jobject /* this */) {
    ensureBackendInitialized();
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_magnitude_android_nativebridge_NativeInference_getLastError(
        JNIEnv* env,
        jobject /* this */) {
    return env->NewStringUTF(getLastErrorStr().c_str());
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_magnitude_android_nativebridge_NativeInference_loadModel(
        JNIEnv* env,
        jobject /* this */,
        jstring path,
        jint nCtx,
        jint nBatch,
        jint nThreads,
        jboolean useMmap,
        jboolean useMlock) {
    ensureBackendInitialized();
    setLastError("");

    const char* cPath = env->GetStringUTFChars(path, nullptr);
    if (!cPath) {
        setLastError("Invalid model path string");
        return 0;
    }

    llama_model_params mparams = llama_model_default_params();
    if (useMmap == JNI_TRUE && useMlock == JNI_TRUE) {
        mparams.load_mode = LLAMA_LOAD_MODE_MMAP_MLOCK;
    } else if (useMmap == JNI_TRUE) {
        mparams.load_mode = LLAMA_LOAD_MODE_MMAP;
    } else if (useMlock == JNI_TRUE) {
        mparams.load_mode = LLAMA_LOAD_MODE_MLOCK;
    } else {
        mparams.load_mode = LLAMA_LOAD_MODE_AUTO;
    }
    mparams.lazy_mode = LLAMA_LAZY_MODE_AUTO;
    mparams.n_gpu_layers = 0; // CPU + mmap flash tiering on Android

    LOGI("Loading model from %s (load_mode=%d, threads=%d, ctx=%d)",
         cPath, static_cast<int>(mparams.load_mode), nThreads, nCtx);

    llama_model* model = llama_model_load_from_file(cPath, mparams);
    env->ReleaseStringUTFChars(path, cPath);

    if (!model) {
        if (getLastErrorStr().empty()) {
            setLastError("llama_model_load_from_file returned null (check GGUF format or free RAM)");
        }
        LOGE("Failed to load GGUF model: %s", getLastErrorStr().c_str());
        return 0;
    }

    int targetCtx = nCtx > 0 ? nCtx : 2048;
    int targetBatch = nBatch > 0 ? nBatch : 256;
    llama_context* ctx = nullptr;

    // Auto-fallback context size if device RAM is tight
    const int ctxCandidates[3] = { targetCtx, std::min(targetCtx, 1024), 512 };
    for (int i = 0; i < 3; ++i) {
        int tryCtx = ctxCandidates[i];
        if (i > 0 && tryCtx == ctxCandidates[i - 1]) continue;
        llama_context_params cparams = llama_context_default_params();
        cparams.n_ctx = static_cast<uint32_t>(tryCtx);
        cparams.n_batch = static_cast<uint32_t>(std::min(targetBatch, tryCtx));
        cparams.n_threads = nThreads > 0 ? nThreads : 4;
        cparams.n_threads_batch = cparams.n_threads;

        ctx = llama_init_from_model(model, cparams);
        if (ctx) {
            LOGI("Created llama_context with n_ctx=%d", tryCtx);
            break;
        }
    }

    if (!ctx) {
        if (getLastErrorStr().empty()) {
            setLastError("Failed to allocate KV cache context (insufficient RAM)");
        }
        LOGE("Failed to create llama_context");
        llama_model_free(model);
        return 0;
    }

    auto* inst = new EngineInstance();
    inst->model = model;
    inst->ctx = ctx;
    inst->vocab = llama_model_get_vocab(model);
    inst->n_threads = nThreads > 0 ? nThreads : 4;

    return reinterpret_cast<jlong>(inst);
}

extern "C" JNIEXPORT void JNICALL
Java_dev_magnitude_android_nativebridge_NativeInference_unloadModel(
        JNIEnv* /* env */,
        jobject /* this */,
        jlong handle) {
    if (handle == 0) return;
    auto* inst = reinterpret_cast<EngineInstance*>(handle);
    inst->cancel_requested.store(true);
    std::lock_guard<std::mutex> lock(inst->gen_mutex);
    if (inst->ctx) llama_free(inst->ctx);
    if (inst->model) llama_model_free(inst->model);
    delete inst;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_magnitude_android_nativebridge_NativeInference_cancelGeneration(
        JNIEnv* /* env */,
        jobject /* this */,
        jlong handle) {
    if (handle == 0) return;
    auto* inst = reinterpret_cast<EngineInstance*>(handle);
    inst->cancel_requested.store(true);
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_magnitude_android_nativebridge_NativeInference_getModelInfoJson(
        JNIEnv* env,
        jobject /* this */,
        jlong handle) {
    if (handle == 0) return env->NewStringUTF("{}");
    auto* inst = reinterpret_cast<EngineInstance*>(handle);

    char desc[256] = {0};
    llama_model_desc(inst->model, desc, sizeof(desc));

    uint64_t nParams = llama_model_n_params(inst->model);
    uint64_t sizeBytes = llama_model_size(inst->model);
    int32_t nCtxTrain = llama_model_n_ctx_train(inst->model);
    int32_t nEmbd = llama_model_n_embd(inst->model);
    int32_t nLayer = llama_model_n_layer(inst->model);

    std::ostringstream ss;
    ss << "{"
       << "\"description\":\"" << jsonEscape(desc) << "\","
       << "\"nParams\":" << nParams << ","
       << "\"sizeBytes\":" << sizeBytes << ","
       << "\"nCtxTrain\":" << nCtxTrain << ","
       << "\"nEmbd\":" << nEmbd << ","
       << "\"nLayer\":" << nLayer
       << "}";

    return env->NewStringUTF(ss.str().c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_magnitude_android_nativebridge_NativeInference_formatChatPrompt(
        JNIEnv* env,
        jobject /* this */,
        jlong handle,
        jobjectArray roles,
        jobjectArray contents,
        jboolean addAssistant) {
    if (handle == 0) return env->NewStringUTF("");
    auto* inst = reinterpret_cast<EngineInstance*>(handle);

    jsize count = env->GetArrayLength(roles);
    std::vector<std::string> roleStrs(count);
    std::vector<std::string> contentStrs(count);
    std::vector<llama_chat_message> msgs(count);

    for (jsize i = 0; i < count; ++i) {
        auto jRole = static_cast<jstring>(env->GetObjectArrayElement(roles, i));
        auto jContent = static_cast<jstring>(env->GetObjectArrayElement(contents, i));
        const char* r = env->GetStringUTFChars(jRole, nullptr);
        const char* c = env->GetStringUTFChars(jContent, nullptr);
        roleStrs[i] = r ? r : "user";
        contentStrs[i] = c ? c : "";
        if (r) env->ReleaseStringUTFChars(jRole, r);
        if (c) env->ReleaseStringUTFChars(jContent, c);
        env->DeleteLocalRef(jRole);
        env->DeleteLocalRef(jContent);
        msgs[i] = {roleStrs[i].c_str(), contentStrs[i].c_str()};
    }

    const char* tmpl = llama_model_chat_template(inst->model, nullptr);
    int32_t needed = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), addAssistant == JNI_TRUE, nullptr, 0);
    if (needed <= 0) {
        // Fallback to ChatML formatting
        std::ostringstream fallback;
        for (jsize i = 0; i < count; ++i) {
            fallback << "<|im_start|>" << roleStrs[i] << "\n" << contentStrs[i] << "<|im_end|>\n";
        }
        if (addAssistant == JNI_TRUE) {
            fallback << "<|im_start|>assistant\n";
        }
        return env->NewStringUTF(fallback.str().c_str());
    }

    std::vector<char> buf(needed + 1, 0);
    int32_t written = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), addAssistant == JNI_TRUE, buf.data(), static_cast<int32_t>(buf.size()));
    if (written < 0) written = 0;
    return env->NewStringUTF(std::string(buf.data(), written).c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_magnitude_android_nativebridge_NativeInference_generateStream(
        JNIEnv* env,
        jobject /* this */,
        jlong handle,
        jstring prompt,
        jint maxTokens,
        jfloat temperature,
        jfloat topP,
        jobject callback) {
    if (handle == 0) {
        return env->NewStringUTF("{\"error\":\"Model not loaded\"}");
    }

    auto* inst = reinterpret_cast<EngineInstance*>(handle);
    std::lock_guard<std::mutex> lock(inst->gen_mutex);
    inst->cancel_requested.store(false);

    jclass cbClass = env->GetObjectClass(callback);
    jmethodID onTokenMethod = env->GetMethodID(cbClass, "onTokenBytes", "([B)Z");
    if (!onTokenMethod) {
        return env->NewStringUTF("{\"error\":\"Missing onTokenBytes callback\"}");
    }

    const char* cPrompt = env->GetStringUTFChars(prompt, nullptr);
    std::string promptStr = cPrompt ? cPrompt : "";
    if (cPrompt) env->ReleaseStringUTFChars(prompt, cPrompt);

    // Clear KV cache for clean turn
    llama_memory_clear(llama_get_memory(inst->ctx), true);

    const int nCtx = static_cast<int>(llama_n_ctx(inst->ctx));
    std::vector<llama_token> tokens(promptStr.size() + 16);
    int nPrompt = llama_tokenize(
        inst->vocab,
        promptStr.c_str(),
        static_cast<int32_t>(promptStr.size()),
        tokens.data(),
        static_cast<int32_t>(tokens.size()),
        true,
        true
    );
    if (nPrompt < 0) {
        tokens.resize(-nPrompt);
        nPrompt = llama_tokenize(
            inst->vocab,
            promptStr.c_str(),
            static_cast<int32_t>(promptStr.size()),
            tokens.data(),
            static_cast<int32_t>(tokens.size()),
            true,
            true
        );
    }
    if (nPrompt <= 0) {
        return env->NewStringUTF("{\"error\":\"Tokenization failed\"}");
    }
    tokens.resize(nPrompt);

    if (nPrompt >= nCtx) {
        int keep = nCtx - 64;
        if (keep < 1) keep = 1;
        tokens.erase(tokens.begin(), tokens.end() - keep);
        nPrompt = static_cast<int>(tokens.size());
    }

    auto tPromptStart = std::chrono::steady_clock::now();

    const int nBatch = static_cast<int>(llama_n_batch(inst->ctx));
    for (int i = 0; i < nPrompt; i += nBatch) {
        if (inst->cancel_requested.load()) {
            return env->NewStringUTF("{\"cancelled\":true,\"promptTokens\":0,\"generatedTokens\":0,\"tokensPerSec\":0.0}");
        }
        int chunk = std::min(nBatch, nPrompt - i);
        llama_batch batch = llama_batch_get_one(tokens.data() + i, chunk);
        if (llama_decode(inst->ctx, batch) != 0) {
            return env->NewStringUTF("{\"error\":\"Prompt decode failed\"}");
        }
    }

    auto tPromptEnd = std::chrono::steady_clock::now();
    double promptMs = std::chrono::duration<double, std::milli>(tPromptEnd - tPromptStart).count();

    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    llama_sampler* smpl = llama_sampler_chain_init(sparams);
    if (temperature <= 0.0f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(topP > 0.0f ? topP : 0.9f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    int generated = 0;
    int maxGen = maxTokens > 0 ? maxTokens : 512;
    if (nPrompt + maxGen > nCtx) {
        maxGen = std::max(1, nCtx - nPrompt);
    }

    auto tEvalStart = std::chrono::steady_clock::now();
    std::string pendingUtf8;

    for (int step = 0; step < maxGen; ++step) {
        if (inst->cancel_requested.load()) break;

        llama_token newToken = llama_sampler_sample(smpl, inst->ctx, -1);
        if (llama_vocab_is_eog(inst->vocab, newToken)) {
            break;
        }

        char piece[256];
        int n = llama_token_to_piece(inst->vocab, newToken, piece, sizeof(piece), 0, false);
        if (n > 0) {
            jbyteArray jBytes = env->NewByteArray(n);
            if (jBytes) {
                env->SetByteArrayRegion(jBytes, 0, n, reinterpret_cast<const jbyte*>(piece));
                jboolean keepGoing = env->CallBooleanMethod(callback, onTokenMethod, jBytes);
                env->DeleteLocalRef(jBytes);
                if (keepGoing == JNI_FALSE) {
                    inst->cancel_requested.store(true);
                    break;
                }
            }
        }

        generated++;
        llama_batch nextBatch = llama_batch_get_one(&newToken, 1);
        if (llama_decode(inst->ctx, nextBatch) != 0) {
            break;
        }
    }

    auto tEvalEnd = std::chrono::steady_clock::now();
    double evalMs = std::chrono::duration<double, std::milli>(tEvalEnd - tEvalStart).count();
    double tps = evalMs > 0.0 ? (generated * 1000.0 / evalMs) : 0.0;

    llama_sampler_free(smpl);

    std::ostringstream res;
    res << "{"
        << "\"promptTokens\":" << nPrompt << ","
        << "\"generatedTokens\":" << generated << ","
        << "\"promptMs\":" << promptMs << ","
        << "\"evalMs\":" << evalMs << ","
        << "\"tokensPerSec\":" << tps << ","
        << "\"cancelled\":" << (inst->cancel_requested.load() ? "true" : "false")
        << "}";

    return env->NewStringUTF(res.str().c_str());
}
