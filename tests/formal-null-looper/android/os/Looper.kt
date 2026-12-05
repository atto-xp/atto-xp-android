package android.os

/* Adversarial test-only stand-in, NEVER the Android framework implementation.
 * A pre-initialization host can observe both main and current as null. */
class Looper private constructor() {
    companion object {
        @Volatile private var main: Looper? = null
        @Volatile private var owner: Thread? = null
        @JvmStatic fun getMainLooper(): Looper? = main
        @JvmStatic fun myLooper(): Looper? =
            if (Thread.currentThread() === owner) main else null
        @JvmStatic fun activateMainOnThisThread() {
            owner = Thread.currentThread()
            main = Looper()
        }
        @JvmStatic fun clearMain() {
            main = null
            owner = null
        }
    }
}
