#pragma once

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <vector>

namespace halfclubrf {

/**
 * Lock-free Single-Producer Single-Consumer (SPSC) byte ring buffer.
 * Capacity is rounded up to a power of two for branchless bitmask indexing.
 * Zero heap allocations after construction; cache-line separated indices
 * prevent false sharing between USB reader thread and DSP consumer thread.
 */
class SpscRingBuffer {
public:
    explicit SpscRingBuffer(std::size_t min_capacity_bytes)
        : capacity_(next_pow2(min_capacity_bytes)),
          mask_(capacity_ - 1),
          storage_(capacity_, 0) {}

    std::size_t capacity() const noexcept { return capacity_; }

    std::size_t available_read() const noexcept {
        const auto w = write_idx_.load(std::memory_order_acquire);
        const auto r = read_idx_.load(std::memory_order_relaxed);
        return w - r;
    }

    std::size_t available_write() const noexcept {
        const auto w = write_idx_.load(std::memory_order_relaxed);
        const auto r = read_idx_.load(std::memory_order_acquire);
        return capacity_ - (w - r);
    }

    /** Producer: writes up to len bytes. Returns actual bytes written (drops excess). */
    std::size_t push(const std::uint8_t* data, std::size_t len) noexcept {
        const auto w = write_idx_.load(std::memory_order_relaxed);
        const auto r = read_idx_.load(std::memory_order_acquire);
        const std::size_t free_space = capacity_ - (w - r);
        const std::size_t to_write = (len <= free_space) ? len : free_space;
        if (to_write < len) {
            dropped_bytes_.fetch_add(len - to_write, std::memory_order_relaxed);
        }
        if (to_write == 0) return 0;

        const std::size_t pos = w & mask_;
        const std::size_t first = (to_write <= (capacity_ - pos)) ? to_write : (capacity_ - pos);
        std::memcpy(storage_.data() + pos, data, first);
        if (to_write > first) {
            std::memcpy(storage_.data(), data + first, to_write - first);
        }
        write_idx_.store(w + to_write, std::memory_order_release);
        return to_write;
    }

    /** Consumer: reads up to len bytes into dst. Returns bytes read. */
    std::size_t pop(std::uint8_t* dst, std::size_t len) noexcept {
        const auto r = read_idx_.load(std::memory_order_relaxed);
        const auto w = write_idx_.load(std::memory_order_acquire);
        const std::size_t avail = w - r;
        const std::size_t to_read = (len <= avail) ? len : avail;
        if (to_read == 0) return 0;

        const std::size_t pos = r & mask_;
        const std::size_t first = (to_read <= (capacity_ - pos)) ? to_read : (capacity_ - pos);
        std::memcpy(dst, storage_.data() + pos, first);
        if (to_read > first) {
            std::memcpy(dst + first, storage_.data(), to_read - first);
        }
        read_idx_.store(r + to_read, std::memory_order_release);
        return to_read;
    }

    void clear() noexcept {
        read_idx_.store(write_idx_.load(std::memory_order_acquire), std::memory_order_release);
    }

    std::uint64_t dropped_bytes() const noexcept {
        return dropped_bytes_.load(std::memory_order_relaxed);
    }

    void reset_stats() noexcept {
        dropped_bytes_.store(0, std::memory_order_relaxed);
    }

private:
    static std::size_t next_pow2(std::size_t v) noexcept {
        if (v < 1024) return 1024;
        v--;
        v |= v >> 1;
        v |= v >> 2;
        v |= v >> 4;
        v |= v >> 8;
        v |= v >> 16;
        if constexpr (sizeof(std::size_t) >= 8) {
            v |= v >> 32;
        }
        return v + 1;
    }

    const std::size_t capacity_;
    const std::size_t mask_;
    std::vector<std::uint8_t> storage_;

    alignas(64) std::atomic<std::size_t> write_idx_{0};
    alignas(64) std::atomic<std::size_t> read_idx_{0};
    alignas(64) std::atomic<std::uint64_t> dropped_bytes_{0};
};

} // namespace halfclubrf
