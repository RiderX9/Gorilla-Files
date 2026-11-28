package com.example.files

import com.example.files.data.archive.ZipSlipGuard
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ZipSlipGuardTest {

    @Test
    fun `valid relative path resolves safely inside destination directory`(@TempDir tempDir: File) {
        val entry = "subfolder/image.png"
        val resolved = ZipSlipGuard.resolveSafeEntryFile(tempDir, entry)

        assertEquals(File(tempDir, "subfolder/image.png").canonicalPath, resolved.canonicalPath)
        assertTrue(resolved.canonicalPath.startsWith(tempDir.canonicalPath))
    }

    @Test
    fun `relative traversal with dot dot throws SecurityException`(@TempDir tempDir: File) {
        val traversalEntry = "../../etc/passwd"
        assertThrows(SecurityException::class.java) {
            ZipSlipGuard.resolveSafeEntryFile(tempDir, traversalEntry)
        }
    }

    @Test
    fun `absolute path starting with slash throws SecurityException`(@TempDir tempDir: File) {
        val absoluteEntry = "/system/bin/sh"
        assertThrows(SecurityException::class.java) {
            ZipSlipGuard.resolveSafeEntryFile(tempDir, absoluteEntry)
        }
    }

    @Test
    fun `windows drive path throws SecurityException`(@TempDir tempDir: File) {
        val windowsEntry = "C:\\Windows\\System32\\calc.exe"
        assertThrows(SecurityException::class.java) {
            ZipSlipGuard.resolveSafeEntryFile(tempDir, windowsEntry)
        }
    }

    @Test
    fun `entry containing null byte throws SecurityException`(@TempDir tempDir: File) {
        val nullByteEntry = "malicious\u0000file.txt"
        assertThrows(SecurityException::class.java) {
            ZipSlipGuard.resolveSafeEntryFile(tempDir, nullByteEntry)
        }
    }
}
