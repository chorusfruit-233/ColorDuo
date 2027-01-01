package io.github.yixing233.hyperduo.ui

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import io.github.yixing233.hyperduo.FontProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream

/** Validate and copy a picked font into private, device-protected storage. */
internal object FontInstaller {
    /**
     * What an install attempt produced.
     *
     * <p>A sealed result rather than an exception, because every outcome except
     * "the storage is unavailable" is something the sheet has to tell the user
     * about in its own words, and the two failures carry different advice.
     */
    internal sealed interface Result {
        /** [path] is where the font now lives; [name] is what to show for it. */
        data class Installed(val path: String, val name: String) : Result

        /** The picked file is not a font. */
        data object NotAFont : Result

        /** The copy could not be made; [detail] is for the log, not the user. */
        data class Failed(val detail: String?) : Result
    }

    /**
     * Reads [source], checks it really is a font, and installs it.
     *
     * <p>Runs on the IO dispatcher: the file is read and written whole, and the
     * picker can hand back a stream from anywhere - a cloud provider will block
     * for as long as its download takes.
     */
    internal suspend fun install(context: Context, source: Uri): Result =
        withContext(Dispatchers.IO) {
            try {
                val input = context.contentResolver.openInputStream(source)
                    ?: return@withContext Result.Failed("cannot open the picked file")
                input.use { raw ->
                    // Wrapped before anything reads it. The signature check below
                    // has to look at the first bytes and then hand the stream on
                    // whole, and a provider's own stream need not support mark or
                    // reset at all - so the rewind is provided here rather than
                    // asked of the source.
                    val stream = BufferedInputStream(raw, MARK_LIMIT)
                    // Checked before anything is written, and before the previous
                    // font is touched: rejecting a wrong pick must leave whatever
                    // the user already had exactly as it was.
                    if (!isFont(stream)) {
                        return@withContext Result.NotAFont
                    }
                    val dir = FontProvider.directory(context)
                    if (!dir.isDirectory && !dir.mkdirs()) {
                        return@withContext Result.Failed("font storage is unavailable")
                    }
                    val name = displayName(context, source)
                    // Both profiles can import different fonts with the same file name.
                    val target = File.createTempFile("duo-", "-$name", dir)
                    // Reported rather than swallowed: "the copy call returned" is
                    // not the same as "the file is there and parses", and the user
                    // has to be told when those disagree.
                    writeVerified(stream, target)?.let { why ->
                        target.delete()
                        return@withContext Result.Failed(why)
                    }
                    Result.Installed(target.absolutePath, name)
                }
            } catch (t: Throwable) {
                Result.Failed(t.message ?: t.javaClass.simpleName)
            }
        }

    internal fun fileLabel(path: String) = File(path).name.replaceFirst(Regex("^duo-[0-9]+-"), "")

    /** Only retire an unused copy owned by this module, including pre-upgrade imports. */
    internal suspend fun remove(context: Context, path: String) = withContext(Dispatchers.IO) {
        if (path.isBlank()) return@withContext
        runCatching {
            val file = File(path)
            val dir = file.parentFile ?: return@runCatching
            if (file.canonicalFile != file.absoluteFile) return@runCatching
            if (dir == FontProvider.directory(context) || legacyDirectory(context, dir)) file.delete()
        }
        Unit
    }

    @Suppress("DEPRECATION") // Previous builds imported into these exact media directories.
    private fun legacyDirectory(context: Context, dir: File) =
        context.externalMediaDirs.any { it != null && dir == File(it, "fonts") }

    /** The name to file the font under, derived from the picker's own suggestion. */
    private fun displayName(context: Context, source: Uri): String {
        val raw = queryName(context, source) ?: "font"
        // The name is used as a file name, so it is stripped of anything that
        // would move it out of the directory or upset the file system. A provider
        // is free to return a path with separators in it.
        val cleaned = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._\\u4e00-\\u9fff-]"), "_")
            .take(64)
        return when {
            cleaned.isBlank() -> "font.ttf"
            cleaned.contains('.') -> cleaned
            else -> "$cleaned.ttf"
        }
    }

    private fun queryName(context: Context, source: Uri): String? = try {
        context.contentResolver.query(source, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    } catch (ignored: Throwable) {
        null
    }

    /** Read the written file back before replacing either profile's selection. */
    private fun writeVerified(input: InputStream, target: File): String? {
        try {
            target.outputStream().use { out ->
                input.copyTo(out)
                out.flush()
            }
        } catch (t: Throwable) {
            return "cannot write " + target.absolutePath + ": " + (t.message ?: t.javaClass.simpleName)
        }
        // Ask the file system what it actually holds, and say what it answered.
        // The first version of this feature trusted the write call and reported
        // success for a file that was not there; the message has to carry the
        // observation so a recurrence names itself instead of being guessed at.
        val length = if (target.isFile) target.length() else -1L
        if (length <= 0L) {
            return StringBuilder("the copy did not land: ")
                .append(target.absolutePath)
                .append(" readable=").append(target.isFile)
                .append(" length=").append(length)
                .toString()
        }
        return try {
            Typeface.createFromFile(target)
            null
        } catch (t: Throwable) {
            StringBuilder("the copied file is not a usable font (length=")
                .append(length)
                .append("): ")
                .append(t.message ?: t.javaClass.simpleName)
                .toString()
        }
    }

    /**
     * Whether the stream starts with a font signature, leaving it rewound.
     *
     * <p>It reads the first four bytes and then puts them back. That rewind is the
     * whole reason this takes a stream rather than an array: the caller copies the
     * same stream afterwards, and an earlier version of this feature forgot the
     * rewind - so the copy started four bytes in, every installed file was a font
     * missing its own header, and the renderer quietly fell back to the system
     * face while the settings screen cheerfully reported a font was in use.
     *
     * <p>Marks generously before reading, because a mark is only honoured up to
     * the reader's buffer size and four bytes is comfortably inside any of them.
     */
    private fun isFont(input: InputStream): Boolean {
        input.mark(MARK_LIMIT)
        val head = ByteArray(4)
        var read = 0
        try {
            while (read < head.size) {
                val n = input.read(head, read, head.size - read)
                if (n < 0) break
                read += n
            }
        } finally {
            // Unconditional: the caller must get its stream back whether or not
            // this check passed, or a rejected file would corrupt the next read.
            input.reset()
        }
        if (read < head.size) return false
        return when {
            head[0] == 0x00.toByte() && head[1] == 0x01.toByte() &&
                head[2] == 0x00.toByte() && head[3] == 0x00.toByte() -> true          // TrueType
            head[0] == 'O'.code.toByte() && head[1] == 'T'.code.toByte() &&
                head[2] == 'T'.code.toByte() && head[3] == 'O'.code.toByte() -> true  // OpenType/CFF
            head[0] == 't'.code.toByte() && head[1] == 't'.code.toByte() &&
                head[2] == 'c'.code.toByte() && head[3] == 'f'.code.toByte() -> true  // collection
            else -> false
        }
    }

    /** Bytes to reserve for the signature check. Four are read; the rest is slack. */
    private const val MARK_LIMIT = 1024
}
