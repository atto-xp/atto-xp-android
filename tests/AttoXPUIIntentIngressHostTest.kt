import android.os.Looper
import org.attoxp.android.AttoXPDecision
import org.attoxp.android.AttoXPSceneGate
import org.attoxp.android.AttoXPUIIntent
import org.attoxp.android.AttoXPUIIntentIngress
import org.attoxp.android.AttoXPFreshAccess

// JVM policy test with FAKE android.os.Looper: NOT SDK, emulator or Atto guest.
fun main() {
    val gate = AttoXPSceneGate()
    val ingress = AttoXPUIIntentIngress(gate)
    val i = AttoXPUIIntent(1, 5, 3, 8, 0, 20, 1)
    Looper.clearMain()
    var prematureAccess = 0
    var prematureMutation = 0
    check(ingress.commit(i, {
        prematureAccess++
        AttoXPFreshAccess(true, true, true)
    }) { prematureMutation++; true } == AttoXPDecision.WRONG_UI_THREAD)
    check(prematureAccess == 0) { "access provider called before main Looper initialization" }
    check(prematureMutation == 0)
    Looper.activateMainOnThisThread()
    check(gate.register(1, 5, 3, 8))
    // Each fresh grant is independently necessary. Denied intents must
    // neither invoke the host mutation nor consume the scene revision.
    var deniedMutations = 0
    for (mask in 0..6) {
        val fresh = AttoXPFreshAccess(mask and 4 != 0, mask and 2 != 0, mask and 1 != 0)
        check(ingress.commit(i, { fresh }) { deniedMutations++; true } ==
              AttoXPDecision.PERMISSION_DENIED)
    }
    check(deniedMutations == 0)
    // Quota failures also leave the original revision available.
    val validAccess = { AttoXPFreshAccess(true, true, true) }
    for (invalid in listOf(i.copy(encodedBytes=0), i.copy(encodedBytes=65537),
                           i.copy(operations=0), i.copy(operations=257))) {
        check(ingress.commit(invalid, validAccess) { deniedMutations++; true } ==
              AttoXPDecision.QUOTA)
    }
    check(deniedMutations == 0)
    var permitted = false
    var calls = 0
    val access = { AttoXPFreshAccess(permitted, true, true) }
    check(ingress.commit(i, access) { calls++; true } == AttoXPDecision.PERMISSION_DENIED)
    check(calls == 0)
    permitted = true
    check(ingress.commit(i.copy(owner=99), access) { calls++; true } ==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(ingress.commit(i.copy(generation=9), access) { calls++; true } ==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(calls == 0)
    check(ingress.commit(i, access) { calls++; true } == AttoXPDecision.COMMITTED)
    check(calls == 1)
    check(ingress.commit(i, access) { calls++; true } == AttoXPDecision.REVISION)
    check(calls == 1)
    val next = i.copy(expectedRevision=1)
    check(ingress.commit(next, access) { calls++; false } == AttoXPDecision.QUARANTINED)
    check(ingress.commit(next, access) { calls++; true } ==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(!gate.register(1, 5, 3, 9))
    var wrongThread = AttoXPDecision.COMMITTED
    var probed = false
    val worker = Thread {
        wrongThread = ingress.commit(i, {
            probed = true
            AttoXPFreshAccess(true, true, true)
        }) { true }
    }
    worker.start()
    worker.join()
    check(wrongThread == AttoXPDecision.WRONG_UI_THREAD)
    check(!probed)
    Looper.clearMain()
    println("AXP_ANDROID_INTENT_HOST_PASS (fake Looper, NOT Android device)")
}
