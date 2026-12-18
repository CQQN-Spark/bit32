package dev.armbat

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A save-data snapshot in `/sdcard/bit32/backups`. */
data class BackupInfo(
    val file: File,
    val timestamp: Long,
    val sizeBytes: Long,
)

/** What a snapshot wrote. */
data class BackupResult(
    val backup: BackupInfo,
    val files: Int,
    val bytes: Long,
)

/** What a restore replaced. */
data class RestoreResult(
    val files: Int,
    val bytes: Long,
    val skipped: Int,
)

/** Raised when a game has no save files yet, so no empty snapshot is left behind. */
class NoGameDataException : IOException("No game data to back up")

/**
 * Per-game save snapshots.
 *
 * A game's saves live in its container data folder next to the shared storage
 * tree. Android hides that tree from file managers, so backing it up by hand is
 * awkward; this takes a zip of the three directories that hold real saves
 * (`files`, `shared_prefs`, `databases`) and keeps it in `bit32/backups`.
 *
 * Restoring only ever writes inside [restore]'s `dataDir`: every entry name goes
 * through [GuestData.safePath], is limited to the three backed-up top-level
 * folders, and is checked again by canonical path. A malformed archive cannot
 * escape the game's folder.
 */
object GameDataBackup {

    const val DIRECTORY = "backups"

    private val INCLUDED = listOf("files", "shared_prefs", "databases")
    private val INCLUDED_SET = INCLUDED.toSet()
    private val PACKAGE_NAME = Regex("^[A-Za-z0-9._-]+$")
    private const val MAX_ENTRIES = 50_000
    private const val MAX_BYTES = 8L * 1024 * 1024 * 1024

    /** The snapshot directory under the shared container root. */
    fun directory(root: File): File = File(root, DIRECTORY)

    /** Every valid backup for a package, newest first. */
    fun list(backupDir: File, packageName: String): List<BackupInfo> {
        if (!PACKAGE_NAME.matches(packageName) || !backupDir.isDirectory) {
            return emptyList()
        }
        val prefix = "$packageName-"
        return backupDir.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.name.startsWith(prefix) && it.name.endsWith(".zip") }
            ?.mapNotNull { file ->
                val stamp = file.name.removePrefix(prefix).removeSuffix(".zip")
                val timestamp = stamp.toLongOrNull()?.takeIf { it > 0L } ?: return@mapNotNull null
                BackupInfo(file = file, timestamp = timestamp, sizeBytes = file.length())
            }
            ?.sortedWith(compareByDescending<BackupInfo> { it.timestamp }.thenByDescending { it.file.name })
            ?.toList()
            ?: emptyList()
    }

    /**
     * Zips the game's saves into a new snapshot.
     *
     * The snapshot is written to a hidden `.part` file next to the destination
     * and renamed only once the zip is complete, so an interrupted backup cannot
     * show up in [list] as a restorable file.
     */
    fun create(
        packageName: String,
        dataDir: File,
        backupDir: File,
        now: Long = System.currentTimeMillis(),
    ): BackupResult {
        require(PACKAGE_NAME.matches(packageName)) { "invalid package name" }
        if (!dataDir.isDirectory) {
            throw NoGameDataException()
        }
        if (!backupDir.isDirectory && !backupDir.mkdirs()) {
            throw IOException("Could not create backup folder")
        }

        var timestamp = now
        var target = File(backupDir, "$packageName-$timestamp.zip")
        while (target.exists()) {
            timestamp += 1
            target = File(backupDir, "$packageName-$timestamp.zip")
        }
        val part = File(backupDir, ".${target.name}.part")
        part.delete()

        var files = 0
        var bytes = 0L
        val dataPath = dataDir.canonicalFile
        val rootPrefix = dataPath.path + File.separator
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(part), 1 shl 16)).use { zip ->
                val buffer = ByteArray(1 shl 16)
                for (name in INCLUDED) {
                    val top = File(dataDir, name)
                    if (!top.isDirectory) {
                        continue
                    }
                    val topCanonical = top.canonicalFile
                    val topPrefix = topCanonical.path + File.separator
                    val stack = ArrayDeque<File>()
                    stack.addLast(top)
                    while (stack.isNotEmpty()) {
                        val dir = stack.removeLast()
                        val children = dir.listFiles()?.sortedBy { it.name } ?: continue
                        for (child in children) {
                            // Symlinks (to a parent, a device node, or another app's
                            // data) are not save files and must not be followed.
                            if (runCatching { Files.isSymbolicLink(child.toPath()) }.getOrDefault(false)) {
                                continue
                            }
                            val canonical = runCatching { child.canonicalFile }.getOrNull() ?: continue
                            if (!canonical.path.startsWith(topPrefix)) {
                                continue
                            }
                            if (child.isDirectory) {
                                stack.addLast(child)
                            } else if (child.isFile) {
                                val full = child.canonicalFile
                                if (!full.path.startsWith(rootPrefix)) {
                                    continue
                                }
                                val relative = full.relativeTo(dataPath).path.replace(File.separatorChar, '/')
                                val entry = ZipEntry(relative).apply {
                                    time = child.lastModified().takeIf { it > 0 } ?: timestamp
                                }
                                zip.putNextEntry(entry)
                                FileInputStream(child).use { input ->
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        zip.write(buffer, 0, read)
                                        bytes += read
                                    }
                                }
                                zip.closeEntry()
                                files += 1
                            }
                        }
                    }
                }
            }

            if (files == 0) {
                part.delete()
                throw NoGameDataException()
            }
            if (target.exists()) {
                target.delete()
            }
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            val info = BackupInfo(file = target, timestamp = timestamp, sizeBytes = target.length())
            return BackupResult(backup = info, files = files, bytes = bytes)
        } catch (error: Throwable) {
            part.delete()
            throw error
        }
    }

    /**
     * Restores a snapshot over the game's current data folder.
     *
     * Files present in the snapshot overwrite their current copies. Files the
     * game has created since the snapshot are left alone rather than deleting
     * data the backup knows nothing about; the result reports how many entries
     * were restored and how many were skipped as unsafe or outside the save
     * folders.
     */
    fun restore(backup: File, dataDir: File): RestoreResult {
        if (!backup.isFile) {
            throw IOException("Backup file is missing")
        }
        if (!dataDir.isDirectory && !dataDir.mkdirs()) {
            throw IOException("Could not create game data folder")
        }
        val root = dataDir.canonicalFile
        val rootPrefix = root.path + File.separator
        val buffer = ByteArray(1 shl 16)
        var files = 0
        var bytes = 0L
        var skipped = 0
        ZipInputStream(BufferedInputStream(FileInputStream(backup), 1 shl 16)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                if (files >= MAX_ENTRIES) {
                    throw IOException("Backup has too many entries")
                }
                val relative = GuestData.safePath(entry.name)
                if (relative == null || !relative.contains('/')) {
                    skipped += 1
                    zip.closeEntry()
                    continue
                }
                val top = relative.substringBefore('/')
                if (top !in INCLUDED_SET) {
                    skipped += 1
                    zip.closeEntry()
                    continue
                }
                val target = File(root, relative)
                if (!target.canonicalPath.startsWith(rootPrefix)) {
                    skipped += 1
                    zip.closeEntry()
                    continue
                }
                val parent = target.parentFile
                if (parent == null || (!parent.isDirectory && !parent.mkdirs())) {
                    throw IOException("Could not create folder for $relative")
                }
                val part = File(parent, target.name + ".part")
                part.delete()
                try {
                    BufferedOutputStream(FileOutputStream(part), 1 shl 16).use { output ->
                        while (true) {
                            val read = zip.read(buffer)
                            if (read < 0) break
                            bytes += read
                            if (bytes > MAX_BYTES) {
                                throw IOException("Backup is too large")
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                    if (target.exists()) {
                        target.delete()
                    }
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    if (entry.time > 0) {
                        target.setLastModified(entry.time)
                    }
                    files += 1
                } catch (error: Throwable) {
                    part.delete()
                    throw error
                } finally {
                    zip.closeEntry()
                }
            }
        }
        return RestoreResult(files = files, bytes = bytes, skipped = skipped)
    }
}
