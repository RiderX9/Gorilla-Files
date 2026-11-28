package com.example.files

import com.example.files.data.apps.ApkVersionComparator
import com.example.files.data.repository.ConflictNameResolver
import com.example.files.domain.model.ApkInstallScenario
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ConflictAndVersionTest {

    @Test
    fun `uniqueName generates non-colliding filename with parenthesized counter`() {
        val existing = setOf("photo.jpg", "photo (1).jpg")
        val unique = ConflictNameResolver.uniqueName(existing, "photo.jpg", false)

        assertEquals("photo (2).jpg", unique)
    }

    @Test
    fun `uniqueName generates non-colliding folder name starting at 2`() {
        val existing = setOf("Documents")
        val unique = ConflictNameResolver.uniqueName(existing, "Documents", true)

        assertEquals("Documents (2)", unique)
    }

    @Test
    fun `uniqueName keeps original name when no conflict exists`() {
        val existing = setOf("photo1.jpg", "other.png")
        val unique = ConflictNameResolver.uniqueName(existing, "new_photo.jpg", false)

        assertEquals("new_photo.jpg", unique)
    }

    @Test
    fun `apk version scenario detects update correctly`() {
        val scenario = ApkVersionComparator.determineScenario(newVersionCode = 200L, installedVersionCode = 100L)
        assertEquals(ApkInstallScenario.UPDATE, scenario)
    }

    @Test
    fun `apk version scenario detects downgrade correctly`() {
        val scenario = ApkVersionComparator.determineScenario(newVersionCode = 100L, installedVersionCode = 200L)
        assertEquals(ApkInstallScenario.DOWNGRADE, scenario)
    }

    @Test
    fun `apk version scenario detects new install when no app installed`() {
        val scenario = ApkVersionComparator.determineScenario(newVersionCode = 100L, installedVersionCode = null)
        assertEquals(ApkInstallScenario.INSTALL, scenario)
    }
}
