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
        return gate.commitTrusted(app,scene,actor,generation,revision,5,1,
            osPermission,manifestEntitlement,actorCapability) {
            view.applyDelta(delta)
        }
    }
}
