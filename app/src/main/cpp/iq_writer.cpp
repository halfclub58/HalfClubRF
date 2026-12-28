#include "iq_writer.hpp"

namespace halfclubrf {

IqWriter::~IqWriter() {
    close();
}

bool IqWriter::open(const std::string& path, int format) {
    close();
    format_ = format;
    file_ = std::fopen(path.c_str(), "wb");
    if (!file_) return false;
    std::setvbuf(file_, nullptr, _IOFBF, 262144);
    bytes_written_.store(0, std::memory_order_relaxed);
    samples_written_.store(0, std::memory_order_relaxed);
    return true;
}

std::size_t IqWriter::write_cs8(const std::int8_t* data, std::size_t len) {
    if (!file_ || len < 2) return 0;
    const std::size_t even_len = len & ~static_cast<std::size_t>(1);

    if (format_ == FORMAT_CS8) {
        const std::size_t w = std::fwrite(data, 1, even_len, file_);
        bytes_written_.fetch_add(w, std::memory_order_relaxed);
        samples_written_.fetch_add(w / 2, std::memory_order_relaxed);
        return w;
    }

    // PortaPack Mayhem .C16: signed 16-bit little-endian I/Q scaled from 8-bit by << 8
    if (c16_scratch_.size() < even_len) {
        c16_scratch_.resize(even_len);
    }
    for (std::size_t i = 0; i < even_len; ++i) {
        c16_scratch_[i] = static_cast<std::int16_t>(static_cast<std::int16_t>(data[i]) << 8);
    }
    const std::size_t written_elems = std::fwrite(c16_scratch_.data(), sizeof(std::int16_t), even_len, file_);
    const std::size_t written_bytes = written_elems * sizeof(std::int16_t);
    bytes_written_.fetch_add(written_bytes, std::memory_order_relaxed);
    samples_written_.fetch_add(written_elems / 2, std::memory_order_relaxed);
    return written_bytes;
}

void IqWriter::close() {
    if (file_) {
        std::fflush(file_);
        std::fclose(file_);
        file_ = nullptr;
    }
}

} // namespace halfclubrf
