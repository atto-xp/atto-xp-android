package org.attoxp.android

/** Trusted native owner facade, not an AttoLang actor-channel callback.
 * A real runtime supplies actor identity and permission snapshots. */
class AttoXPCounterSession(
    private val gate: AttoXPSceneGate,
    private val view: AttoXPCounterView,
    private val app: Long,
    private val scene: Long,
    private val actor: Long,
    private val generation: Long
) {
    fun submitDelta(
        revision: Long, delta: Int, osPermission: Boolean,
        manifestEntitlement: Boolean, actorCapability: Boolean
    ): AttoXPDecision {
        // Invalid scalar input cannot imply partial View mutation. Check
        // current owner/revision first, then bounds before native callback.
        val admission = gate.preflight(app,scene,actor,generation,revision,5,1,
            osPermission,manifestEntitlement,actorCapability)
        if (admission != AttoXPDecision.PREFLIGHT_ONLY) return admission
        val next = view.count.toLong() + delta.toLong()
        if (delta < -1000000 || delta > 1000000 ||
            next < -1000000L || next > 1000000L)
            return AttoXPDecision.REJECTED_OPERATION
        return gate.commitTrusted(app,scene,actor,generation,revision,5,1,
            osPermission,manifestEntitlement,actorCapability) {
            view.applyDelta(delta)
        }
    }
}
