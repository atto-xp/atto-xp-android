/* Host-written C stand-in for a compiled .atto guest, used only to exercise the
 * native slider. Nodes: 0 column, 1 volume text, 2 volume slider (-20..80),
 * 3 slider whose values a double can't tell apart. The guest refuses any volume
 * above 60. State is (volume + 20) + 1000 * (big value - BIG). */
#include <stdint.h>

#define BIG 9007199254740993 /* 2^53 + 1 */
enum { VOLUME_ACTION = 1000, BIG_ACTION = 2000 };

static char text[80];
static int64_t length;
static void put(const char *s) { while (*s) text[length++] = *s++; }
static void put_int(int64_t v) {
  char digits[20];
  int n = 0;
  if (v < 0) { put("-"); v = -v; }
  do digits[n++] = (char)('0' + v % 10); while ((v /= 10) != 0);
  while (n) text[length++] = digits[--n];
}
static void render(int64_t state, int64_t node) {
  const int64_t volume = state % 1000 - 20;
  length = 0;
  if (node == 1) { put("Volume: "); put_int(volume); }
  if (node == 2) { put_int(volume); put(" -20 80"); }
  if (node == 3) { put_int(BIG + state / 1000); put(" "); put_int(BIG); put(" "); put_int(BIG + 10); }
}
int64_t axp_guest_abi_major(void) { return 1; }
int64_t axp_guest_abi_minor(void) { return 0; }
int64_t axp_guest_init(void) { return 20; }
int64_t axp_guest_update(int64_t state, int64_t action) {
  if (action >= BIG_ACTION) return state % 1000 + 1000 * (action - BIG_ACTION);
  if (action - VOLUME_ACTION - 20 > 60) return state;
  return state - state % 1000 + (action - VOLUME_ACTION);
}
int64_t axp_guest_node_count(int64_t state) { (void)state; return 4; }
int64_t axp_guest_node_kind(int64_t state, int64_t node) {
  (void)state;
  return node == 0 ? 1 : node == 1 ? 3 : 6;
}
int64_t axp_guest_node_parent(int64_t state, int64_t node) { (void)state; return node == 0 ? -1 : 0; }
int64_t axp_guest_node_action(int64_t state, int64_t node) {
  (void)state;
  return node == 2 ? VOLUME_ACTION : node == 3 ? BIG_ACTION : 0;
}
int64_t axp_guest_node_text_len(int64_t state, int64_t node) { render(state, node); return length; }
int64_t axp_guest_node_text_byte(int64_t state, int64_t node, int64_t pos) {
  render(state, node);
  return (uint8_t)text[pos];
}
