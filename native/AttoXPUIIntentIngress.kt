package org.attoxp.android

import android.os.Looper

/** Value-only actor transport. No View, Runnable, JNI pointer or capability
 * object may be supplied by an Atto guest mailbox. */
data class AttoXPUIIntent(
    val app: Long, val scene: Long, val owner: Long, val generation: Long,
    val expectedRevision: Long, val encodedBytes: Int, val operations: Int
)

/** All three grants MUST be refreshed by a trusted Android host immediately
 * before performing a native UI mutation. */
data class AttoXPFreshAccess(
    val osPermission: Boolean,
    val manifestEntitlement: Boolean,
    val actorCapability: Boolean
)

/** Host-only policy ingress; not wired to the production JNI adapter yet.
 * Caller must post onto main Looper; no suspension between grant and commit.
 * nativeMutation is a host-local callback, not an Atto message payload. */
class AttoXPUIIntentIngress(private val sceneGate: AttoXPSceneGate) {
    fun commit(
        intent: AttoXPUIIntent,
        freshAccess: () -> AttoXPFreshAccess,
        nativeMutation: () -> Boolean
    ): AttoXPDecision {
        val main = Looper.getMainLooper() ?: return AttoXPDecision.WRONG_UI_THREAD
        if (Looper.myLooper() !== main)
            return AttoXPDecision.WRONG_UI_THREAD
        val access = freshAccess()
        return sceneGate.commitTrusted(
            intent.app, intent.scene, intent.owner, intent.generation,
            intent.expectedRevision, intent.encodedBytes, intent.operations,
            access.osPermission, access.manifestEntitlement, access.actorCapability,
            nativeMutation
        )
    }
}
