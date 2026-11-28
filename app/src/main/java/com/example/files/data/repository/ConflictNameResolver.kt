package com.example.files.data.repository

import java.util.Locale

object ConflictNameResolver {

    private val compoundExtensions = listOf(".tar.gz", ".tar.bz2", ".tar.xz")
    private val trailingCopyIndexRegex = Regex("""^(.*) \((\d+)\)$""")

    /**
     * Generates a deterministic non-colliding filename inside a directory.
     * - Case-insensitive collision detection against [existingNames].
     * - For files: produces `"stem (1).ext"`, `"stem (2).ext"`, ...
     * - For directories: produces `"Folder (2)"`, `"Folder (3)"`, ...
     */
    fun uniqueName(
        existingNames: Collection<String>,
        originalName: String,
        isDirectory: Boolean
    ): String {
        val trimmedOriginal = originalName.trim().ifEmpty {
            if (isDirectory) "New folder" else "Untitled"
        }
        val existingLower = existingNames.mapTo(HashSet(existingNames.size * 2)) {
            it.lowercase(Locale.ROOT)
        }

        if (trimmedOriginal.lowercase(Locale.ROOT) !in existingLower) {
            return trimmedOriginal
        }

        val (rawStem, extensionSuffix) = splitStemAndExtension(trimmedOriginal, isDirectory)
        val match = trailingCopyIndexRegex.matchEntire(rawStem)
        val baseStem: String
        var counter: Int

        if (match != null) {
            baseStem = match.groupValues[1]
            val existingNumber = match.groupValues[2].toIntOrNull() ?: if (isDirectory) 1 else 0
            counter = (existingNumber + 1).coerceAtLeast(if (isDirectory) 2 else 1)
        } else {
            baseStem = rawStem
            counter = if (isDirectory) 2 else 1
        }

        while (true) {
            val candidate = "$baseStem ($counter)$extensionSuffix"
            if (candidate.lowercase(Locale.ROOT) !in existingLower) {
                return candidate
            }
            counter++
        }
    }

    private fun splitStemAndExtension(name: String, isDirectory: Boolean): Pair<String, String> {
        if (isDirectory) return name to ""

        val lower = name.lowercase(Locale.ROOT)
        for (compound in compoundExtensions) {
            if (lower.endsWith(compound) && name.length > compound.length) {
                val splitAt = name.length - compound.length
                val stem = name.substring(0, splitAt)
                if (stem.isNotEmpty() && stem != ".") {
                    return stem to name.substring(splitAt)
                }
            }
        }

        val dotIndex = name.lastIndexOf('.')
        // Keep leading dot on hidden dotfiles (e.g. ".gitignore" -> stem=".gitignore", ext="")
        return if (dotIndex > 0 && dotIndex < name.length - 1) {
            name.substring(0, dotIndex) to name.substring(dotIndex)
        } else {
            name to ""
        }
    }
}
