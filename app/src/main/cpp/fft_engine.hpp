#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace halfclubrf {

struct SpectrumStats {
    float noise_floor_db = -100.0f;
    float peak_db = -100.0f;
    std::int32_t peak_bin = 0;
};

/**
 * Zero-allocation iterative radix-2 Cooley-Tukey complex FFT engine.
 * Computes Blackman-Harris windowed, DC-removed, FFT-shifted dBFS power spectrum
 * and O(N) histogram median noise-floor estimate.
 */
class FftEngine {
public:
    explicit FftEngine(std::size_t fft_size);

    std::size_t size() const noexcept { return n_; }

    /**
     * Computes FFT-shifted dBFS PSD from interleaved signed 8-bit IQ bytes.
     * Requires iq_len >= 2 * n_. Averages up to max_blocks overlapping windows.
     */
    SpectrumStats compute_cs8(const std::int8_t* iq, std::size_t iq_len,
                              int max_blocks, float* out_db) noexcept;

    /** Generates synthetic test IQ (carriers + noise floor) for bench/offline UI testing. */
    void generate_test_iq(std::int8_t* out_iq, std::size_t sample_pairs, double phase_offset) noexcept;

private:
    void forward(float* re, float* im) const noexcept;
    SpectrumStats estimate_stats(const float* db) const noexcept;

    std::size_t n_;
    int levels_ = 0;
    float window_gain_ = 1.0f;

    std::vector<float> window_;
    std::vector<float> cos_lut_;
    std::vector<float> sin_lut_;
    std::vector<std::size_t> bit_rev_;
    std::vector<float> re_;
    std::vector<float> im_;
    std::vector<double> acc_;
};

} // namespace halfclubrf
