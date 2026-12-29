#include <jni.h>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "fft_engine.hpp"
#include "iq_writer.hpp"
#include "spsc_ring.hpp"

namespace {

struct EngineHandle {
    std::unique_ptr<halfclubrf::SpscRingBuffer> ring;
    std::unique_ptr<halfclubrf::FftEngine> fft;
    std::unique_ptr<halfclubrf::IqWriter> writer;
    std::vector<std::uint8_t> dsp_scratch;
    std::mutex writer_mutex;
};

EngineHandle* as_handle(jlong ptr) {
    return reinterpret_cast<EngineHandle*>(ptr);
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_halfclub_rf_core_dsp_NativeDspBridge_nativeCreate(
    JNIEnv*, jobject, jint fft_size, jint ring_capacity_bytes) {
    auto* h = new EngineHandle();
    const std::size_t safe_fft = (fft_size >= 64) ? static_cast<std::size_t>(fft_size) : 1024;
    const std::size_t safe_ring = (ring_capacity_bytes >= 262144)
        ? static_cast<std::size_t>(ring_capacity_bytes)
        : static_cast<std::size_t>(8 * 1024 * 1024);

    h->ring = std::make_unique<halfclubrf::SpscRingBuffer>(safe_ring);
    h->fft = std::make_unique<halfclubrf::FftEngine>(safe_fft);
    h->writer = std::make_unique<halfclubrf::IqWriter>();
    h->dsp_scratch.resize(safe_fft * 8); // up to 4 blocks worth of cs8 IQ
    return reinterpret_cast<jlong>(h);
}

JNIEXPORT void JNICALL
Java_com_halfclub_rf_core_dsp_NativeDspBridge_nativeDestroy(JNIEnv*, jobject, jlong ptr) {
    auto* h = as_handle(ptr);
    if (!h) return;
    {
        std::lock_guard<std::mutex> lock(h->writer_mutex);
        if (h->writer) h->writer->close();
    }
    delete h;
}

JNIEXPORT jint JNICALL
Java_com_halfclub_rf_core_dsp_NativeDspBridge_nativePushIq(
    JNIEnv* env, jobject, jlong ptr, jbyteArray data, jint len) {
    auto* h = as_handle(ptr);
    if (!h || !data || len <= 0) return 0;

    const jint arr_len = env->GetArrayLength(data);
    const jint safe_len = (len < arr_len) ? len : arr_len;
    if (safe_len <= 0) return 0;

    jbyte* elems = env->GetByteArrayElements(data, nullptr);
    if (!elems) return 0;

    const auto written = h->ring->push(reinterpret_cast<const std::uint8_t*>(elems), static_cast<std::size_t>(safe_len));
    {
        std::lock_guard<std::mutex> lock(h->writer_mutex);
        if (h->writer->is_open()) {
            h->writer->write_cs8(reinterpret_cast<const std::int8_t*>(elems), static_cast<std::size_t>(safe_len));
        }
    }

    env->ReleaseByteArrayElements(data, elems, JNI_ABORT);
    return static_cast<jint>(written);
}

JNIEXPORT jboolean JNICALL
Java_com_halfclub_rf_core_dsp_NativeDspBridge_nativeComputeSpectrum(
    JNIEnv* env, jobject, jlong ptr, jfloatArray out_db, jfloatArray out_stats, jint max_blocks) {
    auto* h = as_handle(ptr);
    if (!h || !out_db) return JNI_FALSE;
    if (static_cast<std::size_t>(env->GetArrayLength(out_db)) < h->fft->size()) return JNI_FALSE;

    const std::size_t needed = h->fft->size() * 2;
    if (h->ring->available_read() < needed) {
        return JNI_FALSE;
    }

    const std::size_t want = std::min(h->dsp_scratch.size(), h->ring->available_read());
    const std::size_t got = h->ring->pop(h->dsp_scratch.data(), want);
    if (got < needed) return JNI_FALSE;

    jfloat* db_ptr = env->GetFloatArrayElements(out_db, nullptr);
    if (!db_ptr) return JNI_FALSE;

    const auto stats = h->fft->compute_cs8(
        reinterpret_cast<const std::int8_t*>(h->dsp_scratch.data()),
        got,
        static_cast<int>(max_blocks),
        db_ptr);

    env->ReleaseFloatArrayElements(out_db, db_ptr, 0);

    if (out_stats && env->GetArrayLength(out_stats) >= 3) {
        jfloat s[3] = {stats.noise_floor_db, stats.peak_db, static_cast<jfloat>(stats.peak_bin)};
        env->SetFloatArrayRegion(out_stats, 0, 3, s);
    }
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_halfclub_rf_core_dsp_NativeDspBridge_nativeGenerateTestFrame(
    JNIEnv* env, jobject, jlong ptr, jdouble phase, jfloatArray out_db, jfloatArray out_stats) {
    auto* h = as_handle(ptr);
    if (!h || !out_db) return;
    if (static_cast<std::size_t>(env->GetArrayLength(out_db)) < h->fft->size()) return;

    const std::size_t pairs = h->dsp_scratch.size() / 2;
    h->fft->generate_test_iq(reinterpret_cast<std::int8_t*>(h->dsp_scratch.data()), pairs, phase);

    // Also feed test IQ into active recorder if user tests capture without HackRF attached
    {
        std::lock_guard<std::mutex> lock(h->writer_mutex);
        if (h->writer->is_open()) {
            h->writer->write_cs8(reinterpret_cast<const std::int8_t*>(h->dsp_scratch.data()), pairs * 2);
        }
    }

    jfloat* db_ptr = env->GetFloatArrayElements(out_db, nullptr);
    if (!db_ptr) return;

    const auto stats = h->fft->compute_cs8(
        reinterpret_cast<const std::int8_t*>(h->dsp_scratch.data()),
        pairs * 2,
        2,
        db_ptr);

    env->ReleaseFloatArrayElements(out_db, db_ptr, 0);

    if (out_stats && env->GetArrayLength(out_stats) >= 3) {
        jfloat s[3] = {stats.noise_floor_db, stats.peak_db, static_cast<jfloat>(stats.peak_bin)};
        env->SetFloatArrayRegion(out_stats, 0, 3, s);
    }
}

JNIEXPORT jlong JNICALL
Java_com_halfclub_rf_core_dsp_NativeDspBridge_nativeDroppedBytes(JNIEnv*, jobject, jlong ptr) {
    auto* h = as_handle(ptr);
    return h ? static_cast<jlong>(h->ring->dropped_bytes()) : 0L;
}

JNIEXPORT void JNICALL
Java_com_halfclub_rf_core_dsp_NativeDspBridge_nativeClearRing(JNIEnv*, jobject, jlong ptr) {
    auto* h = as_handle(ptr);
    if (h) {
        h->ring->clear();
        h->ring->reset_stats();
    }
}

JNIEXPORT jboolean JNICALL
Java_com_halfclub_rf_core_dsp_NativeDspBridge_nativeOpenRecorder(
    JNIEnv* env, jobject, jlong ptr, jstring path, jint format) {
    auto* h = as_handle(ptr);
    if (!h || !path) return JNI_FALSE;
    const char* cpath = env->GetStringUTFChars(path, nullptr);
    if (!cpath) return JNI_FALSE;
    bool ok = false;
    {
        std::lock_guard<std::mutex> lock(h->writer_mutex);
        ok = h->writer->open(std::string(cpath), static_cast<int>(format));
    }
    env->ReleaseStringUTFChars(path, cpath);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_halfclub_rf_core_dsp_NativeDspBridge_nativeCloseRecorder(JNIEnv*, jobject, jlong ptr) {
    auto* h = as_handle(ptr);
    if (!h) return;
    std::lock_guard<std::mutex> lock(h->writer_mutex);
    h->writer->close();
}

JNIEXPORT jlong JNICALL
Java_com_halfclub_rf_core_dsp_NativeDspBridge_nativeRecorderBytes(JNIEnv*, jobject, jlong ptr) {
    auto* h = as_handle(ptr);
    return h ? static_cast<jlong>(h->writer->bytes_written()) : 0L;
}

JNIEXPORT jlong JNICALL
Java_com_halfclub_rf_core_dsp_NativeDspBridge_nativeRecorderSamples(JNIEnv*, jobject, jlong ptr) {
    auto* h = as_handle(ptr);
    return h ? static_cast<jlong>(h->writer->sample_pairs_written()) : 0L;
}

} // extern "C"
