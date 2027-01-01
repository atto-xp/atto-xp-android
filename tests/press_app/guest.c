/* Host-written C stand-in for a compiled .atto guest: a text field next to a button
 * that leaves the field alone. Nodes, in order:
 *   column, field, button "Count", text "Hi <field>!", text "pressed=<n>" */
#include <stdint.h>

enum { FIELD = 1000, COUNT = 1 };
static const char *const TEXT[] = {"", "Your name\n0\n", "Count", "Hi \x01!", "pressed=0"};

static int64_t length(const char *s) { int64_t n = 0; while (s[n]) ++n; return n; }
int64_t axp_guest_abi_major(void) { return 1; }
int64_t axp_guest_abi_minor(void) { return 0; }
int64_t axp_guest_init(void) { return 0; }
int64_t axp_guest_update(int64_t state, int64_t action) { return action == COUNT ? (state + 1) % 10 : state; }
int64_t axp_guest_node_count(int64_t state) { (void)state; return 5; }
int64_t axp_guest_node_kind(int64_t state, int64_t node) {
  (void)state;
  return node == 0 ? 1 : node == 1 ? 7 : node == 2 ? 4 : 3;
}
int64_t axp_guest_node_parent(int64_t state, int64_t node) { (void)state; return node == 0 ? -1 : 0; }
int64_t axp_guest_node_action(int64_t state, int64_t node) {
  (void)state;
  return node == 1 ? FIELD : node == 2 ? COUNT : 0;
}
int64_t axp_guest_node_text_len(int64_t state, int64_t node) { (void)state; return length(TEXT[node]); }
int64_t axp_guest_node_text_byte(int64_t state, int64_t node, int64_t pos) {
  const uint8_t byte = (uint8_t)TEXT[node][pos];
  if (byte == 1) return -FIELD;
  return node == 4 && byte == '0' ? '0' + state : byte;
}
