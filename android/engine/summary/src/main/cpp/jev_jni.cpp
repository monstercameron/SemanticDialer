// Android JNI bridge for Jev-Style-2B-Decision-v4.2 GGUF using stock llama.cpp.
// Implements the exact block-causal non-causal attention protocol from jev_score_v2.cpp:
//   - Context created once with LLAMA_ATTENTION_TYPE_NON_CAUSAL, n_batch = n_ubatch = 2048.
//   - State prefix decoded once into seq 0; each binary [noul] question copied into seq 1,
//     decoded in one block, and scored at the two " ->" slot tokens as logit(" yes") - logit(" no").

#include <jni.h>
#include <android/log.h>
#include "llama.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

#define JEV_TAG "SmartDialerJev"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, JEV_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, JEV_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, JEV_TAG, __VA_ARGS__)

namespace {

constexpr int32_t BLOCK_SIZE = 2048;
constexpr int32_t MAX_CTX = 4096;
constexpr int32_t MAX_OUTPUTS = 64;

std::once_flag g_backend_once;

struct JevSession {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    llama_token tok_yes = 9542;
    llama_token tok_no = 874;
    llama_token tok_arrow = 1411;
    std::vector<llama_token> tok_newline;
    std::vector<llama_token> tok_false_prefix;
    std::vector<llama_token> tok_true_prefix;
};

void silent_log_callback(ggml_log_level level, const char * text, void *) {
    if (level == GGML_LOG_LEVEL_ERROR && text != nullptr) {
        LOGE("%s", text);
    }
}

std::vector<llama_token> tokenize_plain(const llama_vocab * vocab, const std::string & text) {
    if (text.empty()) return {};
    int32_t cap = static_cast<int32_t>(text.size()) + 16;
    std::vector<llama_token> out(cap);
    int32_t n = llama_tokenize(
        vocab,
        text.c_str(),
        static_cast<int32_t>(text.size()),
        out.data(),
        cap,
        /* add_special = */ false,
        /* parse_special = */ false
    );
    if (n < 0) {
        out.resize(-n);
        n = llama_tokenize(
            vocab,
            text.c_str(),
            static_cast<int32_t>(text.size()),
            out.data(),
            static_cast<int32_t>(out.size()),
            false,
            false
        );
    }
    if (n < 0) return {};
    out.resize(n);
    return out;
}

bool decode_block(
    llama_context * ctx,
    const std::vector<llama_token> & ids,
    int32_t off,
    int32_t len,
    int32_t pos0,
    llama_seq_id seq,
    const std::vector<int32_t> & want_slots,
    std::vector<std::pair<int32_t, int32_t>> & out_got
) {
    out_got.clear();
    if (len <= 0 || len > BLOCK_SIZE) return false;
    llama_batch batch = llama_batch_init(len, 0, 1);
    batch.n_tokens = len;
    for (int32_t j = 0; j < len; ++j) {
        batch.token[j] = ids[off + j];
        batch.pos[j] = pos0 + j;
        batch.n_seq_id[j] = 1;
        batch.seq_id[j][0] = seq;
        batch.logits[j] = 0;
    }
    for (size_t w = 0; w < want_slots.size(); ++w) {
        const int32_t rel = want_slots[w] - pos0;
        if (rel >= 0 && rel < len) {
            batch.logits[rel] = 1;
            out_got.emplace_back(static_cast<int32_t>(w), rel);
        }
    }
    const int rc = llama_decode(ctx, batch);
    llama_batch_free(batch);
    return rc == 0;
}

std::string jstring_to_utf8(JNIEnv * env, jstring value) {
    if (!value) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_dev_smartdialer_engine_summary_JevNative_nativeLoad(
    JNIEnv * env,
    jobject /* thiz */,
    jstring jModelPath,
    jint threads
) {
    std::call_once(g_backend_once, []() {
        llama_log_set(silent_log_callback, nullptr);
        llama_backend_init();
    });

    const std::string path = jstring_to_utf8(env, jModelPath);
    if (path.empty()) return 0;

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;

    llama_model * model = llama_model_load_from_file(path.c_str(), mparams);
    if (!model) {
        LOGE("Failed to load GGUF model from %s", path.c_str());
        return 0;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = MAX_CTX;
    cparams.n_batch = BLOCK_SIZE;
    cparams.n_ubatch = BLOCK_SIZE;
    cparams.n_seq_max = 2;
    cparams.n_outputs_max = MAX_OUTPUTS;
    cparams.attention_type = LLAMA_ATTENTION_TYPE_NON_CAUSAL;
    // CPU backend keeps flash attention disabled for exact parity (jev_score_v2.cpp).
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_DISABLED;
    const int n_threads = std::max(1, static_cast<int>(threads));
    cparams.n_threads = n_threads;
    cparams.n_threads_batch = n_threads;

    llama_context * ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        LOGE("Failed to create llama_context");
        llama_model_free(model);
        return 0;
    }

    auto * session = new JevSession();
    session->model = model;
    session->ctx = ctx;
    session->vocab = llama_model_get_vocab(model);

    // Resolve slot token IDs from the GGUF vocabulary (fall back to v4.2 readout_config IDs).
    auto yes_ids = tokenize_plain(session->vocab, " yes");
    auto no_ids = tokenize_plain(session->vocab, " no");
    auto arrow_ids = tokenize_plain(session->vocab, " ->");
    if (yes_ids.size() == 1) session->tok_yes = yes_ids[0];
    if (no_ids.size() == 1) session->tok_no = no_ids[0];
    if (arrow_ids.size() == 1) session->tok_arrow = arrow_ids[0];
    session->tok_newline = tokenize_plain(session->vocab, "\n");
    session->tok_false_prefix = tokenize_plain(session->vocab, "- ");
    session->tok_true_prefix = tokenize_plain(session->vocab, "- ");
    LOGI("Loaded Jev GGUF: yes=%d no=%d arrow=%d", session->tok_yes, session->tok_no, session->tok_arrow);

    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_dev_smartdialer_engine_summary_JevNative_nativeScoreBinaryQuestions(
    JNIEnv * env,
    jobject /* thiz */,
    jlong handle,
    jstring jStateText,
    jobjectArray jQuestions,
    jobjectArray jFalseCriteria,
    jobjectArray jTrueCriteria,
    jfloat temperature
) {
    auto * session = reinterpret_cast<JevSession *>(handle);
    if (!session || !session->ctx || !session->vocab) return nullptr;

    const jsize count = env->GetArrayLength(jQuestions);
    if (count <= 0) return env->NewFloatArray(0);

    const std::string state = jstring_to_utf8(env, jStateText);
    const std::string prefix_text = "State:\n" + state + "\n\n";
    std::vector<llama_token> prefix = tokenize_plain(session->vocab, prefix_text);
    // Keep prefix well within context budget (leaving >= 1024 tokens for question block).
    const int32_t max_prefix = MAX_CTX - 1024;
    if (static_cast<int32_t>(prefix.size()) > max_prefix) {
        prefix.resize(max_prefix);
    }
    const int32_t n_prefix = static_cast<int32_t>(prefix.size());

    llama_memory_t mem = llama_get_memory(session->ctx);
    llama_memory_clear(mem, true);

    std::vector<std::pair<int32_t, int32_t>> got;
    for (int32_t pos = 0; pos < n_prefix; pos += BLOCK_SIZE) {
        const int32_t len = std::min(BLOCK_SIZE, n_prefix - pos);
        if (!decode_block(session->ctx, prefix, pos, len, pos, 0, {}, got)) {
            llama_memory_clear(mem, true);
            return nullptr;
        }
    }

    const double inv_temp = (temperature > 0.0f) ? (1.0 / static_cast<double>(temperature)) : 1.0;
    std::vector<float> probs(count, 0.0f);

    for (jsize i = 0; i < count; ++i) {
        auto jq = static_cast<jstring>(env->GetObjectArrayElement(jQuestions, i));
        auto jf = static_cast<jstring>(env->GetObjectArrayElement(jFalseCriteria, i));
        auto jt = static_cast<jstring>(env->GetObjectArrayElement(jTrueCriteria, i));
        const std::string q_text = jstring_to_utf8(env, jq);
        const std::string f_text = jstring_to_utf8(env, jf);
        const std::string t_text = jstring_to_utf8(env, jt);
        env->DeleteLocalRef(jq);
        env->DeleteLocalRef(jf);
        env->DeleteLocalRef(jt);

        std::vector<llama_token> q_ids = tokenize_plain(
            session->vocab,
            "Question [noul]: " + q_text + "\nOptions:\n"
        );
        q_ids.insert(q_ids.end(), session->tok_false_prefix.begin(), session->tok_false_prefix.end());
        auto f_toks = tokenize_plain(session->vocab, "false: " + f_text);
        q_ids.insert(q_ids.end(), f_toks.begin(), f_toks.end());
        q_ids.push_back(session->tok_arrow);
        const int32_t slot_false = n_prefix + static_cast<int32_t>(q_ids.size()) - 1;
        q_ids.insert(q_ids.end(), session->tok_newline.begin(), session->tok_newline.end());

        q_ids.insert(q_ids.end(), session->tok_true_prefix.begin(), session->tok_true_prefix.end());
        auto t_toks = tokenize_plain(session->vocab, "true: " + t_text);
        q_ids.insert(q_ids.end(), t_toks.begin(), t_toks.end());
        q_ids.push_back(session->tok_arrow);
        const int32_t slot_true = n_prefix + static_cast<int32_t>(q_ids.size()) - 1;
        q_ids.insert(q_ids.end(), session->tok_newline.begin(), session->tok_newline.end());

        const int32_t q_len = static_cast<int32_t>(q_ids.size());
        if (q_len <= 0 || q_len > BLOCK_SIZE || n_prefix + q_len > MAX_CTX) {
            LOGW("Question %d exceeded block/context size (%d)", static_cast<int>(i), q_len);
            probs[i] = 0.0f;
            continue;
        }

        llama_memory_seq_rm(mem, 1, -1, -1);
        if (n_prefix > 0) {
            llama_memory_seq_cp(mem, 0, 1, -1, -1);
        }

        std::vector<int32_t> slots = {slot_false, slot_true};
        if (!decode_block(session->ctx, q_ids, 0, q_len, n_prefix, 1, slots, got)) {
            llama_memory_seq_rm(mem, 1, -1, -1);
            llama_memory_clear(mem, true);
            return nullptr;
        }

        float s_false = NAN;
        float s_true = NAN;
        for (const auto & wg : got) {
            const float * lg = llama_get_logits_ith(session->ctx, wg.second);
            if (!lg) continue;
            const float diff = lg[session->tok_yes] - lg[session->tok_no];
            if (wg.first == 0) s_false = diff;
            if (wg.first == 1) s_true = diff;
        }
        llama_memory_seq_rm(mem, 1, -1, -1);

        if (std::isfinite(s_false) && std::isfinite(s_true)) {
            const double delta = (static_cast<double>(s_true) - static_cast<double>(s_false)) * inv_temp;
            probs[i] = static_cast<float>(1.0 / (1.0 + std::exp(-delta)));
            LOGI("Q[%d]: s_false=%.3f s_true=%.3f p_true=%.3f", static_cast<int>(i), s_false, s_true, probs[i]);
        } else {
            LOGW("Q[%d]: non-finite scores", static_cast<int>(i));
            probs[i] = 0.0f;
        }
    }

    llama_memory_clear(mem, true);

    jfloatArray out = env->NewFloatArray(count);
    if (out) {
        env->SetFloatArrayRegion(out, 0, count, probs.data());
    }
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_smartdialer_engine_summary_JevNative_nativeClose(
    JNIEnv * /* env */,
    jobject /* thiz */,
    jlong handle
) {
    auto * session = reinterpret_cast<JevSession *>(handle);
    if (!session) return;
    if (session->ctx) llama_free(session->ctx);
    if (session->model) llama_model_free(session->model);
    delete session;
}
