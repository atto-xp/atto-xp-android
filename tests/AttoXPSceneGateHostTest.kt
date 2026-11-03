import org.attoxp.android.AttoXPDecision
import org.attoxp.android.AttoXPSceneGate

// JVM host policy checks compiled against test-only fake android.os.Looper.
fun main() {
    val gate = AttoXPSceneGate()
    check(gate.register(1, 2, 3, 4))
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
    gate.close(2)
    check(admit() == AttoXPDecision.STALE_OR_WRONG_OWNER)
    check(!gate.register(1,2,3,6))
    println("Kotlin Android gate JVM/fake-Looper HOST tests: PASS (NOT SDK/emulator)")
}
