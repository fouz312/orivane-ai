#include <jni.h>

#include <atomic>
#include <string>
#include <vector>

#include "llama.h"

namespace {

llama_model *g_model = nullptr;
llama_context *g_ctx = nullptr;
std::atomic<bool> g_cancel{false};

void free_all() {
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
}

// Moves complete UTF-8 characters from "pending" into "out".
// Incomplete characters stay in "pending" until the next piece arrives.
void take_complete(std::string &pending, std::string &out) {
    size_t i = 0;
    while (i < pending.size()) {
        unsigned char c = static_cast<unsigned char>(pending[i]);
        size_t len = c < 0x80 ? 1 : (c >> 5) == 0x6 ? 2 : (c >> 4) == 0xE ? 3 : (c >> 3) == 0x1E ? 4 : 0;
        if (len == 0) { i++; continue; }
        if (i + len > pending.size()) break;
        bool ok = true;
        for (size_t k = 1; k < len; k++) {
            if ((static_cast<unsigned char>(pending[i + k]) & 0xC0) != 0x80) ok = false;
        }
        if (ok) { out.append(pending, i, len); i += len; } else { i++; }
    }
    pending.erase(0, i);
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_orivane_ai_LlamaEngine_loadModel(JNIEnv *env, jobject, jstring path, jint nCtx, jint nThreads) {
    free_all();
    llama_backend_init();
    const char *p = env->GetStringUTFChars(path, nullptr);
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    g_model = llama_model_load_from_file(p, mp);
    env->ReleaseStringUTFChars(path, p);
    if (!g_model) return env->NewStringUTF("Could not load the model file.");

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = static_cast<uint32_t>(nCtx);
    cp.n_batch = static_cast<uint32_t>(nCtx);
    cp.n_threads = nThreads;
    cp.n_threads_batch = nThreads;
    g_ctx = llama_init_from_model(g_model, cp);
    if (!g_ctx) {
        free_all();
        return env->NewStringUTF("Not enough memory to start the model.");
    }
    return env->NewStringUTF("");
}

extern "C" JNIEXPORT void JNICALL
Java_com_orivane_ai_LlamaEngine_unloadModel(JNIEnv *, jobject) {
    free_all();
}

extern "C" JNIEXPORT void JNICALL
Java_com_orivane_ai_LlamaEngine_cancel(JNIEnv *, jobject) {
    g_cancel = true;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_orivane_ai_LlamaEngine_generate(JNIEnv *env, jobject, jstring prompt, jint maxTokens, jobject sink) {
    if (!g_model || !g_ctx) return env->NewStringUTF("No model is loaded.");
    g_cancel = false;

    jclass cls = env->GetObjectClass(sink);
    jmethodID onToken = env->GetMethodID(cls, "onToken", "([B)Z");
    if (!onToken) return env->NewStringUTF("Internal error: callback not found.");

    const char *raw = env->GetStringUTFChars(prompt, nullptr);
    std::string text(raw);
    env->ReleaseStringUTFChars(prompt, raw);

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    std::vector<llama_token> tokens(text.size() + 16);
    int n = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                           tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
    if (n < 0) {
        tokens.resize(static_cast<size_t>(-n));
        n = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                           tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
    }
    if (n <= 0) return env->NewStringUTF("Could not read the prompt.");

    const int nCtx = static_cast<int>(llama_n_ctx(g_ctx));
    if (n >= nCtx - 8) return env->NewStringUTF("The conversation is too long for this model.");

    llama_memory_clear(llama_get_memory(g_ctx), true);
    if (llama_decode(g_ctx, llama_batch_get_one(tokens.data(), n)) != 0) {
        return env->NewStringUTF("The model failed while reading the prompt.");
    }

    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::string pending, out;
    std::string error;
    int position = n;

    for (int i = 0; i < maxTokens && position < nCtx - 1 && !g_cancel; i++) {
        llama_token tok = llama_sampler_sample(smpl, g_ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) break;

        char buf[256];
        int len = llama_token_to_piece(vocab, tok, buf, sizeof(buf), 0, false);
        if (len > 0) pending.append(buf, static_cast<size_t>(len));
        take_complete(pending, out);

        if (!out.empty()) {
            jbyteArray arr = env->NewByteArray(static_cast<jsize>(out.size()));
            env->SetByteArrayRegion(arr, 0, static_cast<jsize>(out.size()),
                                    reinterpret_cast<const jbyte *>(out.data()));
            jboolean keepGoing = env->CallBooleanMethod(sink, onToken, arr);
            env->DeleteLocalRef(arr);
            out.clear();
            if (env->ExceptionCheck()) { env->ExceptionClear(); break; }
            if (!keepGoing) break;
        }

        if (llama_decode(g_ctx, llama_batch_get_one(&tok, 1)) != 0) {
            error = "The model stopped unexpectedly.";
            break;
        }
        position++;
    }

    llama_sampler_free(smpl);
    return env->NewStringUTF(error.c_str());
}
