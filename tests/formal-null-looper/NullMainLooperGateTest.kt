import android.os.Looper
import org.attoxp.android.AttoXPSceneGate
import org.attoxp.android.AttoXPDecision
import kotlin.system.exitProcess

/* These execute the real Kotlin gate, not a JS reference model. */
fun main() {
    Looper.clearMain()
    val gate = AttoXPSceneGate()
    // Both Looper APIs return null here. Equality of null must never grant UI authority.
    if (gate.register(10, 20, 30, 40)) {
        System.err.println("ATTOXP_NULL_MAIN_LOOPER_ADMISSION")
        exitProcess(93)
    }
    check(gate.preflight(10, 20, 30, 40, 0, 5, 1,
          true, true, true) == AttoXPDecision.WRONG_UI_THREAD)
    check(gate.close(10, 20, 30, 40, true) == AttoXPDecision.WRONG_UI_THREAD)
    var invoked = 0
    check(gate.commitTrusted(10, 20, 30, 40, 0, 5, 1,
          true, true, true) { invoked++; true } == AttoXPDecision.WRONG_UI_THREAD)
    check(invoked == 0)

    // After genuine main Looper identity exists, the same trusted gate can run.
    Looper.activateMainOnThisThread()
    check(gate.register(10, 20, 30, 40))
    check(gate.preflight(10, 20, 30, 40, 0, 5, 1,
          true, true, true) == AttoXPDecision.PREFLIGHT_ONLY)
    var workerResult = AttoXPDecision.PREFLIGHT_ONLY
    val worker = Thread {
        workerResult = gate.preflight(10, 20, 30, 40, 0, 5, 1,
            true, true, true)
    }
    worker.start()
    worker.join()
    check(workerResult == AttoXPDecision.WRONG_UI_THREAD)
    check(gate.close(10, 20, 30, 40, true) == AttoXPDecision.COMMITTED)
    check(!gate.register(10, 20, 30, 41))
    Looper.clearMain()
    println("ATTOXP_KOTLIN_NULL_LOOPER_FENCE_PASS")
}
