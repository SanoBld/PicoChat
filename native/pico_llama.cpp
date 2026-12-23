// See pico_llama.h. The llama.cpp version is pinned in native/llama-version.txt.
#include "pico_llama.h"

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#if defined(__APPLE__)
#include <TargetConditionals.h>
#endif

// The Apple xcframework ships every header in one framework.
#if defined(PICO_LLAMA_FRAMEWORK)
#include <llama/llama.h>
#include <llama/mtmd.h>
#include <llama/mtmd-helper.h>
#else
#include "llama.h"
#include "mtmd.h"
#include "mtmd-helper.h"
#endif

struct pico_llama {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    mtmd_context *vision = nullptr;
    int n_ctx = 0;
    std::atomic<bool> stop{false};
};

namespace {

constexpr int kBatch = 512;

std::once_flag g_backend_once;

void set_error(char *error, int size, const std::string &message) {
    if (error && size > 0) std::snprintf(error, static_cast<size_t>(size), "%s", message.c_str());
}

// Length of the longest prefix of s that does not end in the middle of a UTF-8 character.
size_t valid_utf8_prefix(const std::string &s) {
    size_t n = s.size();
    size_t i = n;
    int back = 0;
    while (i > 0 && back < 4) {
        unsigned char c = static_cast<unsigned char>(s[i - 1]);
        if ((c & 0xC0) == 0x80) {
            i--;
            back++;
            continue;
        }
        size_t need = (c >= 0xF0) ? 4 : (c >= 0xE0) ? 3 : (c >= 0xC0) ? 2 : 1;
        return n - (i - 1) >= need ? n : i - 1;
    }
    return n;
}

std::string trim(const std::string &s) {
    size_t a = s.find_first_not_of(" \t\r\n");
    if (a == std::string::npos) return "";
    return s.substr(a, s.find_last_not_of(" \t\r\n") - a + 1);
}

// Gemma 4 is not in llama.cpp's list of built-in formats (its template needs Jinja).
std::string gemma4_prompt(const std::vector<llama_chat_message> &msgs) {
    std::string out;
    for (const auto &m : msgs) {
        std::string role = m.role;
        if (role == "assistant") role = "model";
        out += "<|turn>" + role + "\n" + trim(m.content) + "<turn|>\n";
    }
    return out + "<|turn>model\n<|channel>thought\n<channel|>";
}

// Prompt written with the model's own chat format. Empty = format not supported.
std::string build_prompt(const llama_model *model, const std::vector<llama_chat_message> &msgs) {
    const char *raw = llama_model_chat_template(model, nullptr);
    const std::string tmpl = raw ? raw : "chatml";
    if (tmpl.find("<|turn>") != std::string::npos) return gemma4_prompt(msgs);

    std::vector<char> buf(16384);
    int len = llama_chat_apply_template(tmpl.c_str(), msgs.data(), msgs.size(), true, buf.data(), static_cast<int32_t>(buf.size()));
    if (len > static_cast<int>(buf.size())) {
        buf.resize(static_cast<size_t>(len));
        len = llama_chat_apply_template(tmpl.c_str(), msgs.data(), msgs.size(), true, buf.data(), static_cast<int32_t>(buf.size()));
    }
    if (len < 0) return "";
    std::string prompt(buf.data(), static_cast<size_t>(len));
    // "Thinking" models: an empty reasoning block makes them answer directly.
    if (tmpl.find("<|start|>assistant<|channel|>") != std::string::npos) {
        prompt += "<|channel|>final<|message|>";  // gpt-oss: straight to the channel of the answer
    } else if (tmpl.find("'<think>' + reasoning + '</think>'") != std::string::npos) {
        prompt += "<think></think>";  // Qwen 4 writes it without line breaks
    } else if (tmpl.find("enable_thinking") != std::string::npos && tmpl.find("<think>") != std::string::npos) {
        prompt += "<think>\n\n</think>\n\n";
    }
    return prompt;
}

struct SamplerDeleter {
    void operator()(llama_sampler *s) const { llama_sampler_free(s); }
};

std::unique_ptr<llama_sampler, SamplerDeleter> make_sampler(const llama_model *model, const pico_sampling &s) {
    std::unique_ptr<llama_sampler, SamplerDeleter> chain(llama_sampler_chain_init(llama_sampler_chain_default_params()));
    const auto add = [&chain](llama_sampler *step) { llama_sampler_chain_add(chain.get(), step); };
    if (s.repeat_penalty > 1.0f) {
        add(llama_sampler_init_penalties(llama_vocab_n_tokens(llama_model_get_vocab(model)), 128, s.repeat_penalty, 0.0f, 0.0f));
    }
    if (s.temperature <= 0.01f) {
        add(llama_sampler_init_greedy());
        return chain;
    }
    if (s.top_k > 0) add(llama_sampler_init_top_k(s.top_k));
    if (s.top_p < 1.0f) add(llama_sampler_init_top_p(s.top_p, 1));
    if (s.min_p > 0.0f) add(llama_sampler_init_min_p(s.min_p, 1));
    add(llama_sampler_init_temp(s.temperature));
    add(llama_sampler_init_dist(s.seed < 0 ? LLAMA_DEFAULT_SEED : static_cast<uint32_t>(s.seed)));
    return chain;
}

struct ChunksDeleter {
    void operator()(mtmd_input_chunks *c) const { mtmd_input_chunks_free(c); }
};
struct BitmapDeleter {
    void operator()(mtmd_bitmap *b) const { mtmd_bitmap_free(b); }
};

const char *kTooLong = "The conversation is too long for the context size";

// Both readers put the prompt in the context and return the next position, or -1 with an error.
int read_text(pico_llama *h, const std::string &prompt, std::string &error) {
    const llama_vocab *vocab = llama_model_get_vocab(h->model);
    const int size = static_cast<int>(prompt.size());
    int n = -llama_tokenize(vocab, prompt.c_str(), size, nullptr, 0, true, true);
    if (n <= 0) return error = "Tokenization failed", -1;
    if (n >= h->n_ctx - 8) return error = kTooLong, -1;
    std::vector<llama_token> tokens(static_cast<size_t>(n));
    if (llama_tokenize(vocab, prompt.c_str(), size, tokens.data(), n, true, true) < 0) return error = "Tokenization failed", -1;
    for (int i = 0; i < n && !h->stop; i += kBatch) {
        if (llama_decode(h->ctx, llama_batch_get_one(tokens.data() + i, std::min(kBatch, n - i))) != 0) {
            return error = "Decoding failed while reading the prompt", -1;
        }
    }
    return n;
}

int read_with_images(pico_llama *h, const std::string &prompt, const char *const *images, int count, std::string &error) {
    std::vector<std::unique_ptr<mtmd_bitmap, BitmapDeleter>> owned;
    std::vector<const mtmd_bitmap *> bitmaps;
    for (int i = 0; i < count; i++) {
        mtmd_helper_bitmap_wrapper w = mtmd_helper_bitmap_init_from_file(h->vision, images[i], false, mtmd_helper_init_opt_default());
        if (w.video_ctx) mtmd_helper_video_free(w.video_ctx);
        if (!w.bitmap) return error = "The image could not be read", -1;
        owned.emplace_back(w.bitmap);
        bitmaps.push_back(w.bitmap);
    }
    std::unique_ptr<mtmd_input_chunks, ChunksDeleter> chunks(mtmd_input_chunks_init());
    mtmd_input_text text{prompt.c_str(), prompt.size(), true, true};
    if (mtmd_tokenize(h->vision, chunks.get(), &text, bitmaps.data(), bitmaps.size()) != 0) return error = "The image could not be prepared", -1;
    if (static_cast<int>(mtmd_helper_get_n_tokens(chunks.get())) >= h->n_ctx - 8) return error = kTooLong, -1;
    llama_pos next = 0;
    if (mtmd_helper_eval_chunks(h->vision, h->ctx, chunks.get(), 0, 0, kBatch, true, &next) != 0) {
        return error = "Decoding failed while reading the image", -1;
    }
    return static_cast<int>(next);
}

}  // namespace

const char *pico_llama_system_info(void) { return llama_print_system_info(); }

pico_llama *pico_llama_load(const char *path, const char *mmproj, int context_size, int threads, char *error, int error_size) {
    std::call_once(g_backend_once, [] { llama_backend_init(); });
    auto h = std::make_unique<pico_llama>();

    llama_model_params mp = llama_model_default_params();
#if defined(TARGET_OS_SIMULATOR) && TARGET_OS_SIMULATOR
    mp.n_gpu_layers = 0;  // Metal in the simulator does not run llama.cpp's kernels
#endif
    h->model = llama_model_load_from_file(path, mp);
    if (!h->model) return set_error(error, error_size, "Could not load the model file"), nullptr;

    const int t = threads > 0 ? threads : std::max(2, static_cast<int>(std::thread::hardware_concurrency()) / 2);
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = static_cast<uint32_t>(context_size);
    cp.n_batch = kBatch;
    cp.n_threads = t;
    cp.n_threads_batch = t;
    h->ctx = llama_init_from_model(h->model, cp);
    if (!h->ctx) {
        pico_llama_free(h.release());
        return set_error(error, error_size, "Not enough memory for this context size"), nullptr;
    }
    h->n_ctx = static_cast<int>(llama_n_ctx(h->ctx));

    if (mmproj && *mmproj) {
        mtmd_context_params vp = mtmd_context_params_default();
        vp.n_threads = t;
        vp.print_timings = false;
        vp.warmup = false;
        h->vision = mtmd_init_from_file(mmproj, h->model, vp);
        if (h->vision && !mtmd_support_vision(h->vision)) {
            mtmd_free(h->vision);
            h->vision = nullptr;
        }
    }
    return h.release();
}

bool pico_llama_has_vision(const pico_llama *h) { return h && h->vision; }

void pico_llama_stop(pico_llama *h) {
    if (h) h->stop = true;
}

void pico_llama_free(pico_llama *h) {
    if (!h) return;
    if (h->vision) mtmd_free(h->vision);
    if (h->ctx) llama_free(h->ctx);
    if (h->model) llama_model_free(h->model);
    delete h;
}

bool pico_llama_generate(pico_llama *h, const char *const *roles, const char *const *contents, int message_count,
                         const char *const *images, int image_count, const pico_sampling *sampling, int max_tokens,
                         pico_token_callback callback, void *user, char *error, int error_size) {
    if (!h) return set_error(error, error_size, "No model loaded"), false;
    h->stop = false;
    if (!h->vision) image_count = 0;

    // ---- prompt
    std::vector<std::string> texts(contents, contents + message_count);
    if (image_count > 0) {
        for (int i = message_count - 1; i >= 0; i--) {
            if (std::string(roles[i]) != "user") continue;
            std::string marks;
            for (int k = 0; k < image_count; k++) marks += std::string(mtmd_get_marker(h->vision)) + "\n";
            texts[static_cast<size_t>(i)].insert(0, marks);
            break;
        }
    }
    std::vector<llama_chat_message> msgs;
    for (int i = 0; i < message_count; i++) msgs.push_back({roles[i], texts[static_cast<size_t>(i)].c_str()});
    const std::string prompt = build_prompt(h->model, msgs);
    if (prompt.empty()) return set_error(error, error_size, "Chat template not supported by this model"), false;

    // ---- the whole history is sent again every turn
    llama_memory_clear(llama_get_memory(h->ctx), true);
    std::string problem;
    int n_past = image_count > 0 ? read_with_images(h, prompt, images, image_count, problem) : read_text(h, prompt, problem);
    if (n_past < 0) return set_error(error, error_size, problem), false;

    // ---- sampler
    auto sampler = make_sampler(h->model, *sampling);

    // ---- answer
    const llama_vocab *vocab = llama_model_get_vocab(h->model);
    std::string pending;
    for (int produced = 0; !h->stop && produced < max_tokens && n_past < h->n_ctx - 1; produced++, n_past++) {
        llama_token token = llama_sampler_sample(sampler.get(), h->ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) break;

        char piece[256];
        int n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (n > 0) pending.append(piece, static_cast<size_t>(n));
        size_t ready = valid_utf8_prefix(pending);
        if (ready > 0) {
            if (!callback(pending.data(), static_cast<int>(ready), user)) break;
            pending.erase(0, ready);
        }
        if (llama_decode(h->ctx, llama_batch_get_one(&token, 1)) != 0) return set_error(error, error_size, "Decoding failed"), false;
    }
    return true;
}
