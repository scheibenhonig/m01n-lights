#pragma once

#include "esphome/core/component.h"
#include "esphome/core/helpers.h"
#include "esphome/core/preferences.h"
#include "esphome/components/ble_client/ble_client.h"
#include "esphome/components/esp32_ble_tracker/esp32_ble_tracker.h"
#ifdef USE_SENSOR
#include "esphome/components/sensor/sensor.h"
#endif
#ifdef USE_BINARY_SENSOR
#include "esphome/components/binary_sensor/binary_sensor.h"
#endif
#ifdef USE_TEXT_SENSOR
#include "esphome/components/text_sensor/text_sensor.h"
#endif

#ifdef USE_ESP32

#include <array>
#include <functional>
#include <vector>

#include "m01n_protocol.h"

namespace esphome::m01n {

namespace espbt = esphome::esp32_ble_tracker;

/// Lamp state from the status frame (cmd 07). See docs/PROTOCOL.md.
struct LampStatus {
  uint8_t warm{0};
  uint8_t cool{0};
  uint8_t battery{0};
  bool light_on{false};
  bool strobe_active{false};
  uint8_t strobe_on_index{0};
  uint8_t strobe_off_index{0};
  bool charging{false};
  bool morse_active{false};
  uint8_t triple_click{0};   // 0 Morse, 1 strobe
  uint8_t idle_timeout{0};   // auto-off after this many minutes without a connection (1..100)
  bool morse_loop{false};
  int8_t boost{-1};          // -1: not reported (older firmware)
  bool valid{false};
};

/**
 * One M01N / Mirfak lamp, connected through an ESPHome ble_client.
 *
 * With auto_discover, a ble_client configured with mac_address 00:00:00:00:00:00 is bound
 * to the first M01N lamp seen that no other m01n hub has claimed; the binding is stored in flash.
 */
class M01NLamp : public PollingComponent,
                 public ble_client::BLEClientNode,
                 public ble_device_base::ESPBTDeviceListener {
 public:
  void setup() override;
  void loop() override;
  void update() override;
  void dump_config() override;
  float get_setup_priority() const override { return setup_priority::AFTER_BLUETOOTH; }

  void gattc_event_handler(esp_gattc_cb_event_t event, esp_gatt_if_t gattc_if,
                           esp_ble_gattc_cb_param_t *param) override;
  bool parse_device(const ble_device_base::ESPBTDevice &device) override;

  void set_auto_discover(bool v) { this->auto_discover_ = v; }

#ifdef USE_SENSOR
  void set_battery_sensor(sensor::Sensor *s) { this->battery_sensor_ = s; }
  void set_auto_off_sensor(sensor::Sensor *s) { this->auto_off_sensor_ = s; }
#endif
#ifdef USE_BINARY_SENSOR
  void set_charging_sensor(binary_sensor::BinarySensor *s) { this->charging_sensor_ = s; }
  void set_connected_sensor(binary_sensor::BinarySensor *s) { this->connected_sensor_ = s; }
  void set_strobe_sensor(binary_sensor::BinarySensor *s) { this->strobe_sensor_ = s; }
  void set_boost_sensor(binary_sensor::BinarySensor *s) { this->boost_sensor_ = s; }
#endif
#ifdef USE_TEXT_SENSOR
  void set_firmware_sensor(text_sensor::TextSensor *s) { this->firmware_sensor_ = s; }
  void set_address_sensor(text_sensor::TextSensor *s) { this->address_sensor_ = s; }
  void set_triple_click_sensor(text_sensor::TextSensor *s) { this->triple_click_sensor_ = s; }
#endif

  // ---- control ----
  void set_power(bool on);
  /// warm / cool in percent (0..100). Non-zero levels also switch the lamp on.
  void set_levels(uint8_t warm, uint8_t cool);
  void set_strobe(bool on, uint8_t on_index, uint8_t off_index);
  /// Super brightness ("super bright mode", command 11) for [seconds], then off again.
  /// The overheat protection is switched on first; it is never switched off by this component.
  void set_boost(bool on, uint32_t seconds);
  /// Triple-click function: 0 Morse, 1 strobe (command 0A).
  void set_triple_click(uint8_t mode);
  /// Auto-off after [minutes] (1..100) without a connection (command 0B).
  void set_auto_off(uint8_t minutes);
  /// Morse: play once (false) or in a loop (true) (command 0C).
  void set_morse_loop(bool loop);
  bool boost_active() const { return this->boost_until_ms_ != 0 || this->status_.boost == 1; }
  /// Seconds the app-side boost timer still runs (0 when off).
  uint32_t boost_left_s() const;
  void add_on_strobe_stopped_callback(std::function<void()> &&cb) { this->strobe_stopped_callbacks_.push_back(std::move(cb)); }
  void request_status() { this->queue_(SLOT_STATUS, CMD_STATUS, nullptr, 0); }
  /// Unbind an auto-discovered lamp so the next unclaimed lamp can be found.
  void forget();

  bool is_ready() const { return this->node_state == espbt::ClientState::ESTABLISHED; }
  const LampStatus &status() const { return this->status_; }
  bool strobe_requested() const { return this->strobe_requested_; }
  uint32_t last_command_ms() const { return this->last_command_ms_; }
  /// Called with every new status frame.
  void add_on_status_callback(std::function<void(const LampStatus &)> &&cb) {
    this->status_callbacks_.push_back(std::move(cb));
  }

  static constexpr uint8_t CMD_CONNECT = 0x00;
  static constexpr uint8_t CMD_POWER = 0x01;
  static constexpr uint8_t CMD_WARM = 0x02;
  static constexpr uint8_t CMD_COOL = 0x03;
  static constexpr uint8_t CMD_STATUS = 0x07;
  static constexpr uint8_t CMD_STROBE = 0x08;
  static constexpr uint8_t CMD_TRIPLE_CLICK = 0x0A;
  static constexpr uint8_t CMD_AUTO_OFF = 0x0B;
  static constexpr uint8_t CMD_MORSE_LOOP = 0x0C;
  static constexpr uint8_t CMD_OVERHEAT = 0x0E;
  static constexpr uint8_t CMD_BOOST = 0x11;

 protected:
  // Sent in this order. Strobe comes before power: switching the strobe off leaves the light off.
  enum Slot : uint8_t {
    SLOT_CONNECT, SLOT_STROBE, SLOT_OVERHEAT, SLOT_BOOST, SLOT_POWER, SLOT_WARM, SLOT_COOL,
    SLOT_TRIPLE_CLICK, SLOT_MORSE_LOOP, SLOT_AUTO_OFF, SLOT_STATUS, SLOT_COUNT
  };
  struct Pending {
    bool set{false};
    uint8_t cmd{0};
    uint8_t len{0};
    uint8_t payload[3]{};
  };

  void queue_(Slot slot, uint8_t cmd, const uint8_t *payload, uint8_t len);
  void on_frame_(uint8_t cmd, const uint8_t *payload, size_t len);
  void set_connected_(bool connected);
  bool address_claimed_(uint64_t address) const;
  uint64_t client_address_() const;

  static std::vector<M01NLamp *> instances_;

  bool auto_discover_{true};
  ESPPreferenceObject pref_;
  uint16_t char_handle_{0};
  FrameParser parser_;
  std::array<Pending, SLOT_COUNT> pending_{};
  uint32_t last_write_ms_{0};
  uint32_t last_command_ms_{0};
  LampStatus status_;
  bool strobe_requested_{false};
  bool firmware_known_{false};
  uint32_t boost_until_ms_{0};
  std::vector<std::function<void()>> strobe_stopped_callbacks_;
  std::vector<std::function<void(const LampStatus &)>> status_callbacks_;

#ifdef USE_SENSOR
  sensor::Sensor *battery_sensor_{nullptr};
  sensor::Sensor *auto_off_sensor_{nullptr};
#endif
#ifdef USE_BINARY_SENSOR
  binary_sensor::BinarySensor *charging_sensor_{nullptr};
  binary_sensor::BinarySensor *connected_sensor_{nullptr};
  binary_sensor::BinarySensor *strobe_sensor_{nullptr};
  binary_sensor::BinarySensor *boost_sensor_{nullptr};
#endif
#ifdef USE_TEXT_SENSOR
  text_sensor::TextSensor *firmware_sensor_{nullptr};
  text_sensor::TextSensor *address_sensor_{nullptr};
  text_sensor::TextSensor *triple_click_sensor_{nullptr};
#endif
};

}  // namespace esphome::m01n

#endif  // USE_ESP32
