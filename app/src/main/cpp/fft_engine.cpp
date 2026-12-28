#include "fft_engine.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <numbers>

namespace halfclubrf {

namespace {
constexpr float kMinPower = 1e-14f;
constexpr float kHistMinDb = -140.0f;
constexpr float kHistMaxDb = 10.0f;
constexpr int kHistBins = 300; // 0.5 dB resolution
} // namespace

FftEngine::FftEngine(std::size_t fft_size)
    : n_(fft_size),
      window_(fft_size),
      cos_lut_(fft_size / 2),
      sin_lut_(fft_size / 2),
      bit_rev_(fft_size),
      re_(fft_size),
      im_(fft_size),
      acc_(fft_size, 0.0) {
    // Clamp/validate power of two >= 16
    std::size_t tmp = n_;
    levels_ = 0;
    while (tmp > 1) {
        tmp >>= 1;
        levels_++;
    }

    const double two_pi = 2.0 * std::numbers::pi_v<double>;
    double w_sum = 0.0;
    for (std::size_t i = 0; i < n_; ++i) {
        const double x = two_pi * static_cast<double>(i) / static_cast<double>(n_ - 1);
        const double w = 0.35875 - 0.48829 * std::cos(x) + 0.14128 * std::cos(2.0 * x) -
                         0.01168 * std::cos(3.0 * x);
        window_[i] = static_cast<float>(w);
        w_sum += w;
    }
    window_gain_ = static_cast<float>(w_sum * w_sum);

    for (std::size_t i = 0; i < n_ / 2; ++i) {
        const double angle = two_pi * static_cast<double>(i) / static_cast<double>(n_);
        cos_lut_[i] = static_cast<float>(std::cos(angle));
        sin_lut_[i] = static_cast<float>(-std::sin(angle)); // forward DFT: e^{-j 2pi k/N}
    }

    for (std::size_t i = 0; i < n_; ++i) {
        std::size_t x = i;
        std::size_t r = 0;
        for (int b = 0; b < levels_; ++b) {
            r = (r << 1) | (x & 1);
            x >>= 1;
        }
        bit_rev_[i] = r;
    }
}

void FftEngine::forward(float* re, float* im) const noexcept {
    for (std::size_t i = 0; i < n_; ++i) {
        const std::size_t j = bit_rev_[i];
        if (j > i) {
            std::swap(re[i], re[j]);
            std::swap(im[i], im[j]);
        }
    }

    for (std::size_t size = 2; size <= n_; size <<= 1) {
        const std::size_t half = size >> 1;
        const std::size_t step = n_ / size;
        for (std::size_t start = 0; start < n_; start += size) {
            std::size_t k = 0;
            for (std::size_t j = start; j < start + half; ++j) {
                const std::size_t l = j + half;
                const float wr = cos_lut_[k];
                const float wi = sin_lut_[k];
                const float tr = re[l] * wr - im[l] * wi;
                const float ti = re[l] * wi + im[l] * wr;
                re[l] = re[j] - tr;
                im[l] = im[j] - ti;
                re[j] += tr;
                im[j] += ti;
                k += step;
            }
        }
    }
}

SpectrumStats FftEngine::estimate_stats(const float* db) const noexcept {
    // O(N) fixed-bin histogram median eliminates O(N log N) sorting per frame
    std::array<std::uint32_t, kHistBins> hist{};
    const float inv_span = static_cast<float>(kHistBins - 1) / (kHistMaxDb - kHistMinDb);

    SpectrumStats stats{};
    const std::size_t dc = n_ / 2;
    float best_db = -200.0f;
    std::int32_t best_bin = static_cast<std::int32_t>(dc);

    for (std::size_t i = 0; i < n_; ++i) {
        const float v = db[i];
        int bin = static_cast<int>((v - kHistMinDb) * inv_span);
        if (bin < 0) bin = 0;
        if (bin >= kHistBins) bin = kHistBins - 1;
        hist[static_cast<std::size_t>(bin)]++;

        // Skip narrow DC leakage region (±3 bins around center) for peak readout
        const bool in_dc = (i + 3 >= dc) && (i <= dc + 2);
        if (!in_dc && v > best_db) {
            best_db = v;
            best_bin = static_cast<std::int32_t>(i);
        }
    }

    const std::uint32_t target = static_cast<std::uint32_t>(n_ / 2);
    std::uint32_t cumulative = 0;
    float median_db = -95.0f;
    for (int b = 0; b < kHistBins; ++b) {
        cumulative += hist[static_cast<std::size_t>(b)];
        if (cumulative >= target) {
            median_db = kHistMinDb + (static_cast<float>(b) / inv_span);
            break;
        }
    }

    stats.noise_floor_db = median_db;
    stats.peak_db = best_db;
    stats.peak_bin = best_bin;
    return stats;
}

SpectrumStats FftEngine::compute_cs8(const std::int8_t* iq, std::size_t iq_len,
                                     int max_blocks, float* out_db) noexcept {
    const std::size_t total_pairs = iq_len / 2;
    if (total_pairs < n_) {
        return SpectrumStats{};
    }

    const int blocks = std::max(1, std::min(max_blocks, static_cast<int>((2 * total_pairs) / n_ - 1)));
    const std::size_t stride = (blocks > 1) ? ((total_pairs - n_) / static_cast<std::size_t>(blocks - 1)) : 0;

    std::fill(acc_.begin(), acc_.end(), 0.0);

    for (int b = 0; b < blocks; ++b) {
        const std::size_t off = 2 * static_cast<std::size_t>(b) * stride;
        float sum_i = 0.0f;
        float sum_q = 0.0f;
        for (std::size_t i = 0; i < n_; ++i) {
            sum_i += static_cast<float>(iq[off + 2 * i]);
            sum_q += static_cast<float>(iq[off + 2 * i + 1]);
        }
        const float mean_i = sum_i / static_cast<float>(n_);
        const float mean_q = sum_q / static_cast<float>(n_);

        constexpr float inv128 = 1.0f / 128.0f;
        for (std::size_t i = 0; i < n_; ++i) {
            const float w = window_[i] * inv128;
            re_[i] = (static_cast<float>(iq[off + 2 * i]) - mean_i) * w;
            im_[i] = (static_cast<float>(iq[off + 2 * i + 1]) - mean_q) * w;
        }

        forward(re_.data(), im_.data());

        for (std::size_t k = 0; k < n_; ++k) {
            const double r = static_cast<double>(re_[k]);
            const double m = static_cast<double>(im_[k]);
            acc_[k] += r * r + m * m;
        }
    }

    const std::size_t half = n_ / 2;
    const double norm = 1.0 / (static_cast<double>(blocks) * static_cast<double>(window_gain_));
    for (std::size_t i = 0; i < n_; ++i) {
        const std::size_t k = (i + half) & (n_ - 1);
        const double p = std::max(acc_[k] * norm, static_cast<double>(kMinPower));
        out_db[i] = static_cast<float>(10.0 * std::log10(p));
    }

    return estimate_stats(out_db);
}

void FftEngine::generate_test_iq(std::int8_t* out_iq, std::size_t sample_pairs,
                                 double phase_offset) noexcept {
    // Deterministic demo signal: 3 drifting/pulsed RF carriers + subtle wideband noise + DC spike
    std::uint32_t rng = 0x9E3779B9u ^ static_cast<std::uint32_t>(phase_offset * 1000.0);
    auto next_noise = [&]() -> float {
        rng ^= rng << 13;
        rng ^= rng >> 17;
        rng ^= rng << 5;
        return static_cast<float>(static_cast<std::int32_t>(rng & 0xFFFFu) - 32768) / 32768.0f;
    };

    const double two_pi = 2.0 * std::numbers::pi_v<double>;
    const double f1 = 0.14;                                     // Strong steady carrier
    const double f2 = -0.27 + 0.04 * std::sin(phase_offset * 0.25); // Slowly drifting FM-like signal
    const double f3 = 0.36;                                     // Pulsed ISM burst
    const double burst_amp = (std::fmod(phase_offset, 3.0) < 0.8) ? 28.0 : 2.0;

    for (std::size_t i = 0; i < sample_pairs; ++i) {
        const double t = phase_offset * 100.0 + static_cast<double>(i);
        const double a1 = two_pi * f1 * t;
        const double a2 = two_pi * f2 * t;
        const double a3 = two_pi * f3 * t;

        const float sig_i = static_cast<float>(
            42.0 * std::cos(a1) + 22.0 * std::cos(a2) + burst_amp * std::cos(a3) +
            1.5 + 4.5 * next_noise());
        const float sig_q = static_cast<float>(
            42.0 * std::sin(a1) + 22.0 * std::sin(a2) + burst_amp * std::sin(a3) -
            1.0 + 4.5 * next_noise());

        out_iq[2 * i] = static_cast<std::int8_t>(std::clamp(sig_i, -127.0f, 127.0f));
        out_iq[2 * i + 1] = static_cast<std::int8_t>(std::clamp(sig_q, -127.0f, 127.0f));
    }
}

} // namespace halfclubrf
