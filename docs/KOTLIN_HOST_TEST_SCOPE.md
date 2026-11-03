# Kotlin JVM host compilation

`tests/android/os/Looper.kt` is a deliberately obvious, test-only fake for
`android.os.Looper`. The CI job compiles the **actual Kotlin gate source**
against that fake and runs admission negatives. This is stronger than testing
a JavaScript reimplementation, but it is **not** Android SDK compilation,
JNI linking, instrumented emulator execution or real Android View mutation.
No fake Looper file belongs in any production artifact.

Production must replace the fake with the real Android SDK and verify
thread identity, lifecycle, JNI reference lifetime and permissions on
emulator and physical device before claiming Android support.
