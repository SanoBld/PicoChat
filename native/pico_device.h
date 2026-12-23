// What this device can do for the engine: compute libraries, processor cores, memory and graphics chip.
#ifndef PICO_DEVICE_H
#define PICO_DEVICE_H

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

#if defined(PICO_LLAMA_FRAMEWORK)
#include <llama/ggml-backend.h>
#include <llama/ggml-cpu.h>
#include <llama/ggml.h>
#include <llama/llama.h>
#else
#include "ggml-backend.h"
#include "ggml-cpu.h"
#include "ggml.h"
#include "llama.h"
#endif

namespace pico {

// Loads the compute libraries that sit next to this one (builds with several of them) and starts llama.cpp. Once.
void init_backends();

struct Threads {
    int answer;  // writing: limited by the memory speed, more threads than fast cores slow it down
    int prompt;  // reading: uses every fast core
};
// Fast cores only: the slow ones of a phone or of a recent PC make the others wait.
Threads pick_threads();

uint64_t total_memory();
// Memory that can be used without pushing other apps out. 0 = unknown.
uint64_t available_memory();

// Size of a model file, with its other parts when it is split ("...-00001-of-00003.gguf").
uint64_t model_file_size(const std::string &path);

// How a model is laid out, read from the header of its file only.
struct ModelLayout {
    bool ok = false;
    std::vector<uint64_t> layers;   // weights of each layer
    std::vector<uint64_t> experts;  // part of the above that belongs to mixture-of-experts tensors
    uint64_t output = 0;            // weights after the last layer
    uint64_t kv_per_token = 0;      // conversation memory of one layer for one token, in f16
    uint64_t total() const;
};
ModelLayout read_layout(const std::string &path);

// Graphics chips worth using. Integrated ones share the memory of the processor and are often slower than it: only when asked.
std::vector<ggml_backend_dev_t> graphics_devices(bool with_integrated);

struct GpuPlan {
    int layers = 0;          // for llama_model_params.n_gpu_layers
    int experts_on_cpu = 0;  // the experts of this many first layers stay in the main memory
};
// Memory of [devices] that a model can take.
uint64_t gpu_room(const std::vector<ggml_backend_dev_t> &devices);
// What fits in [room]. [kv_scale]: size of the conversation memory compared with f16.
GpuPlan plan_gpu(const ModelLayout &layout, uint64_t room, uint64_t context, double kv_scale);

// The threads stay alive between two tokens instead of being created again for each one.
class ThreadPool {
public:
    ThreadPool() = default;
    ~ThreadPool();
    ThreadPool(const ThreadPool &) = delete;
    ThreadPool &operator=(const ThreadPool &) = delete;
    void attach(llama_context *ctx, int threads);
    void sleep();  // no processor use between two answers

private:
    ggml_threadpool_t pool = nullptr;
};

}  // namespace pico

#endif
