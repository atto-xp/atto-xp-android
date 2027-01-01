/* Host-written C stand-in for a compiled .atto guest, used only to exercise the
 * native switch. State bit 0 is the switch, bit 1 locks it. While locked the
 * guest ignores presses, so the native switch must not move on its own.
 * Nodes: 0 column, 1 row, 2 label, 3 switch, 4 theme text, 5 lock button. */
#include <stdint.h>

static const char *text_of(int64_t state, int64_t node) {
  switch (node) {
    case 2: return "Dark mode";
    case 3: return state & 1 ? "1" : "0";
    case 4: return state & 1 ? "Theme: dark" : "Theme: light";
    case 5: return state & 2 ? "Unlock" : "Lock";
    default: return "";
  }
}
int64_t axp_guest_abi_major(void) { return 1; }
int64_t axp_guest_abi_minor(void) { return 0; }
int64_t axp_guest_init(void) { return 0; }
int64_t axp_guest_update(int64_t state, int64_t action) {
  if (action == 1) return state & 2 ? state : state ^ 1;
  return action == 2 ? state ^ 2 : state;
}
int64_t axp_guest_node_count(int64_t state) { (void)state; return 6; }
int64_t axp_guest_node_kind(int64_t state, int64_t node) {
  static const int64_t kinds[] = {1, 2, 3, 5, 3, 4};
  (void)state;
  return node >= 0 && node < 6 ? kinds[node] : 0;
}
int64_t axp_guest_node_parent(int64_t state, int64_t node) {
  (void)state;
  return node == 0 ? -1 : node == 2 || node == 3 ? 1 : 0;
}
int64_t axp_guest_node_action(int64_t state, int64_t node) {
  (void)state;
  return node == 3 ? 1 : node == 5 ? 2 : 0;
}
int64_t axp_guest_node_text_len(int64_t state, int64_t node) {
  const char *text = text_of(state, node);
  int64_t len = 0;
  while (text[len]) len++;
  return len;
}
int64_t axp_guest_node_text_byte(int64_t state, int64_t node, int64_t pos) {
  return (uint8_t)text_of(state, node)[pos];
}
