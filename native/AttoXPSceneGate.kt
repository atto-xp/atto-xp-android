package org.attoxp.android

import android.os.Looper

// Android Views admission scaffold; NO View mutation or JNI ABI implemented.
enum class AttoXPDecision {
    PREFLIGHT_ONLY, COMMITTED, REENTRANT, REJECTED_OPERATION, QUARANTINED,
    WRONG_UI_THREAD, STALE_OR_WRONG_OWNER,
    PERMISSION_DENIED, QUOTA, REVISION, UNSUPPORTED_RENDERER
}

class AttoXPSceneGate {
    private data class Record(
        val app: Long,
        val owner: Long,
        val generation: Long,
        var revision: Long,
        var alive: Boolean
    )
    private val scenes = mutableMapOf<Long, Record>()
    private val retiredSceneIds = mutableSetOf<Long>()
    private var committing = false

    private fun onUiThread(): Boolean {
        /* Before main Looper initialization both values can be null. Equality
         * would then admit native operations without any UI-thread authority. */
        val main = Looper.getMainLooper() ?: return false
        return Looper.myLooper() === main
    }

    // Trusted native bridge must register principals, not guest-provided data.
    fun register(app: Long, scene: Long, owner: Long, generation: Long): Boolean {
        if (!onUiThread() || app <= 0 || scene <= 0 ||
            owner <= 0 || generation <= 0 ||
            scenes.containsKey(scene) || retiredSceneIds.contains(scene)) return false
        scenes[scene] = Record(app, owner, generation, 0, true)
        return true
    }

    /** Native runtime only: require the current actor identity and grant on close.
     * A different actor may never retire another actor's View scene. */
    fun close(app: Long, scene: Long, owner: Long, generation: Long,
              actorCapability: Boolean): AttoXPDecision {
        if (!onUiThread()) return AttoXPDecision.WRONG_UI_THREAD
        val record = scenes[scene] ?: return AttoXPDecision.STALE_OR_WRONG_OWNER
        if (!record.alive || record.app != app || record.owner != owner ||
            record.generation != generation) return AttoXPDecision.STALE_OR_WRONG_OWNER
        if (!actorCapability) return AttoXPDecision.PERMISSION_DENIED
        record.alive = false
        retiredSceneIds.add(scene)
        // Native code must cancel outstanding callbacks before releasing View refs.
        return AttoXPDecision.COMMITTED
    }

    /** Host-only revision-fenced terminal close. Stale intents cannot close a
     * scene after a separate synchronous UI commit advanced its revision. */
    fun closeAtRevision(app: Long, scene: Long, owner: Long,
                        generation: Long, expectedRevision: Long,
                        actorCapability: Boolean): AttoXPDecision {
        if (!onUiThread()) return AttoXPDecision.WRONG_UI_THREAD
        val record = scenes[scene] ?: return AttoXPDecision.STALE_OR_WRONG_OWNER
        if (!record.alive || record.app != app || record.owner != owner ||
            record.generation != generation) return AttoXPDecision.STALE_OR_WRONG_OWNER
        if (!actorCapability) return AttoXPDecision.PERMISSION_DENIED
        if (record.revision != expectedRevision) return AttoXPDecision.REVISION
        return close(app, scene, owner, generation, true)
    }

    fun preflight(
        app: Long, scene: Long, owner: Long, generation: Long,
        expectedRevision: Long, encodedBytes: Int, operations: Int,
        osPermission: Boolean, manifestEntitlement: Boolean,
        actorCapability: Boolean
    ): AttoXPDecision {
        if (!onUiThread()) return AttoXPDecision.WRONG_UI_THREAD
        val record = scenes[scene] ?: return AttoXPDecision.STALE_OR_WRONG_OWNER
        if (!record.alive || record.app != app || record.owner != owner ||
            record.generation != generation) return AttoXPDecision.STALE_OR_WRONG_OWNER
        if (!osPermission || !manifestEntitlement || !actorCapability)
            return AttoXPDecision.PERMISSION_DENIED
        if (encodedBytes <= 0 || encodedBytes > 65536 ||
            operations <= 0 || operations > 256) return AttoXPDecision.QUOTA
        if (expectedRevision != record.revision) return AttoXPDecision.REVISION
        return AttoXPDecision.PREFLIGHT_ONLY
    }

    /** Trusted host-only transaction: no guest closures may cross a channel.
     * Runs synchronously on Android's real main Looper, no suspension.
     * Poison the scene if a native UI callback throws during mutation. */
    fun commitTrusted(
        app: Long, scene: Long, owner: Long, generation: Long,
        expectedRevision: Long, encodedBytes: Int, operations: Int,
        osPermission: Boolean, manifestEntitlement: Boolean,
        actorCapability: Boolean, nativeMutation: () -> Boolean
    ): AttoXPDecision {
        val status = preflight(app, scene, owner, generation, expectedRevision,
            encodedBytes, operations, osPermission, manifestEntitlement, actorCapability)
        if (status != AttoXPDecision.PREFLIGHT_ONLY) return status
        if (committing) return AttoXPDecision.REENTRANT
        val record = scenes[scene] ?: return AttoXPDecision.STALE_OR_WRONG_OWNER
        if (record.revision == Long.MAX_VALUE) return AttoXPDecision.REVISION
        committing = true
        try {
            if (!nativeMutation()) {
                // A false result does not prove the View was unchanged.
                // Quarantine even when native code reports failure normally.
                record.alive = false
                retiredSceneIds.add(scene)
                return AttoXPDecision.QUARANTINED
            }
            // Synchronous native code may close/revoke this scene reentrantly.
            // Never commit or report success against a retired scene.
            if (!record.alive || retiredSceneIds.contains(scene)) {
                record.alive = false
                retiredSceneIds.add(scene)
                return AttoXPDecision.QUARANTINED
            }
            record.revision += 1
            return AttoXPDecision.COMMITTED
        } catch (t: Throwable) {
            record.alive = false  // Cannot safely roll back partial OS View mutation.
            retiredSceneIds.add(scene)
            return AttoXPDecision.QUARANTINED
        } finally {
            committing = false
        }
    }

    /** Trusted host-only read-only delivery check for a queued button/action.
     * The host must supply freshly evaluated actor authority (and check any
     * OS permission/entitlement needed by the action before using it).
     * No native View reference, mutation closure or authority crosses a channel. */
    fun admitEvent(app: Long, scene: Long, owner: Long, generation: Long,
                   expectedRevision: Long, actorCapability: Boolean): AttoXPDecision {
        if (!onUiThread()) return AttoXPDecision.WRONG_UI_THREAD
        val record = scenes[scene] ?: return AttoXPDecision.STALE_OR_WRONG_OWNER
        if (!record.alive || record.app != app || record.owner != owner ||
            record.generation != generation) return AttoXPDecision.STALE_OR_WRONG_OWNER
        if (!actorCapability) return AttoXPDecision.PERMISSION_DENIED
        if (committing) return AttoXPDecision.REENTRANT
        if (record.revision != expectedRevision) return AttoXPDecision.REVISION
        return AttoXPDecision.PREFLIGHT_ONLY
    }

    fun render(_bytes: ByteArray): AttoXPDecision =
        AttoXPDecision.UNSUPPORTED_RENDERER
}
