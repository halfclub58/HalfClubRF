#pragma once

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

namespace halfclubrf {

/**
 * Buffered native IQ file writer.
 * Supports:
 *   - FORMAT_CS8 (0): interleaved signed 8-bit I/Q (HackRF native / SigMF ci8)
 *   - FORMAT_C16 (1): interleaved little-endian signed 16-bit I/Q (PortaPack .C16 / SigMF ci16_le)
 */
class IqWriter {
public:
    static constexpr int FORMAT_CS8 = 0;
    static constexpr int FORMAT_C16 = 1;

    IqWriter() = default;
    ~IqWriter();

    IqWriter(const IqWriter&) = delete;
    IqWriter& operator=(const IqWriter&) = delete;

    bool open(const std::string& path, int format);
    std::size_t write_cs8(const std::int8_t* data, std::size_t len);
    void close();

    bool is_open() const noexcept { return file_ != nullptr; }
    std::uint64_t bytes_written() const noexcept { return bytes_written_.load(std::memory_order_relaxed); }
    std::uint64_t sample_pairs_written() const noexcept { return samples_written_.load(std::memory_order_relaxed); }

private:
    std::FILE* file_ = nullptr;
    int format_ = FORMAT_CS8;
    std::vector<std::int16_t> c16_scratch_;
    std::atomic<std::uint64_t> bytes_written_{0};
    std::atomic<std::uint64_t> samples_written_{0};
};

} // namespace halfclubrf
