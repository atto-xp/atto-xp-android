# AttoXP Android

Kotlin/Android Views and JNI bridge for compiled AttoLang guest code.

**Status:** M0 seed; not a working platform or verified compiler-backed guest.

## Scope

Main Looper-only view mutations, lifecycle rotation/resume, JNI local/global reference safety, capability and permission revocation.

## First AttoLang source

`src/android_admission.atto` — Pure admission predicates for view mutation, permissions and JNI reference lifetime.

## First acceptance milestone

Implement instrumented JNI and Android Views tests with emulator and physical-device receipts; exercise permission revocation during queueing.

## Project conventions

- Language: **AttoLang**, source extension `.atto`. Legacy `.ores` and older repository naming remain compatibility concerns outside this seed.
- Current status: **M0 SOURCE-ONLY / NOT IMPLEMENTED**. Source predicates are reference oracles, not native enforcement, a compiler pass or working UI framework.
- Every native mutation must execute on the platform UI thread, after fresh lifecycle/ownership and relevant permission checks. Messages carry serializable values only, never native views or functions.
- Evidence classes are separate: source/host reference, ABI link, compiler-produced guest, simulator/emulator, and physical device. Zero-step CI is `NOT_EXECUTED`.

## Tracking and dependencies

See [M0 security and evidence gates](https://github.com/ores-truffle-oreslang/oreslang-platform-conformance/issues/329) and its [draft conformance contract](https://github.com/ores-truffle-oreslang/oreslang-platform-conformance/pull/330). Native and compiler work depends on existing AttoLang LLVM, Java/GraalVM, Wasm, .NET and Forge repositories; this repository does not fork a compiler. Cross-organization copying of private code is not authorized merely by linking these resources.
