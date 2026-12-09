// Thin JNI bridge between Kotlin (AndroidLlamaBackend) and llama.cpp. Design §5.2.
// Rules: handle-based, every function returns a code or null on failure, the reason is kept in
// a thread-local string (nativeLastError). No C++ exception crosses JNI; bad input never aborts.
// The batch loop, stop checks and UTF-8 decoding live in shared Kotlin (LlamaInferenceEngine).

#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <cstring>
#include <mutex>
#include "llama.h"

#define TAG "PocketMindNative"
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

namespace {

thread_local std::string g_last_error;
std::once_flag g_backend_once;

struct Session {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    const llama_vocab *vocab = nullptr;
    llama_sampler *sampler = nullptr;
    llama_batch_ext *batch = nullptr;
    int32_t batch_capacity = 0;
};

void set_error(const std::string &msg) { g_last_error = msg; }

Session *as_session(jlong handle) {
    if (handle == 0) { set_error("invalid handle"); return nullptr; }
    return reinterpret_cast<Session *>(handle);
}

void log_callback(ggml_log_level level, const char *text, void *) {
    if (level >= GGML_LOG_LEVEL_WARN) LOGW("%s", text);
}

void free_session(Session *s) {
    if (!s) return;
    if (s->sampler) llama_sampler_free(s->sampler);
    if (s->batch) llama_batch_ext_free(s->batch);
    if (s->ctx) llama_free(s->ctx);
    if (s->model) llama_model_free(s->model);
    delete s;
}

std::string jstring_to_std(JNIEnv *env, jstring s) {
    if (!s) return {};
    const char *chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

// Java's modified UTF-8 cannot carry emoji safely, so text crosses JNI as raw UTF-8 bytes.
std::string jbytes_to_std(JNIEnv *env, jbyteArray bytes) {
    if (!bytes) return {};
    jsize len = env->GetArrayLength(bytes);
    std::string out(static_cast<size_t>(len), '\0');
    env->GetByteArrayRegion(bytes, 0, len, reinterpret_cast<jbyte *>(out.data()));
    return out;
}

jbyteArray std_to_jbytes(JNIEnv *env, const char *data, size_t len) {
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(len));
    if (arr && len > 0) env->SetByteArrayRegion(arr, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte *>(data));
    return arr;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_load(
        JNIEnv *env, jobject, jstring jpath, jint context_size, jint batch_size, jint threads,
        jboolean embeddings) {
    std::call_once(g_backend_once, [] {
        llama_log_set(log_callback, nullptr);
        llama_backend_init();
    });
    std::string path = jstring_to_std(env, jpath);
    if (path.empty()) { set_error("empty model path"); return 0; }
    FILE *f = fopen(path.c_str(), "rb");
    if (!f) { set_error("model file not found or not readable: " + path); return 0; }
    char magic[4] = {0};
    size_t n = fread(magic, 1, 4, f);
    fclose(f);
    if (n != 4 || std::memcmp(magic, "GGUF", 4) != 0) { set_error("not a GGUF file"); return 0; }

    auto *s = new (std::nothrow) Session();
    if (!s) { set_error("out of memory"); return 0; }

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0; // Android: CPU only (design §3.2)
    mp.load_mode = LLAMA_LOAD_MODE_MMAP; // weights stay in the page cache, not the Java heap
    s->model = llama_model_load_from_file(path.c_str(), mp);
    if (!s->model) { set_error("failed to load model (corrupt file or not enough memory)"); free_session(s); return 0; }
    s->vocab = llama_model_get_vocab(s->model);

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = static_cast<uint32_t>(context_size);
    cp.n_batch = static_cast<uint32_t>(batch_size);
    cp.n_ubatch = static_cast<uint32_t>(batch_size);
    cp.n_threads = threads;
    cp.n_threads_batch = threads;
    cp.embeddings = embeddings == JNI_TRUE;
    cp.no_perf = true;
    s->ctx = llama_init_from_model(s->model, cp);
    if (!s->ctx) { set_error("failed to create context (not enough memory?)"); free_session(s); return 0; }

    s->batch = llama_batch_ext_init(s->ctx);
    s->batch_capacity = batch_size;
    if (!s->batch) { set_error("failed to allocate batch"); free_session(s); return 0; }
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT void JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_free(JNIEnv *, jobject, jlong handle) {
    if (handle != 0) free_session(reinterpret_cast<Session *>(handle));
}

JNIEXPORT jintArray JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_tokenize(
        JNIEnv *env, jobject, jlong handle, jbyteArray jtext, jboolean add_special) {
    Session *s = as_session(handle);
    if (!s) return nullptr;
    std::string text = jbytes_to_std(env, jtext);
    int32_t needed = -llama_tokenize(s->vocab, text.c_str(), static_cast<int32_t>(text.size()),
                                     nullptr, 0, add_special == JNI_TRUE, true);
    if (needed < 0) needed = -needed;
    std::vector<llama_token> tokens(static_cast<size_t>(needed) + 1);
    int32_t count = llama_tokenize(s->vocab, text.c_str(), static_cast<int32_t>(text.size()),
                                   tokens.data(), static_cast<int32_t>(tokens.size()),
                                   add_special == JNI_TRUE, true);
    if (count < 0) { set_error("tokenize failed"); return nullptr; }
    jintArray out = env->NewIntArray(count);
    if (out && count > 0) env->SetIntArrayRegion(out, 0, count, tokens.data());
    return out;
}

/** Returns the prompt formatted with the model's built-in chat template, or null if it has none. */
JNIEXPORT jbyteArray JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_applyChatTemplate(
        JNIEnv *env, jobject, jlong handle, jobjectArray jroles, jobjectArray jcontents) {
    Session *s = as_session(handle);
    if (!s) return nullptr;
    const char *tmpl = llama_model_chat_template(s->model, nullptr);
    if (!tmpl) { set_error("model has no chat template"); return nullptr; }
    jsize n = env->GetArrayLength(jroles);
    std::vector<std::string> roles(n), contents(n);
    std::vector<llama_chat_message> msgs(n);
    for (jsize i = 0; i < n; i++) {
        roles[i] = jstring_to_std(env, (jstring) env->GetObjectArrayElement(jroles, i));
        contents[i] = jbytes_to_std(env, (jbyteArray) env->GetObjectArrayElement(jcontents, i));
    }
    for (jsize i = 0; i < n; i++) msgs[i] = {roles[i].c_str(), contents[i].c_str()};
    std::vector<char> buf(4096);
    int32_t len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
    if (len < 0) { set_error("chat template not supported"); return nullptr; }
    if (len > (int32_t) buf.size()) {
        buf.resize(static_cast<size_t>(len));
        len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
        if (len < 0) { set_error("chat template failed"); return nullptr; }
    }
    return std_to_jbytes(env, buf.data(), static_cast<size_t>(len));
}

/**
 * Decodes one batch of tokens at positions start_pos.. . If want_output, the last token gets
 * logits/embeddings. Returns 0 on success, 1 when the context is full, other values on error.
 */
JNIEXPORT jint JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_decode(
        JNIEnv *env, jobject, jlong handle, jintArray jtokens, jint start_pos, jboolean want_output) {
    Session *s = as_session(handle);
    if (!s) return -100;
    jsize n = env->GetArrayLength(jtokens);
    if (n <= 0) { set_error("empty batch"); return -101; }
    if (n > s->batch_capacity) { set_error("batch larger than batch size"); return -102; }
    if (start_pos + n > (jint) llama_n_ctx(s->ctx)) { set_error("context full"); return 1; }
    std::vector<jint> tokens(static_cast<size_t>(n));
    env->GetIntArrayRegion(jtokens, 0, n, tokens.data());
    llama_batch_ext_clear(s->batch);
    for (jsize i = 0; i < n; i++) {
        int32_t idx = llama_batch_ext_add_token(s->batch, 0, tokens[i]);
        if (idx < 0) { set_error("invalid token in batch"); return -103; }
        llama_pos pos = start_pos + i;
        llama_batch_ext_set_pos(s->batch, idx, &pos);
        llama_batch_ext_set_output_logits(s->batch, idx, want_output == JNI_TRUE && i == n - 1);
    }
    int32_t rc = llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch);
    if (rc != 0) set_error("llama_process returned " + std::to_string(rc));
    return rc;
}

JNIEXPORT jint JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_setSampler(
        JNIEnv *, jobject, jlong handle, jfloat temperature, jfloat top_p, jint seed) {
    Session *s = as_session(handle);
    if (!s) return -100;
    if (s->sampler) { llama_sampler_free(s->sampler); s->sampler = nullptr; }
    llama_sampler *chain = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (temperature <= 0.0f) {
        llama_sampler_chain_add(chain, llama_sampler_init_greedy());
    } else {
        // Small models loop without these: penalise the last 128 tokens, keep the 40 likeliest.
        llama_sampler_chain_add(chain, llama_sampler_init_penalties(llama_vocab_n_tokens(s->vocab), 128, 1.15f, 0.0f, 0.0f));
        llama_sampler_chain_add(chain, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(chain, llama_sampler_init_top_p(top_p, 1));
        llama_sampler_chain_add(chain, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(chain, llama_sampler_init_dist(seed < 0 ? LLAMA_DEFAULT_SEED : (uint32_t) seed));
    }
    s->sampler = chain;
    return 0;
}

/** Samples the next token from the last decoded output. Returns -1 on error. */
JNIEXPORT jint JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_sample(JNIEnv *, jobject, jlong handle) {
    Session *s = as_session(handle);
    if (!s) return -1;
    if (!s->sampler) { set_error("sampler not set"); return -1; }
    return llama_sampler_sample(s->sampler, s->ctx, -1);
}

JNIEXPORT jboolean JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_isEndOfGeneration(JNIEnv *, jobject, jlong handle, jint token) {
    Session *s = as_session(handle);
    return s && llama_vocab_is_eog(s->vocab, token) ? JNI_TRUE : JNI_FALSE;
}

/** Raw UTF-8 bytes of one token (may be part of a character). */
JNIEXPORT jbyteArray JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_tokenPiece(JNIEnv *env, jobject, jlong handle, jint token) {
    Session *s = as_session(handle);
    if (!s) return nullptr;
    char buf[256];
    int32_t n = llama_token_to_piece(s->vocab, token, buf, sizeof(buf), 0, false);
    if (n < 0) {
        std::vector<char> big(static_cast<size_t>(-n));
        n = llama_token_to_piece(s->vocab, token, big.data(), (int32_t) big.size(), 0, false);
        return n < 0 ? std_to_jbytes(env, "", 0) : std_to_jbytes(env, big.data(), static_cast<size_t>(n));
    }
    return std_to_jbytes(env, buf, static_cast<size_t>(n));
}

JNIEXPORT void JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_clearKv(JNIEnv *, jobject, jlong handle) {
    Session *s = as_session(handle);
    if (s) llama_memory_clear(llama_get_memory(s->ctx), true);
}

JNIEXPORT jint JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_contextSize(JNIEnv *, jobject, jlong handle) {
    Session *s = as_session(handle);
    return s ? (jint) llama_n_ctx(s->ctx) : 0;
}

JNIEXPORT jint JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_embeddingSize(JNIEnv *, jobject, jlong handle) {
    Session *s = as_session(handle);
    return s ? llama_model_n_embd(s->model) : 0;
}

/** Pooled embedding of sequence 0 after decode (embedding context), or last-token embedding. */
JNIEXPORT jfloatArray JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_embedding(JNIEnv *env, jobject, jlong handle) {
    Session *s = as_session(handle);
    if (!s) return nullptr;
    const int32_t n = llama_model_n_embd(s->model);
    const float *v = llama_get_embeddings_seq(s->ctx, 0);
    if (!v) v = llama_get_embeddings_ith(s->ctx, -1);
    if (!v) { set_error("no embeddings (is this an embedding model?)"); return nullptr; }
    jfloatArray out = env->NewFloatArray(n);
    if (out) env->SetFloatArrayRegion(out, 0, n, v);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_lastError(JNIEnv *env, jobject) {
    return env->NewStringUTF(g_last_error.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_akash_pocketmind_inferencellamacpp_NativeLlama_systemInfo(JNIEnv *env, jobject) {
    return env->NewStringUTF(llama_print_system_info());
}

} // extern "C"
