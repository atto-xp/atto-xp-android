# Android JNI node-ID and view-table admission

## Finding and fix

The native JNI bridge supplies integer node IDs to `MainActivity`.
Previously `createNode`, `setText` and `removeNode` indexed
`views[id]` or `views[parent]` without their own bounds checks. The C
wire validator may reject invalid source operations, but this adapter
boundary must be safe independently of upstream validation.

The old `createNode` also stored its newly constructed view into
`views[id]` **before** verifying that the parent was an admissible
`LinearLayout`. A failed parent check could therefore leave an
unattached but globally visible node.

- `AttoXPNodeAdmission` is an Android-free Kotlin predicate that admits
  node IDs 1..MAX_NODES and parent IDs 0..MAX_NODES, rejects self-parenting,
  duplicates, negatives and oversized integers. Index zero is reserved.
- `MainActivity.createNode` checks numeric bounds, identity and the
  existing parent widget **before** allocating a new Android View.
- `views[id] = view` occurs only after successful native view attachment.
- `setText` and `removeNode` reject invalid IDs before indexing.
- The native `MainActivity` source guard has negative mutations for
  missing admission, partial node-table publication and missing per-method
  index fences.

## Host validation

```sh
kotlinc app/src/main/java/org/attoxp/android/AttoXPNodeAdmission.kt \
  tests/AttoXPNodeAdmissionHostTest.kt -include-runtime -d /tmp/axp-node.jar
java -jar /tmp/axp-node.jar
python3 tests/android_node_adapter_source_test.py
```

The Kotlin executable covers **35,378 combinations** of ID, parent and
existing-node identity, plus extreme integer and reserved-only tables.
The workflow binds the full PR head and runs this actual Kotlin source.
The source mutations are separate, lower-value source-shape controls.

## Limitations and gates

The Kotlin host checks do not prove JNI execution, Android SDK/NDK
linking, emulator lifecycle, native graphics behavior, official compiled
`.atto` guest or full UI batch atomicity. The existing Android emulator
smoke and native JNI lifecycle tests remain mandatory and must execute
against the **same exact SHA/tree**. GitHub jobs without runner
assignment and nonzero steps are `NOT_EXECUTED`, never PASS.

This patch is stacked on JNI lifetime PR #7. Merge/retarget only with
independent review and the parent branch reconciled. No private compiler
source copying or security-gate bypass is authorized.
