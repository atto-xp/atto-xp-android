# Android actor-to-UI admission seam

`native/AttoXPUIIntentIngress.kt` defines a scalar-only transport and a trusted host wrapper over the existing `AttoXPSceneGate`. It checks the real main Looper before invoking a trusted fresh-access provider, then applies ownership, scene generation, revision, operation quota and revocation checks synchronously through the gate. A guest may not send Android Views, Runnable closures or JNI pointers through an actor mailbox.

The JVM test uses a **fake Looper**, not Android SDK or emulator. The production JNI/Android Views adapter is intentionally unchanged. It already has a native event loop; integrating background Atto actors requires compiler lowering, bounded queues, cancellation, and re-admission immediately before native commit. See atto-lang/atto-platform.mobile#3 and atto-xp/atto-xp-ios#16.
