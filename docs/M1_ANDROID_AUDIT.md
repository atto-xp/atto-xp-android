# M1 Android admission scaffold

The Kotlin `AttoXPSceneGate` is intentionally tied to Android's main Looper.
It tracks scene identity, actor owner and generation and rejects invalid
thread, stale scene, permission/manifest grant, batch sizes and revisions.
Closed scene identities cannot be reused.

It does **not** create Android Views, store JNI references, or dispatch guest
callbacks. The `render` method returns `UNSUPPORTED_RENDERER`; successful
preflight is a source-level admission predicate only. Before a real mutation,
recheck after all asynchronous work and OS permission prompts. JNI local
references must remain within their attached frame; global references require
explicit pin/retirement accounting.

No Gradle build, SDK test, emulator test, device receipt or compiler-produced
`.atto` guest proof is claimed by these source files.
