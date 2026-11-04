package org.attoxp.android

/* Test-only fake View, not part of the Android production artifact. */
class AttoXPCounterView {
    var count = 0
        private set
    var failNext = false
    fun applyDelta(delta: Int): Boolean {
        if(failNext) return false
        val next = count.toLong() + delta.toLong()
        if(next < -1000000L || next > 1000000L) return false
        count = next.toInt()
        return true
    }
}

fun main() {
    val gate=AttoXPSceneGate()
    check(gate.register(11,12,13,14))
    val view=AttoXPCounterView()
    val session=AttoXPCounterSession(gate,view,11,12,13,14)
    fun submit(revision:Long,delta:Int,os:Boolean=true,
               grant:Boolean=true): AttoXPDecision =
        session.submitDelta(revision,delta,os,true,grant)
    check(submit(0,42)==AttoXPDecision.COMMITTED)
    check(view.count==42)
    check(submit(0,1)==AttoXPDecision.REVISION)
    check(submit(1,1000001)==AttoXPDecision.REJECTED_OPERATION)
    check(submit(1,-1000001)==AttoXPDecision.REJECTED_OPERATION)
    check(view.count==42)
    check(submit(1,1,os=false)==AttoXPDecision.PERMISSION_DENIED)
    check(submit(1,1,grant=false)==AttoXPDecision.PERMISSION_DENIED)
    check(submit(1,-42)==AttoXPDecision.COMMITTED)
    check(view.count==0)
    val wrong=AttoXPCounterSession(gate,view,11,12,99,14)
    check(wrong.submitDelta(2,1,true,true,true)==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    // Genuine mutation failure is quarantined, unlike bounds rejection.
    val q=AttoXPSceneGate()
    check(q.register(21,22,23,24))
    val badView=AttoXPCounterView()
    badView.failNext=true
    val poisoned=AttoXPCounterSession(q,badView,21,22,23,24)
    check(poisoned.submitDelta(0,1,true,true,true)==AttoXPDecision.QUARANTINED)
    badView.failNext=false
    check(poisoned.submitDelta(0,1,true,true,true)==
          AttoXPDecision.STALE_OR_WRONG_OWNER)
    println("Kotlin actual counter session host integration: PASS")
}
