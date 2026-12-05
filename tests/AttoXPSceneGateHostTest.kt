import org.attoxp.android.AttoXPDecision
import org.attoxp.android.AttoXPSceneGate

// JVM host policy checks compiled against test-only fake android.os.Looper.
fun main() {
    val revisionGate = AttoXPSceneGate()
    check(revisionGate.closeAtRevision(1,88,3,4,0,true) ==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(revisionGate.register(1,88,3,4))
    check(revisionGate.closeAtRevision(1,88,99,4,0,true) ==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(revisionGate.closeAtRevision(1,88,3,9,0,true) ==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(revisionGate.closeAtRevision(1,88,3,4,0,false) ==
          AttoXPDecision.PERMISSION_DENIED)
    check(revisionGate.closeAtRevision(1,88,3,4,1,true) ==
          AttoXPDecision.REVISION)
    check(revisionGate.closeAtRevision(1,88,3,4,0,true) ==
          AttoXPDecision.COMMITTED)
    check(revisionGate.closeAtRevision(1,88,3,4,0,true) ==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(revisionGate.admitEvent(1,88,3,4,0,true) == AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(!revisionGate.register(1,88,3,5))

    val gate = AttoXPSceneGate()
    gate.close(1,999,3,4,true)
    check(gate.register(1, 999, 3, 4)) // unknown close cannot reserve identity
    gate.close(1,999,3,4,true)
    check(!gate.register(1, 999, 3, 5))
    check(gate.register(1, 2, 3, 4))
    check(gate.close(1,2,99,4,true)==AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(gate.close(1,2,3,4,false)==AttoXPDecision.PERMISSION_DENIED)
    check(gate.preflight(1,2,3,4,0,5,1,true,true,true)==AttoXPDecision.PREFLIGHT_ONLY)
    check(!gate.register(1, 2, 3, 4))
    fun admit(os: Boolean = true, entitlement: Boolean = true,
              actor: Boolean = true, gen: Long = 4L): AttoXPDecision =
        gate.preflight(1, 2, 3, gen, 0, 32, 1, os, entitlement, actor)
    check(admit() == AttoXPDecision.PREFLIGHT_ONLY)
    check(admit(os = false) == AttoXPDecision.PERMISSION_DENIED)
    check(admit(entitlement = false) == AttoXPDecision.PERMISSION_DENIED)
    check(admit(actor = false) == AttoXPDecision.PERMISSION_DENIED)
    check(admit(gen = 5) == AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(gate.preflight(1,2,3,4,99,32,1,true,true,true) ==
          AttoXPDecision.REVISION)
    check(gate.preflight(1,2,3,4,0,65537,1,true,true,true) ==
          AttoXPDecision.QUOTA)
    check(gate.render(byteArrayOf(1)) == AttoXPDecision.UNSUPPORTED_RENDERER)
    var otherThreadResult = AttoXPDecision.PREFLIGHT_ONLY
    val worker = Thread {
      otherThreadResult = admit()
    }
    worker.start()
    worker.join()
    check(otherThreadResult == AttoXPDecision.WRONG_UI_THREAD)

    check(gate.admitEvent(1,2,3,4,0,true) == AttoXPDecision.PREFLIGHT_ONLY)
    check(gate.admitEvent(9,2,3,4,0,true) == AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(gate.admitEvent(1,99,3,4,0,true) == AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(gate.admitEvent(1,2,99,4,0,true) == AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(gate.admitEvent(1,2,3,9,0,true) == AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(gate.admitEvent(1,2,3,4,0,false) == AttoXPDecision.PERMISSION_DENIED)
    check(gate.admitEvent(1,2,3,4,1,true) == AttoXPDecision.REVISION)
    val eventWorker = Thread { otherThreadResult = gate.admitEvent(1,2,3,4,0,true) }
    eventWorker.start()
    eventWorker.join()
    check(otherThreadResult == AttoXPDecision.WRONG_UI_THREAD)

    var changes=0
    check(gate.commitTrusted(1,2,3,4,0,5,1,true,true,true) {
        check(gate.admitEvent(1,2,3,4,0,true) == AttoXPDecision.REENTRANT)
        changes++; true
    } == AttoXPDecision.COMMITTED)
    check(changes==1)
    check(gate.admitEvent(1,2,3,4,0,true) == AttoXPDecision.REVISION)
    check(gate.admitEvent(1,2,3,4,1,true) == AttoXPDecision.PREFLIGHT_ONLY)
    check(gate.preflight(1,2,3,4,0,5,1,true,true,true)==AttoXPDecision.REVISION)
    check(gate.commitTrusted(1,2,3,4,1,5,1,false,true,true) {
        changes++; true
    } == AttoXPDecision.PERMISSION_DENIED)
    check(changes==1)
    check(gate.commitTrusted(1,2,3,4,1,5,1,true,true,true) {
        gate.commitTrusted(1,2,3,4,1,5,1,true,true,true) { true } ==
            AttoXPDecision.REENTRANT
    } == AttoXPDecision.COMMITTED)
    check(gate.commitTrusted(1,2,3,4,2,5,1,true,true,true) {
        throw IllegalStateException("native view failed")
    } == AttoXPDecision.QUARANTINED)
    check(gate.preflight(1,2,3,4,2,5,1,true,true,true) ==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    gate.close(1,2,3,4,true)
    check(admit() == AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(gate.admitEvent(1,2,3,4,2,true) == AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(!gate.register(1,2,3,6))
    val race = AttoXPSceneGate()
    check(race.register(9,10,11,12))
    check(race.commitTrusted(9,10,11,12,0,5,1,true,true,true) {
        race.close(9,10,11,12,true)
        true
    } == AttoXPDecision.QUARANTINED)
    check(race.preflight(9,10,11,12,0,5,1,true,true,true) ==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(!race.register(9,10,11,13))
    val ambiguous = AttoXPSceneGate()
    check(ambiguous.register(1,50,3,4))
    var partialChanges=0
    check(ambiguous.commitTrusted(1,50,3,4,0,5,1,true,true,true) {
        partialChanges++
        false // partial native UI changes before returning failure
    } == AttoXPDecision.QUARANTINED)
    check(partialChanges==1)
    check(ambiguous.preflight(1,50,3,4,0,5,1,true,true,true) ==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(!ambiguous.register(1,50,3,5))
    println("Kotlin Android gate JVM/fake-Looper HOST tests: PASS (NOT SDK/emulator)")
}
