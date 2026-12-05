package org.attoxp.android

/**
 * Pure integer preflight for JNI-supplied UI node IDs.
 * No Android dependency: the same predicate is tested on the JVM host.
 * The caller must separately validate the parent widget class and only
 * publish a node to its table after native view attachment succeeds.
 */
internal object AttoXPNodeAdmission {
    fun validId(id: Int, capacity: Int): Boolean =
        capacity > 1 && id > 0 && id < capacity

    fun validCreate(id: Int, parent: Int, capacity: Int, alreadyPresent: Boolean): Boolean =
        validId(id, capacity) && !alreadyPresent &&
            parent >= 0 && parent < capacity && parent != id
}
