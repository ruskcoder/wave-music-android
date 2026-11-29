// JNI bridge to whisper.cpp for com.ruskcoder.wavemusic.data.align.Whisper.
#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <string>
#include <thread>
#include "whisper.h"

#define TAG "WaveWhisper"

namespace {

struct Session {
    whisper_context *ctx;
    std::atomic<bool> abort{false};
};

bool should_abort(void *data) {
    return static_cast<Session *>(data)->abort.load();
}

void quiet_log(enum ggml_log_level level, const char *text, void *) {
    if (level >= GGML_LOG_LEVEL_WARN) __android_log_write(ANDROID_LOG_WARN, TAG, text);
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_ruskcoder_wavemusic_data_align_Whisper_nativeInit(JNIEnv *env, jobject, jstring path) {
    whisper_log_set(quiet_log, nullptr);
    const char *p = env->GetStringUTFChars(path, nullptr);
    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    cparams.flash_attn = false;
    whisper_context *ctx = whisper_init_from_file_with_params(p, cparams);
    env->ReleaseStringUTFChars(path, p);
    if (ctx == nullptr) return 0;
    auto *s = new Session();
    s->ctx = ctx;
    return reinterpret_cast<jlong>(s);
}

extern "C" JNIEXPORT void JNICALL
Java_com_ruskcoder_wavemusic_data_align_Whisper_nativeFree(JNIEnv *, jobject, jlong handle) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (s == nullptr) return;
    whisper_free(s->ctx);
    delete s;
}

extern "C" JNIEXPORT void JNICALL
Java_com_ruskcoder_wavemusic_data_align_Whisper_nativeAbort(JNIEnv *, jobject, jlong handle) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (s != nullptr) s->abort.store(true);
}

/**
 * Transcribes 16 kHz mono [samples] into words, one per line: "startMs\tendMs\tword".
 * [prompt] (may be null) primes the decoder with the words it should expect.
 * Returns null when aborted or on failure.
 */
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_ruskcoder_wavemusic_data_align_Whisper_nativeTranscribe(JNIEnv *env, jobject, jlong handle, jfloatArray samples, jint threads, jstring prompt) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (s == nullptr) return nullptr;
    s->abort.store(false);

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = threads > 0 ? threads : 4;
    params.language = "en";
    params.translate = false;
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.no_context = true;
    params.single_segment = false;
    // One word per segment, each with its own start and end.
    params.token_timestamps = true;
    params.max_len = 1;
    params.split_on_word = true;
    params.suppress_blank = true;
    params.suppress_nst = true;
    params.abort_callback = should_abort;
    params.abort_callback_user_data = s;

    const char *promptChars = prompt != nullptr ? env->GetStringUTFChars(prompt, nullptr) : nullptr;
    params.initial_prompt = promptChars;

    jsize n = env->GetArrayLength(samples);
    jfloat *data = env->GetFloatArrayElements(samples, nullptr);
    int rc = whisper_full(s->ctx, params, data, n);
    env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);
    if (promptChars != nullptr) env->ReleaseStringUTFChars(prompt, promptChars);
    if (rc != 0 || s->abort.load()) return nullptr;

    std::string out;
    int segments = whisper_full_n_segments(s->ctx);
    for (int i = 0; i < segments; i++) {
        const char *text = whisper_full_get_segment_text(s->ctx, i);
        if (text == nullptr || text[0] == '\0') continue;
        // Segment times are in 10 ms units.
        int64_t t0 = whisper_full_get_segment_t0(s->ctx, i) * 10;
        int64_t t1 = whisper_full_get_segment_t1(s->ctx, i) * 10;
        out += std::to_string(t0);
        out += '\t';
        out += std::to_string(t1);
        out += '\t';
        for (const char *c = text; *c; c++) {
            if (*c != '\t' && *c != '\n') out += *c;
        }
        out += '\n';
    }
    // As UTF-8 bytes: NewStringUTF only takes modified UTF-8.
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(out.size()));
    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte *>(out.data()));
    return bytes;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_ruskcoder_wavemusic_data_align_Whisper_nativeThreads(JNIEnv *, jobject) {
    unsigned n = std::thread::hardware_concurrency();
    return static_cast<jint>(n == 0 ? 4 : n);
}
