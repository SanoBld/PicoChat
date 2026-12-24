// See pico_llama.h. The llama.cpp version is pinned in native/llama-version.txt.
#include "pico_llama.h"

#include "pico_device.h"

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <memory>
#include <string>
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

namespace {

// The conversation keeps its place in the memory of the context, side questions use another one and leave nothing.
constexpr llama_seq_id kChat = 0;
constexpr llama_seq_id kSide = 1;
constexpr int kBatch = 512;

// Copy of the part of the memory that cannot go back in time (some models only keep a summary of the past, or its end).
struct Checkpoint {
    size_t tokens;
    std::vector<uint8_t> data;
};

}  // namespace

struct pico_llama {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    mtmd_context *vision = nullptr;
    pico::ThreadPool pool;
    pico::Threads threads{};
    int n_ctx = 0;
    int n_swa = 0;               // tokens a sliding window model looks back at, 0 = all
    bool one_way = false;        // the memory cannot simply drop its last tokens
    std::vector<llama_token> chat;  // what the memory holds for kChat
    std::vector<Checkpoint> checkpoints;
    std::string summary;
    std::atomic<bool> stop{false};
};

namespace {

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
// The small ones (E2B, E4B) start to think aloud when they are given an empty reasoning block: only the models whose own
// template writes that block get it.
std::string gemma4_prompt(const std::vector<llama_chat_message> &msgs, bool empty_thought) {
    std::string out;
    for (const auto &m : msgs) {
        std::string role = m.role;
        if (role == "assistant") role = "model";
        out += "<|turn>" + role + "\n" + trim(m.content) + "<turn|>\n";
    }
    return out + (empty_thought ? "<|turn>model\n<|channel>thought\n<channel|>" : "<|turn>model\n");
}

// Prompt written with the model's own chat format. Empty = format not supported.
std::string build_prompt(const llama_model *model, const std::vector<llama_chat_message> &msgs) {
    const char *raw = llama_model_chat_template(model, nullptr);
    const std::string tmpl = raw ? raw : "chatml";
    if (tmpl.find("<|turn>") != std::string::npos) {
        return gemma4_prompt(msgs, tmpl.find("<|channel>thought\\n<channel|>") != std::string::npos);
    }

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

std::vector<llama_token> tokenize(const llama_vocab *vocab, const std::string &text) {
    const int size = static_cast<int>(text.size());
    std::vector<llama_token> tokens(static_cast<size_t>(std::max(0, -llama_tokenize(vocab, text.c_str(), size, nullptr, 0, true, true))));
    if (!tokens.empty() && llama_tokenize(vocab, text.c_str(), size, tokens.data(), static_cast<int>(tokens.size()), true, true) < 0) tokens.clear();
    return tokens;
}

size_t common_prefix(const std::vector<llama_token> &a, const std::vector<llama_token> &b) {
    return static_cast<size_t>(std::mismatch(a.begin(), a.begin() + static_cast<ptrdiff_t>(std::min(a.size(), b.size())), b.begin()).first - a.begin());
}

void forget_chat(pico_llama *h) {
    llama_memory_seq_rm(llama_get_memory(h->ctx), kChat, -1, -1);
    h->chat.clear();
    h->checkpoints.clear();
}

// Goes back to the first [keep] tokens of the conversation, or to an earlier point the memory can return to.
size_t rewind(pico_llama *h, size_t keep) {
    llama_memory_t memory = llama_get_memory(h->ctx);
    while (!h->checkpoints.empty() && h->checkpoints.back().tokens > keep) h->checkpoints.pop_back();
    if (keep == h->chat.size()) return keep;
    // A sliding window must still hold everything the next token looks at.
    const auto window_start = static_cast<llama_pos>(keep) - h->n_swa;
    const bool window_ok = h->n_swa == 0 || llama_memory_seq_pos_min(memory, kChat) <= std::max(0, window_start);
    if (keep > 0 && window_ok && llama_memory_seq_rm(memory, kChat, static_cast<llama_pos>(keep), -1)) {
        h->chat.resize(keep);
        return keep;
    }
    if (keep > 0 && !h->checkpoints.empty()) {
        const Checkpoint &c = h->checkpoints.back();
        if (llama_state_seq_set_data_ext(h->ctx, c.data.data(), c.data.size(), kChat, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY) == c.data.size() &&
            llama_memory_seq_rm(memory, kChat, static_cast<llama_pos>(c.tokens), -1)) {
            h->chat.resize(c.tokens);
            return c.tokens;
        }
    }
    forget_chat(h);
    return 0;
}

void save_checkpoint(pico_llama *h) {
    Checkpoint c{h->chat.size(), {}};
    if (c.tokens == 0 || (!h->checkpoints.empty() && h->checkpoints.back().tokens == c.tokens)) return;
    c.data.resize(llama_state_seq_get_size_ext(h->ctx, kChat, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY));
    if (c.data.empty() || llama_state_seq_get_data_ext(h->ctx, c.data.data(), c.data.size(), kChat, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY) != c.data.size()) return;
    if (h->checkpoints.size() >= 2) h->checkpoints.erase(h->checkpoints.begin());
    h->checkpoints.push_back(std::move(c));
}

// After a computation that was cut: what is in the memory past [tokens] is unknown.
void undo(pico_llama *h, llama_seq_id seq, size_t tokens) {
    if (seq != kChat) return;  // side questions are removed as a whole
    if (h->one_way || !llama_memory_seq_rm(llama_get_memory(h->ctx), kChat, static_cast<llama_pos>(tokens), -1)) forget_chat(h);
}

// Computes tokens[from, to) for [seq]. False after a stop or an error; the memory then ends where the last whole batch did.
bool decode(pico_llama *h, llama_seq_id seq, const std::vector<llama_token> &tokens, size_t from, size_t to) {
    llama_batch batch = llama_batch_init(kBatch, 0, 1);
    bool ok = true;
    for (size_t at = from; ok && at < to;) {
        const size_t n = std::min(to - at, static_cast<size_t>(kBatch));
        batch.n_tokens = static_cast<int32_t>(n);
        for (size_t i = 0; i < n; i++) {
            batch.token[i] = tokens[at + i];
            batch.pos[i] = static_cast<llama_pos>(at + i);
            batch.n_seq_id[i] = 1;
            batch.seq_id[i][0] = seq;
            batch.logits[i] = at + i + 1 == tokens.size();
        }
        ok = !h->stop && llama_decode(h->ctx, batch) == 0;
        if (ok) {
            if (seq == kChat) h->chat.insert(h->chat.end(), tokens.begin() + static_cast<ptrdiff_t>(at), tokens.begin() + static_cast<ptrdiff_t>(at + n));
            at += n;
        } else {
            undo(h, seq, at);
        }
    }
    llama_batch_free(batch);
    return ok;
}

// Both readers put the prompt in the context and return the next position, or -1 with an error (empty after a stop).
// [tail]: where the last message starts in the prompt. The next prompt is often the same until there.
int read_text(pico_llama *h, const std::string &prompt, size_t tail, llama_seq_id seq, std::string &error) {
    const std::vector<llama_token> tokens = tokenize(llama_model_get_vocab(h->model), prompt);
    const size_t n = tokens.size();
    if (n == 0) return error = "Tokenization failed", -1;
    if (static_cast<int>(n) >= h->n_ctx - 8) return error = kTooLong, -1;

    size_t done = 0;
    bool ok = true;
    if (seq == kChat) {
        // Only what changed since the last prompt is computed. The last token always is: the answer starts from its result.
        done = rewind(h, std::min(common_prefix(h->chat, tokens), n - 1));
        if (h->one_way) {
            const size_t stable = common_prefix(tokenize(llama_model_get_vocab(h->model), prompt.substr(0, tail)), tokens);
            for (size_t point : {stable, n - std::min<size_t>(n, 8)}) {
                if (!ok || point <= done) continue;
                ok = decode(h, seq, tokens, done, point);
                done = point;
                if (ok) save_checkpoint(h);
            }
        }
    }
    if (ok) ok = decode(h, seq, tokens, done, n);
    if (!ok) {
        if (!h->stop) error = "Decoding failed while reading the prompt";
        return -1;
    }
    return static_cast<int>(n);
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

// q8_0 halves the conversation memory for a loss that cannot be noticed.
constexpr double kCompressed = 34.0 / 32.0 / 2.0;

// Loads the weights and creates the context. Leaves h->ctx empty when one of them fails.
void open_model(pico_llama *h, const char *path, const pico_load_options &options, const pico::Threads &threads,
                const std::vector<ggml_backend_dev_t> &devices, const pico::ModelLayout &layout, uint64_t file_size, bool compress) {
    if (h->ctx) llama_free(h->ctx);
    if (h->model) llama_model_free(h->model);
    h->ctx = nullptr;

    llama_model_params mp = llama_model_default_params();
    // An empty list, not a null one: null means every graphics chip.
    std::vector<ggml_backend_dev_t> chosen = devices;
    chosen.push_back(nullptr);
    mp.devices = chosen.data();
    const pico::GpuPlan plan = devices.empty() ? pico::GpuPlan{} : pico::plan_gpu(layout, pico::gpu_room(devices), static_cast<uint64_t>(options.context_size), compress ? kCompressed : 1.0);
    mp.n_gpu_layers = plan.layers;
    if (plan.layers == 0) chosen[0] = nullptr;
    std::vector<std::string> patterns;
    std::vector<llama_model_tensor_buft_override> overrides;
    for (int i = 0; i < plan.experts_on_cpu; i++) patterns.push_back("blk\\." + std::to_string(i) + "\\.ffn_.*_exps");
    for (const auto &p : patterns) overrides.push_back({p.c_str(), ggml_backend_dev_buffer_type(ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU))});
    overrides.push_back({nullptr, nullptr});
    if (!patterns.empty()) mp.tensor_buft_overrides = overrides.data();
    // The processor computes faster on a rearranged copy of the weights. That copy cannot be given back like the pages of the
    // file can: a model that takes a large part of the memory goes without it, or the system would close the app.
    mp.use_extra_bufts = file_size * 5 < pico::total_memory() * 2;

    h->model = llama_model_load_from_file(path, mp);
    if (!h->model) return;

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = static_cast<uint32_t>(options.context_size);
    cp.n_batch = kBatch;
    cp.n_ubatch = kBatch;
    cp.n_seq_max = 2;
    cp.kv_unified = true;  // the two sequences share the whole context
    // A sliding window model only keeps its window when that saves much: going back then needs checkpoints.
    h->n_swa = llama_model_n_swa(h->model);
    cp.swa_full = options.context_size < 3 * (2 * h->n_swa + kBatch);
    h->one_way = (h->n_swa > 0 && !cp.swa_full) || llama_model_is_recurrent(h->model) || llama_model_is_hybrid(h->model);
    cp.n_outputs_max = cp.n_seq_max;  // only the last token of a prompt is followed by an answer
    cp.n_threads = threads.answer;
    cp.n_threads_batch = threads.prompt;
    if (compress) cp.type_k = cp.type_v = GGML_TYPE_Q8_0;
    // Stops at once, also in the middle of a long prompt.
    cp.abort_callback = [](void *data) { return static_cast<pico_llama *>(data)->stop.load(); };
    cp.abort_callback_data = h;
    h->ctx = llama_init_from_model(h->model, cp);
    h->summary = std::string("gpu layers ") + std::to_string(plan.layers) + ", experts on cpu " + std::to_string(plan.experts_on_cpu) +
                 ", kv " + (compress ? "q8_0" : "f16") + ", threads " + std::to_string(threads.answer) + "/" + std::to_string(threads.prompt) +
                 (devices.empty() || plan.layers == 0 ? "" : std::string(", ") + ggml_backend_dev_description(devices[0]));
}

}  // namespace

const char *pico_llama_system_info(void) {
    pico::init_backends();
    return llama_print_system_info();
}

const char *pico_llama_summary(const pico_llama *h) { return h ? h->summary.c_str() : ""; }

pico_llama *pico_llama_load(const char *path, const char *mmproj, const pico_load_options *options, char *error, int error_size) {
    pico::init_backends();
    auto h = std::make_unique<pico_llama>();

    pico::Threads threads = pico::pick_threads();
    if (options->threads > 0) threads = {options->threads, options->threads};

    std::vector<ggml_backend_dev_t> devices;
#if !(defined(TARGET_OS_SIMULATOR) && TARGET_OS_SIMULATOR)  // Metal in the simulator does not run llama.cpp's kernels
    if (options->gpu != PICO_OFF) devices = pico::graphics_devices(options->gpu == PICO_ON);
#endif
    const pico::ModelLayout layout = pico::read_layout(path);
    const uint64_t file_size = pico::model_file_size(path);
    const uint64_t kv_size = layout.kv_per_token * layout.layers.size() * static_cast<uint64_t>(options->context_size);
    // On the processor the compression costs no measurable time: used as soon as it saves something. A graphics card is slower
    // with it: used for a long conversation, or a model that already fills much of the memory.
    const uint64_t memory = pico::total_memory();
    const bool useful = devices.empty() ? kv_size > (128u << 20) : kv_size * 8 > memory || (file_size + kv_size) * 2 > memory;
    const bool compress = options->kv_compress == PICO_ON || (options->kv_compress != PICO_OFF && useful);

    open_model(h.get(), path, *options, threads, devices, layout, file_size, compress);
    if (h->model && !h->ctx && compress) open_model(h.get(), path, *options, threads, devices, layout, file_size, false);  // a few models refuse it
    // A graphics driver may refuse what it announced: the processor always works.
    if (!h->ctx && !devices.empty()) open_model(h.get(), path, *options, threads, {}, layout, file_size, compress);
    if (h->model && !h->ctx && !compress && options->kv_compress != PICO_OFF) open_model(h.get(), path, *options, threads, {}, layout, file_size, true);
    if (!h->ctx) {
        const char *problem = h->model ? "Not enough memory for this context size" : "Could not load the model file";
        pico_llama_free(h.release());
        return set_error(error, error_size, problem), nullptr;
    }
    h->threads = threads;
    h->pool.attach(h->ctx, std::max(threads.answer, threads.prompt));
    h->n_ctx = static_cast<int>(llama_n_ctx(h->ctx));

    if (mmproj && *mmproj) {
        mtmd_context_params vp = mtmd_context_params_default();
        vp.n_threads = threads.prompt;
        vp.use_gpu = h->summary.rfind("gpu layers 0,", 0) != 0;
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
                         const char *const *images, int image_count, const pico_sampling *sampling, int max_tokens, bool side, bool eco,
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

    // ---- reading it. The whole history is sent every turn: what the memory already holds is kept.
    struct Cleanup {
        pico_llama *h;
        bool pictures;
        llama_seq_id seq = kChat;
        ~Cleanup() {
            if (seq == kSide) llama_memory_seq_rm(llama_get_memory(h->ctx), kSide, -1, -1);
            if (pictures) forget_chat(h);  // they are not tokens: the next prompt cannot be compared with them
            h->pool.sleep();
        }
    } cleanup{h, image_count > 0};
    const auto workers = [eco](int n) { return eco ? std::max(1, (n + 1) / 2) : n; };
    llama_set_n_threads(h->ctx, workers(h->threads.answer), workers(h->threads.prompt));
    std::string problem;
    int n_past;
    if (image_count > 0) {
        forget_chat(h);
        n_past = read_with_images(h, prompt, images, image_count, problem);
    } else {
        // About three characters per token, or less in some languages.
        const int side_need = static_cast<int>(prompt.size()) / 2 + max_tokens;
        if (side) {
            if (static_cast<int>(h->chat.size()) + side_need > h->n_ctx) forget_chat(h);
            cleanup.seq = kSide;
        }
        const std::string &last = texts.back();
        const size_t tail = prompt.rfind(trim(last));
        n_past = read_text(h, prompt, tail == std::string::npos ? 0 : tail, cleanup.seq, problem);
    }
    if (n_past < 0) return h->stop || (set_error(error, error_size, problem), false);

    // ---- sampler
    auto sampler = make_sampler(h->model, *sampling);

    // ---- answer
    const llama_vocab *vocab = llama_model_get_vocab(h->model);
    std::string pending;
    std::unique_ptr<llama_batch, void (*)(llama_batch *)> one(new llama_batch(llama_batch_init(1, 0, 1)), [](llama_batch *b) {
        llama_batch_free(*b);
        delete b;
    });
    llama_batch &batch = *one;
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
        batch.n_tokens = 1;
        batch.token[0] = token;
        batch.pos[0] = n_past;
        batch.n_seq_id[0] = 1;
        batch.seq_id[0][0] = cleanup.seq;
        batch.logits[0] = true;
        if (llama_decode(h->ctx, batch) != 0) {
            undo(h, cleanup.seq, static_cast<size_t>(n_past));
            if (h->stop) break;
            return set_error(error, error_size, "Decoding failed"), false;
        }
        if (cleanup.seq == kChat) h->chat.push_back(token);
    }
    return true;
}
