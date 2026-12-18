package dev.armbat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GameDataBackupTest {

    private fun tempDir(): File = Files.createTempDirectory("bit32-backup-test").toFile()

    private fun File.write(relative: String, text: String) {
        val target = File(this, relative)
        target.parentFile?.mkdirs()
        target.writeText(text)
    }

    @Test
    fun createAndRestoreRoundTrip() {
        val root = tempDir()
        val data = File(root, "android/data/com.example.game")
        data.write("files/save.dat", "hello save")
        data.write("files/slots/slot2.bin", "slot two")
        data.write("shared_prefs/game.xml", "<map><int name=\"gold\" value=\"7\"/></map>")
        data.write("databases/scores.db", "score data")
        data.write("cache/should-not-be-backed-up.tmp", "cache")
        val backupDir = File(root, "backups")

        val result = GameDataBackup.create(
            packageName = "com.example.game",
            dataDir = data,
            backupDir = backupDir,
            now = 1_700_000_000_000L,
        )
        assertEquals(4, result.files)
        assertEquals("com.example.game-1700000000000.zip", result.backup.file.name)
        assertTrue(result.backup.file.isFile)

        val listed = GameDataBackup.list(backupDir, "com.example.game")
        assertEquals(1, listed.size)
        assertEquals(1_700_000_000_000L, listed.single().timestamp)

        // Change and remove files, leave an unrelated cache file around.
        data.write("files/save.dat", "changed")
        File(data, "files/slots/slot2.bin").delete()
        File(data, "shared_prefs/game.xml").delete()
        data.write("cache/extra.tmp", "still here")

        val restored = GameDataBackup.restore(result.backup.file, data)
        assertEquals(4, restored.files)
        assertEquals(0, restored.skipped)
        assertEquals("hello save", File(data, "files/save.dat").readText())
        assertEquals("slot two", File(data, "files/slots/slot2.bin").readText())
        assertTrue(File(data, "shared_prefs/game.xml").isFile)
        assertEquals("score data", File(data, "databases/scores.db").readText())
        assertEquals("still here", File(data, "cache/extra.tmp").readText())
    }

    @Test
    fun emptySavesCreateNoSnapshot() {
        val root = tempDir()
        val data = File(root, "data")
        data.write("cache/only.tmp", "nothing worth keeping")
        val backupDir = File(root, "backups")

        var failed = false
        try {
            GameDataBackup.create("com.example.empty", data, backupDir, now = 1000L)
        } catch (expected: NoGameDataException) {
            failed = true
        }
        assertTrue(failed)
        assertTrue(GameDataBackup.list(backupDir, "com.example.empty").isEmpty())
        assertFalse(File(backupDir, ".com.example.empty-1000.zip.part").exists())
    }

    @Test
    fun restoreRejectsTraversalAndUnknownFolders() {
        val root = tempDir()
        val data = File(root, "data")
        data.mkdirs()
        val backup = File(root, "evil.zip")
        ZipOutputStream(backup.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write("evil".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("/absolute.txt"))
            zip.write("absolute".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("cache/nope.txt"))
            zip.write("cache".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("files/good.txt"))
            zip.write("good".toByteArray())
            zip.closeEntry()
        }

        val restored = GameDataBackup.restore(backup, data)
        assertEquals(1, restored.files)
        assertEquals(3, restored.skipped)
        assertEquals("good", File(data, "files/good.txt").readText())
        assertFalse(File(root, "evil.txt").exists())
        assertFalse(File(root, "absolute.txt").exists())
        assertFalse(File(data, "cache/nope.txt").exists())
    }

    @Test
    fun listKeepsOnlyValidSnapshotsForPackage() {
        val root = tempDir()
        val backupDir = File(root, "backups").apply { mkdirs() }
        File(backupDir, "com.example.a-2000.zip").writeText("a")
        File(backupDir, "com.example.a-3000.zip").writeText("a2")
        File(backupDir, "com.example.a-latest.zip").writeText("bad")
        File(backupDir, "com.example.b-4000.zip").writeText("b")
        File(backupDir, "com.example.a-1000.zip").delete()

        val listed = GameDataBackup.list(backupDir, "com.example.a")
        assertEquals(listOf(3000L, 2000L), listed.map { it.timestamp })
        assertNotNull(GameDataBackup.list(backupDir, "com.example.a").firstOrNull())
    }
}
