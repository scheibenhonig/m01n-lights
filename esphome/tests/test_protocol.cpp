// Host test of the M01N protocol core against frames captured from real lamps.
//   g++ -std=c++20 -I components tests/test_protocol.cpp components/m01n/m01n_protocol.cpp -o /tmp/t && /tmp/t
#include "m01n/m01n_protocol.h"

#include <cassert>
#include <cmath>
#include <cstdio>
#include <string>
#include "m01n/beat.h"

using esphome::m01n::FrameParser;
using esphome::m01n::Protocol;

static int failures = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL %s:%d %s\n", __FILE__, __LINE__, #c); failures++; } } while (0)

static std::vector<uint8_t> hex(const std::string &s) {
  std::vector<uint8_t> v;
  for (size_t i = 0; i + 1 < s.size(); i += 2) v.push_back(uint8_t(std::stoi(s.substr(i, 2), nullptr, 16)));
  return v;
}
static std::string tohex(const std::vector<uint8_t> &v) {
  std::string s; char b[3];
  for (auto x : v) { std::snprintf(b, 3, "%02x", x); s += b; }
  return s;
}

struct Got { uint8_t cmd; std::vector<uint8_t> payload; };

static std::vector<Got> feed(FrameParser &p, const std::string &h) {
  std::vector<Got> out;
  auto d = hex(h);
  p.feed(d.data(), d.size(), [&](uint8_t c, const uint8_t *pl, size_t n) { out.push_back({c, {pl, pl + n}}); });
  return out;
}

// feeds seconds of a 60 Hz "kick" twice a second (amplitude kick) over a steady 80 Hz bed
static uint32_t play(esphome::m01n::BeatDetector &d, int seconds, double bed, double kick) {
  uint32_t before = d.beats;
  for (int i = 0; i < seconds * 16000; i++) {
    double t = i / 16000.0;
    double v = bed * std::sin(2 * M_PI * 80 * t) + (std::fmod(t, 0.5) < 0.08 ? kick * std::sin(2 * M_PI * 60 * t) : 0);
    d.feed(static_cast<int32_t>(v * 2147483647.0));
  }
  return d.beats - before;
}

static void test_beat() {
  esphome::m01n::BeatDetector d;
  CHECK(play(d, 5, 0.0002, 0) == 0);  // quiet room
  play(d, 3, 0.03, 0.06);
  uint32_t n = play(d, 10, 0.03, 0.06);  // 120 beats per minute
  CHECK(n >= 18 && n <= 22);
  play(d, 3, 0.03, 0);
  CHECK(play(d, 5, 0.03, 0) == 0);  // steady sound has no beats
}

int main() {
  test_beat();
  const uint8_t f1 = 0xF1, on = 1, off = 0, fifty = 50, strobe[3] = {1, 3, 3};
  CHECK(tohex(Protocol::frame(0x00, &f1, 1)) == "aa55000001f151");
  CHECK(tohex(Protocol::frame(0x01, &on, 1)) == "aa5501000101fc");
  CHECK(tohex(Protocol::frame(0x01, &off, 1)) == "aa55010001004b");
  CHECK(tohex(Protocol::frame(0x02, &fifty, 1)) == "aa550200013219");
  CHECK(tohex(Protocol::frame(0x03, &fifty, 1)) == "aa5503000132ae");
  CHECK(tohex(Protocol::frame(0x07, nullptr, 0)) == "aa550700007e");
  CHECK(tohex(Protocol::frame(0x08, strobe, 3)) == "aa55080003010303ac");

  FrameParser p;
  auto a = feed(p, "aa5500000e000040420f00000000000000000011");
  CHECK(a.size() == 1 && a[0].cmd == 0x00 && a[0].payload.size() == 14);
  auto b = feed(p, "aa5507000e0a0a5a0000000000020002010000fb");
  CHECK(b.size() == 1 && b[0].cmd == 0x07 && b[0].payload[2] == 90);

  // split over two notifications
  CHECK(feed(p, "aa5507000e0a0a5a00").empty());
  CHECK(feed(p, "00000000020002010000fb").size() == 1);

  // truncated frame followed by a complete one (seen on a real lamp)
  CHECK(feed(p, "aa5507000e0000").empty());
  auto c = feed(p, "aa5507000e000059000000000002000201000083");
  CHECK(c.size() == 1 && c[0].payload[2] == 89);

  // bad checksum is dropped, the parser recovers
  CHECK(feed(p, "aa5507000e0a0a5a0000000000020002010000fc").empty());
  CHECK(feed(p, "aa5501000101fc").size() == 1);

  // two frames in one notification, garbage in front
  CHECK(feed(p, "1234aa5501000101fcaa550700007e").size() == 2);

  std::printf(failures ? "%d FAILED\n" : "all protocol tests passed\n", failures);
  return failures ? 1 : 0;
}
