package dev.armbat

import android.content.Context
import java.io.File
import java.io.RandomAccessFile

/**
 * Reads the tail of the current session log for the in-app diagnostics screen.
 *
 * The log itself is owned by the native logger; this only opens the file for
 * reading and never rotates or edits it.
 */
object SessionLog {

    private const val MAX_BYTES = 128 * 1024
    private const val MAX_LINES = 500

    fun file(context: Context): File {
        val native = ArmbatLog.path()
        if (native.isNotBlank()) {
            val fromNative = File(native)
            if (fromNative.isFile) {
                return fromNative
            }
        }
        val shared = File(GuestStorage.root(), "logs/current.log")
        if (shared.isFile) {
            return shared
        }
        return File(context.applicationContext.filesDir, "logs/current.log")
    }

    fun tail(
        file: File,
        maxBytes: Int = MAX_BYTES,
        maxLines: Int = MAX_LINES,
    ): String {
        if (!file.isFile || file.length() <= 0L) {
            return ""
        }
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val length = raf.length()
                val start = maxOf(0L, length - maxBytes)
                val count = (length - start).toInt()
                val bytes = ByteArray(count)
                raf.seek(start)
                raf.readFully(bytes)
                var text = String(bytes, Charsets.UTF_8)
                if (start > 0L) {
                    val newline = text.indexOf('\n')
                    if (newline >= 0) {
                        text = text.substring(newline + 1)
                    }
                }
                val lines = text.lines()
                if (lines.size > maxLines) {
                    lines.takeLast(maxLines).joinToString("\n")
                } else {
                    text
                }
            }
        }.getOrDefault("")
    }
}
