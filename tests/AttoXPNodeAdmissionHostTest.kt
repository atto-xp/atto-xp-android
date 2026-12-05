package org.attoxp.android

/** Host-only exhaustive node admission. No emulator/widget evidence implied. */
object AttoXPNodeAdmissionHostTest {
    @JvmStatic
    fun main(args: Array<String>) {
        fun check(value: Boolean, label: String) {
            require(value) { "ATTOXP_ANDROID_NODE_ADMISSION_FAIL: $label" }
        }
        val n = 129 // index 0 is reserved; 1..128 are legitimate nodes
        var checked = 0
        for (id in -2..130) {
            check(AttoXPNodeAdmission.validId(id, n) == (id in 1 until n), "id=$id")
            for (parent in -2..130) {
                for (already in listOf(false, true)) {
                    val expected = id in 1 until n && parent in 0 until n &&
                        parent != id && !already
                    val actual = AttoXPNodeAdmission.validCreate(id, parent, n, already)
                    check(expected == actual, "id=$id parent=$parent already=$already")
                    checked++
                }
            }
        }
        for (bad in listOf(Int.MIN_VALUE, Int.MAX_VALUE)) {
            check(!AttoXPNodeAdmission.validId(bad, n), "extreme id")
            check(!AttoXPNodeAdmission.validCreate(1, bad, n, false), "extreme parent")
        }
        check(!AttoXPNodeAdmission.validId(1, 0), "empty table")
        check(!AttoXPNodeAdmission.validCreate(1, 0, 1, false), "reserved-only table")
        println("ATTOXP_ANDROID_NODE_ADMISSION_HOST_PASS cases=$checked")
    }
}
