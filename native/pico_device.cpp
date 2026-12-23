// See pico_device.h.
#include "pico_device.h"

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <map>
#include <mutex>
#include <set>
#include <thread>
#include <utility>

#if defined(PICO_LLAMA_FRAMEWORK)
#include <llama/gguf.h>
#else
#include "gguf.h"
#endif

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#elif defined(__APPLE__)
#include <sys/sysctl.h>
#include <sys/types.h>
#else
#include <dlfcn.h>
#include <unistd.h>
#endif

namespace pico {

namespace {

constexpr uint64_t kMB = 1024ull * 1024;

#if defined(PICO_BACKEND_DL)
// Folder of this library, in UTF-8.
std::string own_folder() {
#if defined(_WIN32)
    HMODULE self = nullptr;
    GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                       reinterpret_cast<LPCWSTR>(&init_backends), &self);
    std::wstring path(32768, L'\0');
    path.resize(GetModuleFileNameW(self, &path[0], static_cast<DWORD>(path.size())));
    path.resize(path.find_last_of(L"\\/") + 1);
    std::string out(static_cast<size_t>(WideCharToMultiByte(CP_UTF8, 0, path.c_str(), -1, nullptr, 0, nullptr, nullptr)), '\0');
    WideCharToMultiByte(CP_UTF8, 0, path.c_str(), -1, &out[0], static_cast<int>(out.size()), nullptr, nullptr);
    out.resize(out.size() - 1);
    return out;
#else
    Dl_info info{};
    if (!dladdr(reinterpret_cast<void *>(&init_backends), &info) || !info.dli_fname) return "./";
    const std::string path = info.dli_fname;
    return path.substr(0, path.find_last_of('/') + 1);
#endif
}
#endif

#if !defined(_WIN32) && !defined(__APPLE__)
long read_number(const std::string &file) {
    std::ifstream in(file);
    long n = -1;
    return in >> n ? n : -1;
}

// Real cores that are at least half as strong as the strongest one.
int fast_cores() {
    const int count = static_cast<int>(sysconf(_SC_NPROCESSORS_CONF));
    std::vector<long> strength;
    std::set<std::pair<long, long>> seen;
    long best = 0;
    for (int i = 0; i < count; i++) {
        const std::string cpu = "/sys/devices/system/cpu/cpu" + std::to_string(i);
        if (i > 0 && read_number(cpu + "/online") == 0) continue;
        const long package = read_number(cpu + "/topology/physical_package_id"), core = read_number(cpu + "/topology/core_id");
#if !defined(__ANDROID__)
        // Two threads of the same core. Phones have one per core, and some number their cores badly.
        if (core >= 0 && !seen.insert({package, core}).second) continue;
#else
        (void)package;
        (void)core;
#endif
        long s = read_number(cpu + "/cpu_capacity");
        if (s <= 0) s = read_number(cpu + "/cpufreq/cpuinfo_max_freq");
        strength.push_back(s);
        best = std::max(best, s);
    }
    if (best <= 0) return static_cast<int>(strength.size());
    return static_cast<int>(std::count_if(strength.begin(), strength.end(), [best](long s) { return s * 2 >= best; }));
}
#elif defined(__APPLE__)
int fast_cores() {
    int n = 0;
    size_t size = sizeof(n);
    if (sysctlbyname("hw.perflevel0.physicalcpu", &n, &size, nullptr, 0) == 0 && n > 0) return n;
    size = sizeof(n);
    return sysctlbyname("hw.physicalcpu", &n, &size, nullptr, 0) == 0 ? n : 0;
}
#else
int fast_cores() {
    DWORD size = 0;
    GetLogicalProcessorInformationEx(RelationProcessorCore, nullptr, &size);
    std::vector<char> data(size);
    if (!size || !GetLogicalProcessorInformationEx(RelationProcessorCore, reinterpret_cast<PSYSTEM_LOGICAL_PROCESSOR_INFORMATION_EX>(data.data()), &size)) return 0;
    std::map<int, int> per_class;  // the highest class holds the fast cores
    for (DWORD at = 0; at < size;) {
        const auto *info = reinterpret_cast<PSYSTEM_LOGICAL_PROCESSOR_INFORMATION_EX>(data.data() + at);
        per_class[info->Processor.EfficiencyClass]++;
        at += info->Size;
    }
    return per_class.empty() ? 0 : per_class.rbegin()->second;
}
#endif

int64_t block_index(const std::string &tensor) {
    return tensor.compare(0, 4, "blk.") == 0 ? std::strtoll(tensor.c_str() + 4, nullptr, 10) : -1;
}

// Other files of a split model, this one included.
std::vector<std::string> model_parts(const std::string &path) {
    int part = 0, count = 0;
    char prefix[4096];
    const size_t end = path.size() > 20 ? path.size() - 20 : 0;  // "-00001-of-00003.gguf"
    if (end > 0 && std::sscanf(path.c_str() + end, "-%5d-of-%5d.gguf", &part, &count) == 2 && count > 1 && count < 1000 &&
        llama_split_prefix(prefix, sizeof(prefix), path.c_str(), part - 1, count) > 0) {
        std::vector<std::string> out;
        for (int i = 0; i < count; i++) {
            char file[4352];
            llama_split_path(file, sizeof(file), prefix, i, count);
            out.emplace_back(file);
        }
        return out;
    }
    return {path};
}

// Highest value of a number, or of a list with one number per layer. 0 = absent.
uint64_t meta_number(const gguf_context *g, const std::string &key) {
    const int64_t id = gguf_find_key(g, key.c_str());
    if (id < 0) return 0;
    const auto type = gguf_get_kv_type(g, id);
    if (type == GGUF_TYPE_UINT32) return gguf_get_val_u32(g, id);
    if (type == GGUF_TYPE_INT32) return static_cast<uint64_t>(std::max(0, gguf_get_val_i32(g, id)));
    if (type == GGUF_TYPE_UINT64) return gguf_get_val_u64(g, id);
    if (type != GGUF_TYPE_ARRAY) return 0;
    const auto item = gguf_get_arr_type(g, id);
    if (item != GGUF_TYPE_UINT32 && item != GGUF_TYPE_INT32) return 0;
    const auto *values = static_cast<const int32_t *>(gguf_get_arr_data(g, id));
    int32_t best = 0;
    for (size_t i = 0; i < gguf_get_arr_n(g, id); i++) best = std::max(best, values[i]);
    return static_cast<uint64_t>(best);
}

}  // namespace

void init_backends() {
    static std::once_flag once;
    std::call_once(once, [] {
#if defined(PICO_BACKEND_DL)
        // Takes the version made for this processor, and the graphics one when its driver is there.
        ggml_backend_load_all_from_path(own_folder().c_str());
#endif
        llama_backend_init();
    });
}

Threads pick_threads() {
    // hardware_concurrency also knows when the system gives the app fewer cores.
    const int allowed = std::max(1, static_cast<int>(std::thread::hardware_concurrency()));
    int fast = fast_cores();
    if (fast <= 0) fast = std::max(1, allowed / 2);
    fast = std::min(fast, allowed);
    // One or two fast cores among many: two threads at least.
    fast = std::max(fast, std::min(2, allowed));
    return {std::min(fast, 8), std::min(fast, 16)};
}

uint64_t total_memory() {
    ggml_backend_dev_t cpu = ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU);
    size_t available = 0, total = 0;
    if (cpu) ggml_backend_dev_memory(cpu, &available, &total);
    return total;
}

uint64_t available_memory() {
#if defined(_WIN32)
    MEMORYSTATUSEX status{};
    status.dwLength = sizeof(status);
    return GlobalMemoryStatusEx(&status) ? status.ullAvailPhys : 0;
#elif defined(__APPLE__)
    return 0;
#else
    std::ifstream in("/proc/meminfo");
    std::string key, unit;
    uint64_t kb = 0;
    while (in >> key >> kb) {
        if (key == "MemAvailable:") return kb * 1024;
        std::getline(in, unit);
    }
    return 0;
#endif
}

uint64_t model_file_size(const std::string &path) {
    uint64_t sum = 0;
    for (const auto &part : model_parts(path)) {
#if defined(_WIN32)
        const int n = MultiByteToWideChar(CP_UTF8, 0, part.c_str(), -1, nullptr, 0);
        std::wstring wide(static_cast<size_t>(std::max(1, n)), L'\0');
        MultiByteToWideChar(CP_UTF8, 0, part.c_str(), -1, &wide[0], n);
        WIN32_FILE_ATTRIBUTE_DATA info{};
        if (GetFileAttributesExW(wide.c_str(), GetFileExInfoStandard, &info)) {
            sum += (static_cast<uint64_t>(info.nFileSizeHigh) << 32) | info.nFileSizeLow;
        }
#else
        std::ifstream in(part, std::ios::binary | std::ios::ate);
        if (in) sum += static_cast<uint64_t>(in.tellg());
#endif
    }
    return sum;
}

uint64_t ModelLayout::total() const {
    uint64_t sum = output;
    for (uint64_t l : layers) sum += l;
    return sum;
}

ModelLayout read_layout(const std::string &path) {
    ModelLayout out;
    for (const auto &part : model_parts(path)) {
        gguf_init_params params{/*no_alloc=*/true, /*ctx=*/nullptr};
        gguf_context *g = gguf_init_from_file(part.c_str(), params);
        if (!g) return {};
        if (out.layers.empty()) {  // the first part holds the description
            const int64_t id = gguf_find_key(g, "general.architecture");
            const std::string arch = id >= 0 && gguf_get_kv_type(g, id) == GGUF_TYPE_STRING ? gguf_get_val_str(g, id) : "";
            const uint64_t layers = meta_number(g, arch + ".block_count"), heads = meta_number(g, arch + ".attention.head_count");
            if (layers == 0 || layers > 4096) {
                gguf_free(g);
                return {};
            }
            out.layers.resize(layers);
            out.experts.resize(layers);
            uint64_t kv_heads = meta_number(g, arch + ".attention.head_count_kv");
            if (kv_heads == 0) kv_heads = heads;
            uint64_t key = meta_number(g, arch + ".attention.key_length"), value = meta_number(g, arch + ".attention.value_length");
            const uint64_t usual = heads ? meta_number(g, arch + ".embedding_length") / heads : 0;
            if (key == 0) key = usual;
            if (value == 0) value = usual;
            out.kv_per_token = kv_heads * (key + value) * 2;
        }
        for (int64_t i = 0; i < gguf_get_n_tensors(g); i++) {
            const std::string name = gguf_get_tensor_name(g, i);
            const uint64_t size = gguf_get_tensor_size(g, i);
            const int64_t block = block_index(name);
            if (block >= 0 && block < static_cast<int64_t>(out.layers.size())) {
                out.layers[static_cast<size_t>(block)] += size;
                if (name.find("_exps") != std::string::npos) out.experts[static_cast<size_t>(block)] += size;
            } else {
                // The table of the words is read by the processor, but small models use it for the output too.
                out.output += size;
            }
        }
        gguf_free(g);
    }
    out.ok = true;
    return out;
}

std::vector<ggml_backend_dev_t> graphics_devices(bool with_integrated) {
    std::vector<ggml_backend_dev_t> real, integrated;
    for (size_t i = 0; i < ggml_backend_dev_count(); i++) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        if (ggml_backend_dev_type(dev) == GGML_BACKEND_DEVICE_TYPE_GPU) real.push_back(dev);
        if (ggml_backend_dev_type(dev) == GGML_BACKEND_DEVICE_TYPE_IGPU) integrated.push_back(dev);
    }
    return real.empty() && with_integrated ? integrated : real;
}

uint64_t gpu_room(const std::vector<ggml_backend_dev_t> &devices) {
    uint64_t room = 0;
    for (ggml_backend_dev_t dev : devices) {
        size_t available = 0, total = 0;
        ggml_backend_dev_memory(dev, &available, &total);
        // Working memory of the computation, and a margin for the screen and the other apps.
        const uint64_t reserve = 500 * kMB + total / 20;
        if (available > reserve) room += available - reserve;
    }
    return room;
}

GpuPlan plan_gpu(const ModelLayout &layout, uint64_t room, uint64_t context, double kv_scale) {
    const int count = static_cast<int>(layout.layers.size());
    const int all = count + 1;  // the output counts as a layer
    if (!layout.ok) return {999, 0};
    const auto kv = static_cast<uint64_t>(static_cast<double>(layout.kv_per_token * context) * kv_scale);
    uint64_t need = layout.total() + kv * static_cast<uint64_t>(count);
    if (need <= room) return {all, 0};

    // Mixture of experts: the experts are most of the file and only a few work at a time, the processor keeps some of them.
    uint64_t without = need;
    for (int i = 0; i < count; i++) {
        if (layout.experts[static_cast<size_t>(i)] == 0) continue;
        without -= layout.experts[static_cast<size_t>(i)];
        if (without <= room) return {all, i + 1};
    }

    // The last layers go to the graphics card first.
    uint64_t used = layout.output;
    int fit = 0;
    while (fit < count && (used += layout.layers[static_cast<size_t>(count - 1 - fit)] + kv) <= room) fit++;
    // A few layers only add transfers between the two memories.
    return fit * 5 >= count ? GpuPlan{fit + 1, 0} : GpuPlan{};
}

namespace {

// These functions live in the processor library, which may be loaded while the app runs.
template <typename F>
F cpu_function(const char *name) {
    ggml_backend_dev_t cpu = ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU);
    return cpu ? reinterpret_cast<F>(ggml_backend_reg_get_proc_address(ggml_backend_dev_backend_reg(cpu), name)) : nullptr;
}

}  // namespace

void ThreadPool::attach(llama_context *ctx, int threads) {
    auto create = cpu_function<decltype(&ggml_threadpool_new)>("ggml_threadpool_new");
    if (!create || threads < 2) return;
    ggml_threadpool_params params = ggml_threadpool_params_default(threads);
    params.paused = true;
    pool = create(&params);
    if (pool) llama_attach_threadpool(ctx, pool, pool);
}

void ThreadPool::sleep() {
    auto pause = cpu_function<decltype(&ggml_threadpool_pause)>("ggml_threadpool_pause");
    if (pool && pause) pause(pool);
}

ThreadPool::~ThreadPool() {
    auto destroy = cpu_function<decltype(&ggml_threadpool_free)>("ggml_threadpool_free");
    if (pool && destroy) destroy(pool);
}

}  // namespace pico
