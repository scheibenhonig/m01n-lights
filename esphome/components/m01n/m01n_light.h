#pragma once

#include "m01n.h"
#include "esphome/components/light/light_output.h"
#include "esphome/components/light/light_state.h"
#include "esphome/components/light/light_effect.h"

#ifdef USE_ESP32

#include <cmath>

namespace esphome::m01n {

/// The lamp as a cold/warm white light. Changes made on the lamp itself are reported back.
class M01NLight : public light::LightOutput, public Component {
 public:
  void set_hub(M01NLamp *hub) { this->hub_ = hub; }
  M01NLamp *hub() const { return this->hub_; }
  void set_cold_white_temperature(float mireds) { this->cold_mireds_ = mireds; }
  void set_warm_white_temperature(float mireds) { this->warm_mireds_ = mireds; }
  void set_constant_brightness(bool v) { this->constant_brightness_ = v; }

  void setup() override {
    this->hub_->add_on_status_callback([this](const LampStatus &s) { this->on_status_(s); });
    this->hub_->add_on_strobe_stopped_callback([this]() { this->resend(); });
  }

  light::LightTraits get_traits() override {
    auto traits = light::LightTraits();
    traits.set_supported_color_modes({light::ColorMode::COLD_WARM_WHITE});
    traits.set_min_mireds(this->cold_mireds_);
    traits.set_max_mireds(this->warm_mireds_);
    return traits;
  }

  void setup_state(light::LightState *state) override { this->state_ = state; }

  void write_state(light::LightState *state) override {
    float cw, ww;
    state->current_values_as_cwww(&cw, &ww, this->constant_brightness_);
    uint8_t warm = uint8_t(std::lround(ww * 100.0f));
    uint8_t cool = uint8_t(std::lround(cw * 100.0f));
    bool on = state->current_values.is_on() && (warm > 0 || cool > 0);
    if (!this->hub_->is_ready()) {
      // The lamp is the source of truth: once it connects, its status is taken over (on_status_).
      this->sent_on_ = -1;
      this->sent_warm_ = this->sent_cool_ = 255;
      return;
    }
    if (!on) {
      if (this->sent_on_ != 0)
        this->hub_->set_power(false);
      this->sent_on_ = 0;
      return;
    }
    // Switch on first (keeps the stored levels), then the levels. Not while the lamp strobes:
    // a power command would end the strobe.
    if (this->sent_on_ != 1 && !this->hub_->strobe_requested())
      this->hub_->set_power(true);
    this->sent_on_ = 1;
    if (warm != this->sent_warm_ || cool != this->sent_cool_)
      this->hub_->set_levels(warm, cool);
    this->sent_warm_ = warm;
    this->sent_cool_ = cool;
  }

  /// Re-send the full state (after the strobe ends, which leaves the light off).
  void resend() {
    this->sent_on_ = -1;
    this->sent_warm_ = this->sent_cool_ = 255;
    if (this->state_ != nullptr)
      this->write_state(this->state_);
  }

 protected:
  void on_status_(const LampStatus &s) {
    if (this->state_ == nullptr || s.strobe_active || this->hub_->strobe_requested())
      return;
    // Ignore echoes of our own recent commands; only follow changes made at the lamp.
    if (millis() - this->hub_->last_command_ms() < 3000)
      return;
    bool on = s.light_on && (s.warm > 0 || s.cool > 0);
    if (this->sent_on_ == (on ? 1 : 0) && (!on || (s.warm == this->sent_warm_ && s.cool == this->sent_cool_)))
      return;
    // Record the lamp's state as "sent", so the write_state() caused by this call sends nothing.
    this->sent_on_ = on ? 1 : 0;
    this->sent_warm_ = s.warm;
    this->sent_cool_ = s.cool;
    auto call = this->state_->make_call();
    call.set_state(on);
    call.set_transition_length(0);
    if (on && !this->constant_brightness_) {
      float w = s.warm / 100.0f, c = s.cool / 100.0f;
      float b = std::max(w, c);
      call.set_brightness(b);
      call.set_warm_white(w / b);
      call.set_cold_white(c / b);
    }
    call.perform();
  }

  M01NLamp *hub_{nullptr};
  light::LightState *state_{nullptr};
  float cold_mireds_{153.0f};  // 6500 K
  float warm_mireds_{370.0f};  // 2700 K
  bool constant_brightness_{false};
  int8_t sent_on_{-1};
  uint8_t sent_warm_{255};
  uint8_t sent_cool_{255};
};

/// Light effect that runs the lamp's own strobe (command 08). Only for m01n lights.
class M01NStrobeEffect : public light::LightEffect {
 public:
  explicit M01NStrobeEffect(const char *name) : LightEffect(name) {}
  void set_times(uint8_t on_index, uint8_t off_index) {
    this->on_index_ = on_index;
    this->off_index_ = off_index;
  }
  void start() override {
    if (auto *out = this->output_())
      out->hub()->set_strobe(true, this->on_index_, this->off_index_);
  }
  void stop() override {
    if (auto *out = this->output_())
      out->hub()->set_strobe(false, this->on_index_, this->off_index_);  // the light restores itself
  }
  void apply() override {}

 protected:
  M01NLight *output_() {
    // This effect is only offered for the m01n light platform (see light.py).
    return this->state_ == nullptr ? nullptr : static_cast<M01NLight *>(this->state_->get_output());
  }
  uint8_t on_index_{3};
  uint8_t off_index_{3};
};

}  // namespace esphome::m01n

#endif  // USE_ESP32
