#pragma once

#include "m01n.h"
#include "esphome/core/preferences.h"
#ifdef USE_SWITCH
#include "esphome/components/switch/switch.h"
#endif
#ifdef USE_NUMBER
#include "esphome/components/number/number.h"
#endif
#ifdef USE_SELECT
#include "esphome/components/select/select.h"
#endif

#ifdef USE_ESP32

#include <cmath>

namespace esphome::m01n {

/// Strobe speeds for the strobe slider, slow to fast: {flash index, dark index}.
/// Times by index: 1/100 s, 1/20 s, 1/10 s, 1/2 s, 1 s, 2 s, 3 s, 4 s.
static const uint8_t STROBE_STEPS[10][2] = {
    {4, 7},  // 1:  1 s on, 4 s off
    {4, 5},  // 2:  1 s / 2 s
    {4, 4},  // 3:  1 s / 1 s
    {3, 4},  // 4:  1/2 s / 1 s
    {3, 3},  // 5:  1/2 s / 1/2 s
    {2, 3},  // 6:  1/10 s / 1/2 s
    {2, 2},  // 7:  1/10 s / 1/10 s
    {1, 2},  // 8:  1/20 s / 1/10 s
    {1, 1},  // 9:  1/20 s / 1/20 s
    {0, 1},  // 10: 1/100 s / 1/20 s
};

#ifdef USE_NUMBER
/// Strobe as its own slider per lamp, like a DMX fixture's strobe channel: 0 = off, 1..10 = slow..fast.
class M01NStrobeNumber : public number::Number, public Component {
 public:
  void set_hub(M01NLamp *hub) { this->hub_ = hub; }
  void setup() override {
    this->hub_->add_on_status_callback([this](const LampStatus &s) {
      float v = 0;
      if (s.strobe_active) {
        // a strobe started elsewhere (effect, lamp button) with times not on the slider: keep a non-zero value
        v = this->has_state() && this->state > 0 ? this->state : 5;
        for (int i = 0; i < 10; i++)
          if (STROBE_STEPS[i][0] == s.strobe_on_index && STROBE_STEPS[i][1] == s.strobe_off_index)
            v = i + 1;
      }
      if (!this->has_state() || this->state != v)
        this->publish_state(v);
    });
  }

 protected:
  void control(float value) override {
    int step = int(std::lround(value));
    if (step <= 0) {
      this->hub_->set_strobe(false, 3, 3);
      this->publish_state(0);
      return;
    }
    step = std::min(step, 10);
    this->hub_->set_strobe(true, STROBE_STEPS[step - 1][0], STROBE_STEPS[step - 1][1]);
    this->publish_state(step);
  }
  M01NLamp *hub_{nullptr};
};

/// How long super brightness stays on (seconds); remembered across restarts.
class M01NBoostTimeNumber : public number::Number, public Component {
 public:
  void setup() override {
    float v = 60;
    this->pref_ = this->make_entity_preference<float>();
    this->pref_.load(&v);
    this->publish_state(v);
  }
  uint32_t seconds() const { return this->has_state() ? uint32_t(this->state) : 60; }

 protected:
  void control(float value) override {
    this->pref_.save(&value);
    this->publish_state(value);
  }
  ESPPreferenceObject pref_;
};

/// Auto-off after this many minutes without a connection (command 0B, 1..100 min).
class M01NAutoOffNumber : public number::Number, public Component {
 public:
  void set_hub(M01NLamp *hub) { this->hub_ = hub; }
  void setup() override {
    this->hub_->add_on_status_callback([this](const LampStatus &s) {
      if (s.idle_timeout >= 1 && (!this->has_state() || this->state != s.idle_timeout))
        this->publish_state(s.idle_timeout);
    });
  }

 protected:
  void control(float value) override {
    this->hub_->set_auto_off(uint8_t(std::lround(value)));
    this->hub_->request_status();
  }
  M01NLamp *hub_{nullptr};
};
#endif  // USE_NUMBER

#ifdef USE_SWITCH
/// Super brightness on/off; switches itself off after the time set in the boost time number.
class M01NBoostSwitch : public switch_::Switch, public PollingComponent {
 public:
  M01NBoostSwitch() : PollingComponent(1000) {}
  void set_hub(M01NLamp *hub) { this->hub_ = hub; }
#ifdef USE_NUMBER
  void set_time(M01NBoostTimeNumber *t) { this->time_ = t; }
#endif
  void update() override {
    bool on = this->hub_->is_ready() && this->hub_->boost_active();
    if (on != this->state || !this->published_) {
      this->publish_state(on);
      this->published_ = true;
    }
  }

 protected:
  void write_state(bool state) override {
    uint32_t s = 60;
#ifdef USE_NUMBER
    if (this->time_ != nullptr)
      s = this->time_->seconds();
#endif
    this->hub_->set_boost(state, s);
    this->publish_state(state);
  }
  M01NLamp *hub_{nullptr};
  bool published_{false};
#ifdef USE_NUMBER
  M01NBoostTimeNumber *time_{nullptr};
#endif
};
#endif  // USE_SWITCH

#ifdef USE_SELECT
/// A two-way lamp setting shown as a select:
/// triple-click function (command 0A, status byte 9: 0 Morse, else strobe) or
/// Morse repetition (command 0C, status byte 11: 0 once, 1 loop).
class M01NSettingSelect : public select::Select, public Component {
 public:
  enum Kind : uint8_t { TRIPLE_CLICK, MORSE_LOOP };
  void set_hub(M01NLamp *hub) { this->hub_ = hub; }
  void set_kind(Kind kind) { this->kind_ = kind; }
  void setup() override {
    this->hub_->add_on_status_callback([this](const LampStatus &s) {
      size_t idx = this->kind_ == TRIPLE_CLICK ? (s.triple_click != 0 ? 1 : 0) : (s.morse_loop ? 1 : 0);
      auto cur = this->active_index();
      if (!cur.has_value() || *cur != idx)
        this->publish_state(idx);
    });
  }

 protected:
  void control(size_t index) override {
    if (this->kind_ == TRIPLE_CLICK)
      this->hub_->set_triple_click(uint8_t(index));
    else
      this->hub_->set_morse_loop(index == 1);
    this->hub_->request_status();
  }
  M01NLamp *hub_{nullptr};
  Kind kind_{TRIPLE_CLICK};
};
#endif  // USE_SELECT

}  // namespace esphome::m01n

#endif  // USE_ESP32
