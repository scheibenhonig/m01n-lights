#pragma once
#include <atomic>
#include <cmath>
#include <cstddef>
#include <cstdint>

namespace esphome {
namespace m01n {

// Beat detector on the bass of the microphone signal. A beat is a rise of the bass level above its
// recent average that is large compared with how much the level usually moves, so it adapts to
// quiet and loud, punchy and compressed music by itself. "sensitivity" (1..10) scales the threshold.
// feed() may run in the microphone task; the settings and the beat counter are atomics.
class BeatDetector {
 public:
  static constexpr int BLOCK = 512;          // 32 ms at 16 kHz
  static constexpr uint32_t BLOCK_MS = 32;
  static constexpr uint32_t GAP_MS = 280;    // at most about 200 beats per minute

  std::atomic<float> floor_db{-36.0f};
  std::atomic<float> sensitivity{5.0f};
  std::atomic<uint32_t> beats{0};
  std::atomic<float> level{-90.0f};          // bass level of the last block, dBFS

  // one 32 bit sample at 16 kHz
  void feed(int32_t sample) {
    float x = sample / 2147483648.0f * 4.0f;  // gain 4, like the sound level sensors
    this->low1_ += 0.057f * (x - this->low1_);             // two low passes at 150 Hz
    this->low2_ += 0.057f * (this->low1_ - this->low2_);
    this->rumble_ += 0.012f * (this->low2_ - this->rumble_);  // high pass at 30 Hz
    float bass = this->low2_ - this->rumble_;
    this->sum_ += bass * bass;
    if (++this->count_ < BLOCK) return;
    this->block_(10.0f * std::log10(this->sum_ / BLOCK + 1e-12f));
    this->sum_ = 0.0f;
    this->count_ = 0;
  }

 protected:
  void block_(float db) {
    float s = this->sensitivity.load();
    float min_rise = 3.25f - 0.25f * s;
    float needed = (2.6f - 0.22f * s) * this->deviation_;
    needed = needed < min_rise ? min_rise : (needed > 12.0f ? 12.0f : needed);
    float diff = db - this->average_;
    this->now_ += BLOCK_MS;
    if (db >= this->floor_db.load() && diff >= needed && db > this->previous_ && this->now_ - this->last_ >= GAP_MS) {
      this->last_ = this->now_;
      this->beats++;
    }
    this->average_ += 0.08f * diff;                                   // about 0.4 s
    this->deviation_ += 0.03f * (std::fabs(diff) - this->deviation_);  // about 1 s
    this->previous_ = db;
    this->level = db;
  }

  float low1_{0}, low2_{0}, rumble_{0}, sum_{0};
  int count_{0};
  float average_{-90.0f}, deviation_{0}, previous_{-90.0f};
  uint32_t now_{GAP_MS}, last_{0};
};

}  // namespace m01n
}  // namespace esphome
