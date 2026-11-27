#pragma once

#include "m01n.h"
#include "esphome/components/button/button.h"

#ifdef USE_ESP32

namespace esphome::m01n {

/// Unbinds an auto-discovered lamp; the slot then takes the next unclaimed lamp it sees.
class M01NForgetButton : public button::Button {
 public:
  void set_hub(M01NLamp *hub) { this->hub_ = hub; }

 protected:
  void press_action() override { this->hub_->forget(); }
  M01NLamp *hub_{nullptr};
};

}  // namespace esphome::m01n

#endif
