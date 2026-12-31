#include "pico_sherpa.h"

#include <stdlib.h>
#include <string.h>
#include <stdio.h>

#include "sherpa-onnx/c-api/c-api.h"

struct pico_stt {
    const SherpaOnnxVoiceActivityDetector *vad;
    const SherpaOnnxOfflineRecognizer *recognizer;
    int32_t sample_rate;
};

struct pico_tts {
    const SherpaOnnxOfflineTts *tts;
    int32_t supertonic;
};

pico_stt *pico_stt_open(const pico_stt_config *c) {
    SherpaOnnxVadModelConfig vad;
    memset(&vad, 0, sizeof(vad));
    vad.silero_vad.model = c->vad;
    vad.silero_vad.threshold = c->threshold;
    vad.silero_vad.min_silence_duration = c->min_silence;
    vad.silero_vad.min_speech_duration = c->min_speech;
    vad.silero_vad.max_speech_duration = c->max_speech;
    vad.silero_vad.window_size = c->window;
    vad.sample_rate = c->sample_rate;
    vad.num_threads = 1;
    vad.provider = "cpu";

    SherpaOnnxOfflineRecognizerConfig rec;
    memset(&rec, 0, sizeof(rec));
    rec.feat_config.sample_rate = c->sample_rate;
    rec.feat_config.feature_dim = 80;
    if (c->canary) {
        rec.model_config.canary.encoder = c->encoder;
        rec.model_config.canary.decoder = c->decoder;
        rec.model_config.canary.src_lang = c->lang;
        rec.model_config.canary.tgt_lang = c->lang;
        rec.model_config.canary.use_pnc = 1;
    } else {
        rec.model_config.whisper.encoder = c->encoder;
        rec.model_config.whisper.decoder = c->decoder;
        rec.model_config.whisper.language = c->lang;
        rec.model_config.whisper.task = "transcribe";
        rec.model_config.whisper.tail_paddings = c->tail_paddings;
        rec.model_config.model_type = "whisper";
    }
    rec.model_config.tokens = c->tokens;
    rec.model_config.num_threads = 2;
    rec.model_config.provider = "cpu";
    rec.decoding_method = "greedy_search";

    pico_stt *h = calloc(1, sizeof(pico_stt));
    if (!h) return NULL;
    h->sample_rate = c->sample_rate;
    h->vad = SherpaOnnxCreateVoiceActivityDetector(&vad, c->buffer_seconds);
    h->recognizer = SherpaOnnxCreateOfflineRecognizer(&rec);
    if (!h->vad || !h->recognizer) {
        pico_stt_close(h);
        return NULL;
    }
    return h;
}

void pico_stt_accept(pico_stt *h, const float *samples, int32_t count) {
    SherpaOnnxVoiceActivityDetectorAcceptWaveform(h->vad, samples, count);
}

void pico_stt_flush(pico_stt *h) { SherpaOnnxVoiceActivityDetectorFlush(h->vad); }

float *pico_stt_next(pico_stt *h, int32_t *start, int32_t *count) {
    if (SherpaOnnxVoiceActivityDetectorEmpty(h->vad)) return NULL;
    float *samples = NULL;
    const SherpaOnnxSpeechSegment *speech = SherpaOnnxVoiceActivityDetectorFront(h->vad);
    if (speech) {
        samples = malloc(sizeof(float) * (size_t)(speech->n > 0 ? speech->n : 1));
        if (samples) {
            memcpy(samples, speech->samples, sizeof(float) * (size_t)speech->n);
            *start = speech->start;
            *count = speech->n;
        }
        SherpaOnnxDestroySpeechSegment(speech);
    }
    SherpaOnnxVoiceActivityDetectorPop(h->vad);
    return samples;
}

char *pico_stt_decode(pico_stt *h, const float *samples, int32_t count) {
    char *text = NULL;
    const SherpaOnnxOfflineStream *stream = SherpaOnnxCreateOfflineStream(h->recognizer);
    if (!stream) return NULL;
    SherpaOnnxAcceptWaveformOffline(stream, h->sample_rate, samples, count);
    SherpaOnnxDecodeOfflineStream(h->recognizer, stream);
    const SherpaOnnxOfflineRecognizerResult *result = SherpaOnnxGetOfflineStreamResult(stream);
    if (result) {
        if (result->text) text = strdup(result->text);
        SherpaOnnxDestroyOfflineRecognizerResult(result);
    }
    SherpaOnnxDestroyOfflineStream(stream);
    return text;
}

int32_t pico_stt_speaking(pico_stt *h) { return SherpaOnnxVoiceActivityDetectorDetected(h->vad); }

void pico_stt_reset(pico_stt *h) {
    SherpaOnnxVoiceActivityDetectorReset(h->vad);
    SherpaOnnxVoiceActivityDetectorClear(h->vad);
}

void pico_stt_close(pico_stt *h) {
    if (!h) return;
    if (h->vad) SherpaOnnxDestroyVoiceActivityDetector(h->vad);
    if (h->recognizer) SherpaOnnxDestroyOfflineRecognizer(h->recognizer);
    free(h);
}

static pico_tts *open_tts(SherpaOnnxOfflineTtsConfig *config, int32_t supertonic) {
    config->model.num_threads = 2;
    config->model.provider = "cpu";
    const SherpaOnnxOfflineTts *tts = SherpaOnnxCreateOfflineTts(config);
    if (!tts) return NULL;
    pico_tts *h = calloc(1, sizeof(pico_tts));
    if (!h) {
        SherpaOnnxDestroyOfflineTts(tts);
        return NULL;
    }
    h->tts = tts;
    h->supertonic = supertonic;
    return h;
}

pico_tts *pico_tts_open(const char *model, const char *tokens, const char *data_dir) {
    SherpaOnnxOfflineTtsConfig config;
    memset(&config, 0, sizeof(config));
    config.model.vits.model = model;
    config.model.vits.tokens = tokens;
    config.model.vits.data_dir = data_dir;
    config.model.vits.length_scale = 1.0f;
    return open_tts(&config, 0);
}

pico_tts *pico_tts_open_supertonic(const char *duration_predictor, const char *text_encoder, const char *vector_estimator,
                                   const char *vocoder, const char *tts_json, const char *unicode_indexer, const char *voice_style) {
    SherpaOnnxOfflineTtsConfig config;
    memset(&config, 0, sizeof(config));
    config.model.supertonic.duration_predictor = duration_predictor;
    config.model.supertonic.text_encoder = text_encoder;
    config.model.supertonic.vector_estimator = vector_estimator;
    config.model.supertonic.vocoder = vocoder;
    config.model.supertonic.tts_json = tts_json;
    config.model.supertonic.unicode_indexer = unicode_indexer;
    config.model.supertonic.voice_style = voice_style;
    return open_tts(&config, 1);
}

float *pico_tts_generate(pico_tts *h, const char *text, float speed, const char *lang, int32_t voice, int32_t steps,
                         int32_t *count, int32_t *sample_rate) {
    SherpaOnnxGenerationConfig generation;
    memset(&generation, 0, sizeof(generation));
    generation.speed = speed;
    char extra[32];
    if (h->supertonic) {
        snprintf(extra, sizeof(extra), "{\"lang\":\"%.8s\"}", lang);
        generation.sid = voice;
        generation.num_steps = steps;
        generation.extra = extra;
    }
    const SherpaOnnxGeneratedAudio *audio = SherpaOnnxOfflineTtsGenerateWithConfig(h->tts, text, &generation, NULL, NULL);
    if (!audio) return NULL;
    float *samples = NULL;
    if (audio->n > 0 && (samples = malloc(sizeof(float) * (size_t)audio->n))) {
        memcpy(samples, audio->samples, sizeof(float) * (size_t)audio->n);
        *count = audio->n;
        *sample_rate = audio->sample_rate;
    }
    SherpaOnnxDestroyOfflineTtsGeneratedAudio(audio);
    return samples;
}

void pico_tts_close(pico_tts *h) {
    if (!h) return;
    SherpaOnnxDestroyOfflineTts(h->tts);
    free(h);
}

void pico_free(void *p) { free(p); }
