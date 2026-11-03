package org.attoxp.android

import android.os.Looper

// Android Views admission scaffold; NO View mutation or JNI ABI implemented.
enum class AttoXPDecision {
    PREFLIGHT_ONLY, WRONG_UI_THREAD, STALE_OR_WRONG_OWNER,
    PERMISSION_DENIED, QUOTA, REVISION, UNSUPPORTED_RENDERER
}

class AttoXPSceneGate {
    private data class Record(
        val app: Long,
        val owner: Long,
        val generation: Long,
        val revision: Long,
        var alive: Boolean
    )
    private val scenes = mutableMapOf<Long, Record>()
    private val retiredSceneIds = mutableSetOf<Long>()

    private fun onUiThread(): Boolean =
        Looper.myLooper() == Looper.getMainLooper()

    // Trusted native bridge must register principals, not guest-provided data.
    fun register(app: Long, scene: Long, owner: Long, generation: Long): Boolean {
        if (!onUiThread() || app <= 0 || scene <= 0 ||
            owner <= 0 || generation <= 0 ||
            scenes.containsKey(scene) || retiredSceneIds.contains(scene)) return false
        scenes[scene] = Record(app, owner, generation, 0, true)
        return true
    }

    fun close(scene: Long) {
        if (!onUiThread()) return
        scenes[scene]?.alive = false
        retiredSceneIds.add(scene)
        // Native code must cancel outstanding callbacks before releasing View refs.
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

    fun render(_bytes: ByteArray): AttoXPDecision =
        AttoXPDecision.UNSUPPORTED_RENDERER
}
