# Android null-main-Looper UI-thread authority

`Looper.myLooper() == Looper.getMainLooper()` returns **true** when both
nullable values are null. Before a main Looper is available, that would admit
`register` and other host actions from a thread with no actual main UI Looper.

The production Kotlin gate now requires a **non-null** main Looper and exact
object identity with the current thread's Looper. An uninitialized main Looper
fails closed.

A new isolated host test compiles the real `AttoXPSceneGate.kt` with an
*adversarial, test-only fake* that allows both null values. It proves
registration/commit are rejected before main creation, success on a configured
main thread, and refusal from a separate worker. The negative mutation
recompiles the copied real Kotlin gate with the previous nullable equality
and requires a named counterexample and exit 93.

**Evidence:** Kotlin host gate + fake Looper ONLY, not Android SDK real Looper,
emulator View execution, production JNI, or a compiler-generated `.atto`
guest. Existing host permission CI and emulator workflows remain separate.
The new workflow checks immutable PR head/tree, attempt, and toolchain identity.
No files overlap Android PR #5.
