package org.attoxp.android

/** The JNI boundary. Everything here must be called on the main thread. */
internal object AttoXPNative {
    init {
        System.loadLibrary("attoxp")
    }

    /** Whether the app is an Atto process with screens of its own, see AttoXPProcess. */
    external fun isProcess(): Boolean
    external fun start(screen: AttoXPScreen): Int

    /* `app` is AttoXPScreen.app. */
    external fun press(app: Long, hi: Long, lo: Long, generation: Long): Int
    external fun pressSlider(app: Long, hi: Long, lo: Long, generation: Long, value: Long): Int

    /** Value, min and max, or null if [text] is not a valid slider. */
    external fun parseSlider(text: ByteArray): LongArray?

    /** Names the field behind a token, also after its node is rebuilt; 0 if it is not a field. */
    external fun field(app: Long, hi: Long, lo: Long, generation: Long): Long
    external fun edit(app: Long, hi: Long, lo: Long, generation: Long, revision: Long, text: ByteArray): Int

    /** Label length, revision and where the contents start, or null if [text] is not a valid field. */
    external fun parseField(text: ByteArray): LongArray?
    external fun drain(): Int
    external fun stop()
    external fun smokeBegin()

    /** 0 running, 1 pass, 2 fail: axp_smoke_status. */
    external fun smokeTick(): Int
    external fun smokeReport(target: String): String

    /* ---- An app that is an Atto process. In attoxp_jni_process.c. ---- */

    /** [smoke] is the number of the test in the app's smoke.c, or 0. */
    external fun processStart(host: AttoXPProcess, folder: ByteArray, smoke: Int): Int

    /** The user closed a screen. */
    external fun processClose(screen: AttoXPScreen)
    external fun processSmokeTick()
}
