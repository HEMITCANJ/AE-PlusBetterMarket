package app.aemu.core

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The app's own plain-text log, kept so a failure can be read on the device without adb.
 *
 * Lines go to a capped file in the app's files dir. [install] also writes uncaught exceptions before the
 * process dies, which is what makes a crash readable on the next start.
 */
object AppLog {
    private const val NAME = "app-log.txt"
    private const val MAX_BYTES = 256 * 1024
    private const val KEEP_BYTES = 128 * 1024

    private val lock = Any()

    @Volatile private var file: File? = null

    /** Opens the log file and starts recording uncaught exceptions. */
    fun install(ctx: Context) {
        file = File(ctx.filesDir, NAME)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // the process is going down: write now, then let the platform handler finish the job
            runCatching { append("E", "CRASH", "uncaught on ${thread.name}", error) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun i(tag: String, message: String) { append("I", tag, message, null) }

    fun e(tag: String, message: String, error: Throwable? = null) { append("E", tag, message, error) }

    /** The whole log, oldest line first. */
    fun read(): String = synchronized(lock) { file?.takeIf { it.exists() }?.readText().orEmpty() }

    fun clear() { synchronized(lock) { runCatching { file?.writeText("") } } }

    private fun append(level: String, tag: String, message: String, error: Throwable?) {
        val target = file ?: return
        val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val text = buildString {
            append(stamp).append(' ').append(level).append(' ').append(tag).append(": ").append(message).append('\n')
            if (error != null) append(error.stackTraceToString())
        }
        synchronized(lock) {
            runCatching {
                // the cap keeps the file small: the oldest half goes when it is reached
                if (target.length() > MAX_BYTES) target.writeText(target.readText().takeLast(KEEP_BYTES))
                target.appendText(text)
            }
        }
    }
}
