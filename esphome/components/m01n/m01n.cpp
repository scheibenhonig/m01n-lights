#include "m01n.h"
#include "esphome/core/log.h"

#ifdef USE_ESP32

#include <cinttypes>
#include <cmath>
#include <cstring>

namespace esphome::m01n {

static const char *const TAG = "m01n";

static const uint16_t SERVICE_UUID = 0xFFE0;
static const uint16_t CHAR_UUID = 0xFFE1;
static const char *const NAME_MARKER = "MOIN_";
/// Minimum gap between two writes to one lamp (the original app uses 8 ms between chunks).
static const uint32_t WRITE_GAP_MS = 25;

std::vector<M01NLamp *> M01NLamp::instances_;  // NOLINT

// ---------------------------------------------------------------- lamp

void M01NLamp::setup() {
  instances_.push_back(this);
  if (this->auto_discover_) {
    // one preference slot per hub, keyed by the ble_client's place in the config
    this->pref_ = global_preferences->make_preference<uint64_t>(fnv1_hash("m01n_lamp") + instances_.size(), true);
    uint64_t saved = 0;
    if (this->client_address_() == 0 && this->pref_.load(&saved) && saved != 0) {
      ESP_LOGI(TAG, "Using remembered lamp %012" PRIX64, saved);
      this->parent()->set_address(saved);
    }
  }
  this->set_connected_(false);
}

uint64_t M01NLamp::client_address_() const { return this->parent_->get_address(); }

bool M01NLamp::address_claimed_(uint64_t address) const {
  for (auto *other : instances_) {
    if (other != this && other->client_address_() == address)
      return true;
  }
  return false;
}

bool M01NLamp::parse_device(const ble_device_base::ESPBTDevice &device) {
  if (!this->auto_discover_ || this->client_address_() != 0)
    return false;
  auto ref = device.get_name();
  std::string name(ref.c_str(), ref.size());
  if (name.find(NAME_MARKER) == std::string::npos)
    return false;
  uint64_t addr = device.address_uint64();
  if (this->address_claimed_(addr))
    return false;
  ESP_LOGI(TAG, "Found %s (%012" PRIX64 "), binding it to this slot", name.c_str(), addr);
  this->parent()->set_address(addr);
  this->pref_.save(&addr);
  global_preferences->sync();
#ifdef USE_TEXT_SENSOR
  if (this->address_sensor_ != nullptr)
    this->address_sensor_->publish_state(this->parent()->address_str());
#endif
  return false;  // let the ble_client see the advertisement too
}

void M01NLamp::forget() {
  if (!this->auto_discover_) {
    ESP_LOGW(TAG, "forget() only works with auto_discover");
    return;
  }
  ESP_LOGI(TAG, "Forgetting lamp %s", this->parent()->address_str());
  uint64_t zero = 0;
  this->pref_.save(&zero);
  global_preferences->sync();
  this->parent()->disconnect();
  this->parent()->set_address(0);
#ifdef USE_TEXT_SENSOR
  if (this->address_sensor_ != nullptr)
    this->address_sensor_->publish_state("");
#endif
}

void M01NLamp::dump_config() {
  ESP_LOGCONFIG(TAG,
                "M01N lamp:\n"
                "  Address: %s\n"
                "  Auto discover: %s",
                this->client_address_() == 0 ? "(not bound yet)" : this->parent()->address_str(),
                YESNO(this->auto_discover_));
  LOG_UPDATE_INTERVAL(this);
}

void M01NLamp::set_connected_(bool connected) {
#ifdef USE_BINARY_SENSOR
  if (this->connected_sensor_ != nullptr)
    this->connected_sensor_->publish_state(connected);
#endif
#ifdef USE_TEXT_SENSOR
  if (this->address_sensor_ != nullptr && this->client_address_() != 0)
    this->address_sensor_->publish_state(this->parent()->address_str());
#endif
}

void M01NLamp::gattc_event_handler(esp_gattc_cb_event_t event, esp_gatt_if_t gattc_if,
                                   esp_ble_gattc_cb_param_t *param) {
  switch (event) {
    case ESP_GATTC_OPEN_EVT:
      if (param->open.status == ESP_GATT_OK)
        ESP_LOGI(TAG, "[%s] Connected", this->parent()->address_str());
      break;
    case ESP_GATTC_DISCONNECT_EVT:
      ESP_LOGW(TAG, "[%s] Disconnected", this->parent()->address_str());
      this->node_state = espbt::ClientState::IDLE;
      this->char_handle_ = 0;
      this->parser_.reset();
      for (auto &p : this->pending_)
        p.set = false;
      this->status_.valid = false;
      this->boost_until_ms_ = 0;
      this->strobe_requested_ = false;
      this->firmware_known_ = false;
      this->set_connected_(false);
#ifdef USE_SENSOR
      // no stale battery level while the lamp is away: Home Assistant shows "unknown"
      if (this->battery_sensor_ != nullptr)
        this->battery_sensor_->publish_state(NAN);
#endif
      break;
    case ESP_GATTC_SEARCH_CMPL_EVT: {
      auto *chr = this->parent()->get_characteristic(SERVICE_UUID, CHAR_UUID);
      if (chr == nullptr) {
        ESP_LOGE(TAG, "[%s] Service FFE0 / characteristic FFE1 not found - not an M01N lamp?",
                 this->parent()->address_str());
        break;
      }
      this->char_handle_ = chr->handle;
      auto err = this->parent()->register_for_notify(chr->handle);
      if (err != ESP_OK)
        ESP_LOGW(TAG, "[%s] register_for_notify failed: %d", this->parent()->address_str(), err);
      break;
    }
    case ESP_GATTC_REG_FOR_NOTIFY_EVT:
      if (param->reg_for_notify.handle != this->char_handle_)
        break;
      this->node_state = espbt::ClientState::ESTABLISHED;
      this->set_connected_(true);
      {
        static const uint8_t HELLO = 0xF1;
        this->queue_(SLOT_CONNECT, CMD_CONNECT, &HELLO, 1);
      }
      this->request_status();
      break;
    case ESP_GATTC_NOTIFY_EVT:
      if (param->notify.handle != this->char_handle_)
        break;
      this->parser_.feed(param->notify.value, param->notify.value_len,
                         [this](uint8_t cmd, const uint8_t *p, size_t n) { this->on_frame_(cmd, p, n); });
      break;
    default:
      break;
  }
}

void M01NLamp::on_frame_(uint8_t cmd, const uint8_t *p, size_t n) {
  ESP_LOGV(TAG, "[%s] <- cmd %02X, %u bytes: %s", this->parent()->address_str(), cmd, unsigned(n),
           format_hex_pretty(p, n).c_str());
  if (cmd == CMD_CONNECT && n >= 6) {
    uint32_t v = uint32_t(p[2]) | uint32_t(p[3]) << 8 | uint32_t(p[4]) << 16 | uint32_t(p[5]) << 24;
    char buf[24];
    snprintf(buf, sizeof(buf), "%u.%u.%u", unsigned(v / 1000000), unsigned((v / 1000) % 1000), unsigned(v % 1000));
    ESP_LOGI(TAG, "[%s] Firmware %s", this->parent()->address_str(), buf);
    this->firmware_known_ = true;
#ifdef USE_TEXT_SENSOR
    if (this->firmware_sensor_ != nullptr)
      this->firmware_sensor_->publish_state(buf);
#endif
    return;
  }
  if (cmd != CMD_STATUS || n < 13)
    return;
  LampStatus s;
  s.warm = p[0];
  s.cool = p[1];
  s.battery = p[2];
  s.light_on = p[3] != 0;
  s.strobe_active = p[6] != 0;
  s.strobe_on_index = p[7];
  s.strobe_off_index = p[8];
  s.charging = p[12] != 0;
  s.morse_active = p[5] != 0;
  s.triple_click = p[9];
  s.idle_timeout = p[10];
  s.morse_loop = p[11] != 0;
  s.boost = n >= 14 ? int8_t(p[13] != 0) : int8_t(-1);
  s.valid = true;
  this->status_ = s;
  ESP_LOGD(TAG, "[%s] warm=%u cool=%u on=%d strobe=%d battery=%u%% charging=%d", this->parent()->address_str(), s.warm,
           s.cool, s.light_on, s.strobe_active, s.battery, s.charging);
#ifdef USE_SENSOR
  if (this->battery_sensor_ != nullptr &&
      (!this->battery_sensor_->has_state() || this->battery_sensor_->get_state() != s.battery))
    this->battery_sensor_->publish_state(s.battery);
#endif
#ifdef USE_BINARY_SENSOR
  if (this->charging_sensor_ != nullptr)
    this->charging_sensor_->publish_state(s.charging);
  if (this->strobe_sensor_ != nullptr)
    this->strobe_sensor_->publish_state(s.strobe_active);
  if (this->boost_sensor_ != nullptr && s.boost >= 0)
    this->boost_sensor_->publish_state(s.boost == 1);
#endif
#ifdef USE_SENSOR
  if (this->auto_off_sensor_ != nullptr &&
      (!this->auto_off_sensor_->has_state() || this->auto_off_sensor_->get_state() != s.idle_timeout))
    this->auto_off_sensor_->publish_state(s.idle_timeout);
#endif
#ifdef USE_TEXT_SENSOR
  if (this->triple_click_sensor_ != nullptr) {
    const char *mode = s.triple_click == 0 ? "Morse" : s.triple_click == 1 ? "Strobe" : "Unknown";
    if (!this->triple_click_sensor_->has_state() || this->triple_click_sensor_->get_state() != mode)
      this->triple_click_sensor_->publish_state(mode);
  }
#endif
  for (auto &cb : this->status_callbacks_)
    cb(s);
}

void M01NLamp::queue_(Slot slot, uint8_t cmd, const uint8_t *payload, uint8_t len) {
  auto &p = this->pending_[slot];
  p.set = true;
  p.cmd = cmd;
  p.len = len;
  if (len > 0)
    std::memcpy(p.payload, payload, len);
  if (slot != SLOT_STATUS && slot != SLOT_CONNECT)
    this->last_command_ms_ = millis();
}

void M01NLamp::loop() {
  if (this->boost_until_ms_ != 0 && int32_t(millis() - this->boost_until_ms_) >= 0) {
    ESP_LOGI(TAG, "[%s] Super brightness time is up", this->parent()->address_str());
    this->set_boost(false, 0);
  }
  if (!this->is_ready() || this->char_handle_ == 0)
    return;
  uint32_t now = millis();
  if (now - this->last_write_ms_ < WRITE_GAP_MS)
    return;
  for (auto &p : this->pending_) {
    if (!p.set)
      continue;
    p.set = false;
    auto f = Protocol::frame(p.cmd, p.payload, p.len);
    ESP_LOGV(TAG, "[%s] -> %s", this->parent()->address_str(), format_hex_pretty(f).c_str());
    auto err = esp_ble_gattc_write_char(this->parent()->get_gattc_if(), this->parent()->get_conn_id(),
                                        this->char_handle_, f.size(), f.data(), ESP_GATT_WRITE_TYPE_NO_RSP,
                                        ESP_GATT_AUTH_REQ_NONE);
    if (err != ESP_OK)
      ESP_LOGW(TAG, "[%s] write failed: %d", this->parent()->address_str(), err);
    this->last_write_ms_ = now;
    return;  // one frame per gap
  }
}

void M01NLamp::update() {
  if (!this->is_ready())
    return;
  if (!this->firmware_known_) {  // the handshake reply carries the version; ask again if it got lost
    static const uint8_t HELLO = 0xF1;
    this->queue_(SLOT_CONNECT, CMD_CONNECT, &HELLO, 1);
  }
  this->request_status();
}

void M01NLamp::set_power(bool on) {
  uint8_t v = on ? 1 : 0;
  this->queue_(SLOT_POWER, CMD_POWER, &v, 1);
}

void M01NLamp::set_levels(uint8_t warm, uint8_t cool) {
  warm = std::min<uint8_t>(warm, 100);
  cool = std::min<uint8_t>(cool, 100);
  this->queue_(SLOT_WARM, CMD_WARM, &warm, 1);
  this->queue_(SLOT_COOL, CMD_COOL, &cool, 1);
}

void M01NLamp::set_boost(bool on, uint32_t seconds) {
  if (on) {
    static const uint8_t ONE = 1;
    this->queue_(SLOT_OVERHEAT, CMD_OVERHEAT, &ONE, 1);  // protection on, always
    this->boost_until_ms_ = std::max<uint32_t>(millis() + seconds * 1000u, 1);
  } else {
    this->boost_until_ms_ = 0;
  }
  uint8_t v = on ? 1 : 0;
  this->queue_(SLOT_BOOST, CMD_BOOST, &v, 1);
  // like the original app: send the levels again; only while the light is on (levels switch it on)
  if (this->status_.valid && this->status_.light_on)
    this->set_levels(this->status_.warm, this->status_.cool);
  this->request_status();  // the switch follows status byte 13 right away
  ESP_LOGI(TAG, "[%s] Super brightness %s", this->parent()->address_str(), on ? "on" : "off");
}

uint32_t M01NLamp::boost_left_s() const {
  if (this->boost_until_ms_ == 0)
    return 0;
  int32_t left = int32_t(this->boost_until_ms_ - millis());
  return left > 0 ? uint32_t(left) / 1000u : 0;
}

void M01NLamp::set_triple_click(uint8_t mode) { this->queue_(SLOT_TRIPLE_CLICK, CMD_TRIPLE_CLICK, &mode, 1); }

void M01NLamp::set_auto_off(uint8_t minutes) {
  minutes = std::max<uint8_t>(1, std::min<uint8_t>(minutes, 100));  // the original app never sends 0
  this->queue_(SLOT_AUTO_OFF, CMD_AUTO_OFF, &minutes, 1);
}

void M01NLamp::set_morse_loop(bool loop) {
  uint8_t v = loop ? 1 : 0;
  this->queue_(SLOT_MORSE_LOOP, CMD_MORSE_LOOP, &v, 1);
}

void M01NLamp::set_strobe(bool on, uint8_t on_index, uint8_t off_index) {
  bool was = this->strobe_requested_;
  this->strobe_requested_ = on;
  uint8_t p[3] = {uint8_t(on ? 1 : 0), std::min<uint8_t>(on_index, 7), std::min<uint8_t>(off_index, 7)};
  this->queue_(SLOT_STROBE, CMD_STROBE, p, 3);
  if (was && !on)
    for (auto &cb : this->strobe_stopped_callbacks_)
      cb();  // the lamp goes dark when its strobe stops; the light restores itself
}

}  // namespace esphome::m01n

#endif  // USE_ESP32
