// Small C API over llama.cpp and its image library (mtmd), shared by every platform:
//   Android and desktop call it through llama_jni.cpp, iOS through Kotlin/Native cinterop.
// Every string is UTF-8.
#ifndef PICO_LLAMA_H
#define PICO_LLAMA_H

#include <stdbool.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct pico_llama pico_llama;

// Receives a piece of the answer (always whole UTF-8 characters). Return false to stop.
typedef bool (*pico_token_callback)(const char *bytes, int length, void *user);

// How each word is picked.
typedef struct pico_sampling {
    float temperature;     // 0 = always the most likely word
    int top_k;             // 0 = all
    float top_p;           // 1 = all
    float min_p;           // 0 = off
    float repeat_penalty;  // 1 = off
    int seed;              // negative = random
} pico_sampling;

const char *pico_llama_system_info(void);

// mmproj: vision projector file, or NULL. A projector that does not load is ignored (text only).
// threads: 0 = automatic. Returns NULL and fills error when the model cannot be loaded.
pico_llama *pico_llama_load(const char *path, const char *mmproj, int context_size, int threads, char *error, int error_size);

bool pico_llama_has_vision(const pico_llama *h);

// The images belong to the last user message. Returns false and fills error on failure.
bool pico_llama_generate(pico_llama *h, const char *const *roles, const char *const *contents, int message_count,
                         const char *const *images, int image_count, const pico_sampling *sampling, int max_tokens,
                         pico_token_callback callback, void *user, char *error, int error_size);

// Can be called from any thread while pico_llama_generate runs.
void pico_llama_stop(pico_llama *h);

void pico_llama_free(pico_llama *h);

#ifdef __cplusplus
}
#endif

#endif
