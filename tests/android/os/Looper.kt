package android.os

/* TEST-ONLY JVM stand-in. NOT an Android SDK, Looper or emulator. */
class Looper private constructor() {
    companion object {
        private val testMainThread: Thread = Thread.currentThread()
        private val main: Looper = Looper()
        @JvmStatic fun getMainLooper(): Looper = main
        @JvmStatic fun myLooper(): Looper? =
            if (Thread.currentThread() === testMainThread) main else null
    }
}
