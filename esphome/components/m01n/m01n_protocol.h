#pragma once
// M01N frame format, independent of ESPHome so it can be unit-tested on a PC (see tests/).

#include <cstddef>
#include <cstdint>
#include <functional>
#include <vector>

namespace esphome::m01n {

/// Builds and checks frames: AA 55 | cmd | len(2, BE) | payload | crc8-of-STM32-CRC32.
class Protocol {
 public:
  static uint8_t checksum(const uint8_t *data, size_t len);
  static std::vector<uint8_t> frame(uint8_t cmd, const uint8_t *payload, size_t len);
};

/// Reassembles notification chunks into checksum-verified frames.
class FrameParser {
 public:
  /// Feeds bytes; calls on_frame(cmd, payload, len) for every complete valid frame.
  void feed(const uint8_t *data, size_t len, const std::function<void(uint8_t, const uint8_t *, size_t)> &on_frame);
  void reset() { this->buf_.clear(); }

 protected:
  std::vector<uint8_t> buf_;
};

}  // namespace esphome::m01n
