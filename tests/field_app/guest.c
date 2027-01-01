/* Host-written C stand-in for a compiled .atto guest, used only to exercise the
 * native text field. Nodes, in order:
 *   column, row(field, button "Send"), text "Hi <field>!", text "len=<n> sent=<n>"
 * From three bytes on, an extra empty text comes before the row, so the row, the
 * field and everything after them are rebuilt while the user types. Enter and
 * Send do the same: count, and clear the field by raising its revision. */
#include <stdint.h>

enum { FIELD = 1000, FIELD_END = 1257, FIELD_ENTER = 1258 };
enum { COLUMN, EXTRA, ROW, INPUT, SEND, GREETING, STATUS };

static char text[80];
static int64_t length;
static void put(const char *s) { while (*s) text[length++] = *s++; }
static void put_int(int64_t v) {
  char digits[20];
  int n = 0;
  do digits[n++] = (char)('0' + v % 10); while ((v /= 10) != 0);
  while (n) text[length++] = digits[--n];
}
/* State is the byte count + 1000 * the number of times the text was sent. */
static int64_t role(int64_t state, int64_t node) {
  return node == 0 || state % 1000 >= 3 ? node : node + 1;
}
static void render(int64_t state, int64_t node) {
  length = 0;
  switch (role(state, node)) {
    case INPUT: put("Your name\n"); put_int(state / 1000); put("\n"); break;
    case SEND: put("Send"); break;
    case GREETING: put("Hi \x01!"); break; /* 1 stands for the field's text */
    case STATUS: put("len="); put_int(state % 1000); put(" sent="); put_int(state / 1000); break;
    default: break;
  }
}
int64_t axp_guest_abi_major(void) { return 1; }
int64_t axp_guest_abi_minor(void) { return 0; }
int64_t axp_guest_init(void) { return 0; }
int64_t axp_guest_update(int64_t state, int64_t action) {
  if (action == FIELD) return state - state % 1000;
  if (action > FIELD && action < FIELD_END) return state + 1;
  if (action == FIELD_ENTER) return state - state % 1000 + 1000;
  return state;
}
int64_t axp_guest_node_count(int64_t state) { return state % 1000 >= 3 ? 7 : 6; }
int64_t axp_guest_node_kind(int64_t state, int64_t node) {
  switch (role(state, node)) {
    case COLUMN: return 1;
    case ROW: return 2;
    case INPUT: return 7;
    case SEND: return 4;
    default: return 3;
  }
}
int64_t axp_guest_node_parent(int64_t state, int64_t node) {
  const int64_t r = role(state, node);
  return r == COLUMN ? -1 : r == INPUT ? node - 1 : r == SEND ? node - 2 : 0;
}
int64_t axp_guest_node_action(int64_t state, int64_t node) {
  const int64_t r = role(state, node);
  return r == INPUT ? FIELD : r == SEND ? FIELD_ENTER : 0;
}
int64_t axp_guest_node_text_len(int64_t state, int64_t node) { render(state, node); return length; }
int64_t axp_guest_node_text_byte(int64_t state, int64_t node, int64_t pos) {
  render(state, node);
  return text[pos] == 1 ? -FIELD : (uint8_t)text[pos];
}
