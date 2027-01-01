package org.attoxp.android

/** The JNI boundary. Everything here must be called on the main thread. */
internal object AttoXPNative {
    init {
        System.loadLibrary("attoxp")
    }

    external fun start(host: MainActivity): Int
    external fun press(hi: Long, lo: Long, generation: Long): Int
    external fun pressSlider(hi: Long, lo: Long, generation: Long, value: Long): Int

    /** Value, min and max, or null if [text] is not a valid slider. */
    external fun parseSlider(text: ByteArray): LongArray?
    external fun drain(): Int
    external fun stop()
    external fun smokeBegin()

    /** 0 running, 1 pass, 2 fail: axp_smoke_status. */
    external fun smokeTick(): Int
    external fun smokeReport(target: String): String
}
