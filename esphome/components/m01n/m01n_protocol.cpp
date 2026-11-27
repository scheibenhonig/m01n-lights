#include "m01n_protocol.h"

namespace esphome::m01n {

static const size_t MAX_PAYLOAD = 64;

uint8_t Protocol::checksum(const uint8_t *data, size_t len) {
  // STM32 hardware CRC32: poly 0x04C11DB7, init 0xFFFFFFFF, no reflection,
  // fed with little-endian 32-bit words; the last word is zero-padded.
  uint32_t crc = 0xFFFFFFFF;
  for (size_t i = 0; i < len; i += 4) {
    uint32_t word = 0;
    for (size_t k = 0; k < 4; k++) {
      if (i + k < len)
        word |= uint32_t(data[i + k]) << (8 * k);
    }
    for (int bit = 31; bit >= 0; bit--) {
      uint32_t in = (word >> bit) & 1u;
      uint32_t msb = crc >> 31;
      crc <<= 1;
      if (msb ^ in)
        crc ^= 0x04C11DB7;
    }
  }
  return crc & 0xFF;
}

std::vector<uint8_t> Protocol::frame(uint8_t cmd, const uint8_t *payload, size_t len) {
  std::vector<uint8_t> out{0xAA, 0x55, cmd, uint8_t(len >> 8), uint8_t(len & 0xFF)};
  out.insert(out.end(), payload, payload + len);
  out.push_back(checksum(out.data() + 2, out.size() - 2));
  return out;
}

static int find_header(const std::vector<uint8_t> &b, size_t from) {
  for (size_t i = from; i + 1 < b.size(); i++) {
    if (b[i] == 0xAA && b[i + 1] == 0x55)
      return int(i);
  }
  return -1;
}

void FrameParser::feed(const uint8_t *data, size_t len,
                       const std::function<void(uint8_t, const uint8_t *, size_t)> &on_frame) {
  this->buf_.insert(this->buf_.end(), data, data + len);
  while (true) {
    int start = find_header(this->buf_, 0);
    if (start < 0) {
      bool keep = !this->buf_.empty() && this->buf_.back() == 0xAA;
      this->buf_.clear();
      if (keep)
        this->buf_.push_back(0xAA);
      return;
    }
    if (start > 0)
      this->buf_.erase(this->buf_.begin(), this->buf_.begin() + start);
    if (this->buf_.size() < 5)
      return;
    size_t plen = (size_t(this->buf_[3]) << 8) | this->buf_[4];
    if (plen > MAX_PAYLOAD) {
      this->buf_.erase(this->buf_.begin(), this->buf_.begin() + 2);
      continue;
    }
    size_t total = 5 + plen + 1;
    if (this->buf_.size() < total) {
      // a new header inside an incomplete frame means the frame was cut off
      int next = find_header(this->buf_, 2);
      if (next > 0 && size_t(next) < total) {
        this->buf_.erase(this->buf_.begin(), this->buf_.begin() + next);
        continue;
      }
      return;
    }
    if (Protocol::checksum(this->buf_.data() + 2, total - 3) == this->buf_[total - 1]) {
      on_frame(this->buf_[2], this->buf_.data() + 5, plen);
      this->buf_.erase(this->buf_.begin(), this->buf_.begin() + total);
    } else {
      this->buf_.erase(this->buf_.begin(), this->buf_.begin() + 2);
    }
  }
}

}  // namespace esphome::m01n
