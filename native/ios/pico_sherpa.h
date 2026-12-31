// Small C API over sherpa-onnx (offline voice) for iOS. Android and desktop use its own Java libraries.
// Compiled by the Xcode project, called from Kotlin through cinterop. Every string is UTF-8.
#ifndef PICO_SHERPA_H
#define PICO_SHERPA_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct pico_stt pico_stt;
typedef struct pico_tts pico_tts;

typedef struct pico_stt_config {
    const char *vad;
    const char *encoder;
    const char *decoder;
    const char *tokens;
    const char *lang;
    float threshold;
    float min_silence;
    float min_speech;
    float max_speech;
    float buffer_seconds;
    int32_t window;
    int32_t tail_paddings;
    int32_t sample_rate;
    int32_t canary; // 1: NVIDIA Canary, 0: Whisper
} pico_stt_config;

// Voice detector + Whisper or Canary. NULL when the models cannot be loaded.
pico_stt *pico_stt_open(const pico_stt_config *config);
void pico_stt_accept(pico_stt *h, const float *samples, int32_t count);
void pico_stt_flush(pico_stt *h);
// Sound of the next phrase that ended, or NULL when there is none. [start]: its first sample, counted since the last reset.
// Free it with pico_free.
float *pico_stt_next(pico_stt *h, int32_t *start, int32_t *count);
// Text of a phrase, or NULL. Free it with pico_free.
char *pico_stt_decode(pico_stt *h, const float *samples, int32_t count);
// 1 while someone is speaking at the end of the audio given so far.
int32_t pico_stt_speaking(pico_stt *h);
void pico_stt_reset(pico_stt *h);
void pico_stt_close(pico_stt *h);

// Piper voice. NULL when the model cannot be loaded.
pico_tts *pico_tts_open(const char *model, const char *tokens, const char *data_dir);
// Supertonic: every voice and language in one model. NULL when it cannot be loaded.
pico_tts *pico_tts_open_supertonic(const char *duration_predictor, const char *text_encoder, const char *vector_estimator,
                                   const char *vocoder, const char *tts_json, const char *unicode_indexer, const char *voice_style);
// Samples between -1 and 1, or NULL. Free them with pico_free.
// [lang], [voice] and [steps] only count for Supertonic.
float *pico_tts_generate(pico_tts *h, const char *text, float speed, const char *lang, int32_t voice, int32_t steps,
                         int32_t *count, int32_t *sample_rate);
void pico_tts_close(pico_tts *h);

void pico_free(void *p);

#ifdef __cplusplus
}
#endif

#endif
