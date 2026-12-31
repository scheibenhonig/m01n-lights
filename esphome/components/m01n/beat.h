#pragma once
#include <cstdint>

namespace esphome {
namespace m01n {

// Simple onset detector on the loudness (dBFS, one value per measurement window):
// a beat is a value clearly above the recent average, not too soon after the last one.
struct BeatDetector {
  float average{-90.0f};
  uint32_t last{0};

  bool update(float level, uint32_t now, float floor_db, float rise_db = 5.0f, uint32_t gap_ms = 250) {
    if (!(level > -200.0f)) return false;  // NaN / -inf: digital silence
    bool beat = level >= floor_db && level - this->average >= rise_db && now - this->last >= gap_ms;
    this->average += 0.1f * (level - this->average);  // about 1 s at 100 ms windows
    if (beat) this->last = now;
    return beat;
  }
};

}  // namespace m01n
}  // namespace esphome
