# Android native/JNI lifecycle ownership hardening

Before this change the detached-thread `post_drain` callback dereferenced
the global JNI host object directly, while activity shutdown deleted that
global reference. A simultaneous native post/stop could therefore race
reference deletion. The start path also retained the global host if JNI
method lookup, app creation, or initial render failed.

`post_drain` now makes a **JNI local reference under a pthread mutex**
shared with global-host retirement, calls the host through that independently
held local reference, and releases it. Startup cleans references on all
error paths, including `axp_app_start` failures; stop clears `g_app`
before destruction and always retires `g_host`.

MainActivity now marks its session inactive before native stop, removes
pending handler tasks and fences posted drain/smoke work against a
destroyed scene. Source guards have negative mutation tests, while Android
SDK/NDK compilation and emulator smoke provide actual adapter build/run
evidence when those workflows execute.

**Limitations:** static mutations are source-policy witnesses only; they
do not establish full race freedom, hostile native process isolation, or
compiler-generated AttoLang execution. NDK/emulator steps must be inspected
separately. Independently review this change before merging.


## Android emulator activity shutdown stress

The Android emulator workflow additionally runs twelve sequential real
Activity lifecycles after Counter and Navigation smoke. A dedicated
`axp_lifecycle_stress` intent enqueues 128 Java Handler drains, stops
and clears the JNI runtime before those pending callbacks can execute,
then finishes the Activity. CI checks for a real `onDestroy` marker on
each cycle and fails on JNI fatal errors or Java fatal exceptions. This
exercises native start, JNI reference retirement, main-thread Handler
cancellation and teardown repeatedly; it is **not** a sanitizer-level
formal concurrency proof or an adversarial OS process sandbox test.
