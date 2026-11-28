package com.example.files.data.archive

import java.io.File

object ZipSlipGuard {

    fun resolveSafeEntryFile(destinationDir: File, rawEntryName: String): File {
        if (rawEntryName.isBlank() || rawEntryName.indexOf('\u0000') >= 0) {
            throw SecurityException("Blocked Zip-Slip path traversal: $rawEntryName")
        }

        val normalized = rawEntryName.replace('\\', '/')
        val strippedLeading = normalized.trimStart('/')

        // Block leading root paths ("/etc/passwd", "\\Windows") and Windows drive prefixes ("C:...")
        if (normalized.startsWith("/") ||
            hasWindowsDrivePrefix(normalized) ||
            hasWindowsDrivePrefix(strippedLeading)
        ) {
            throw SecurityException("Blocked Zip-Slip path traversal: $rawEntryName")
        }

        val destCanonical = try {
            destinationDir.canonicalFile
        } catch (e: Exception) {
            throw SecurityException("Blocked Zip-Slip path traversal: $rawEntryName")
        }

        val candidateCanonical = try {
            File(destCanonical, normalized).canonicalFile
        } catch (e: Exception) {
            throw SecurityException("Blocked Zip-Slip path traversal: $rawEntryName")
        }

        val destPath = destCanonical.path
        val destPrefix = if (destPath.endsWith(File.separator)) {
            destPath
        } else {
            destPath + File.separator
        }
        val candidatePath = candidateCanonical.path

        if (candidatePath != destPath && !candidatePath.startsWith(destPrefix)) {
            throw SecurityException("Blocked Zip-Slip path traversal: $rawEntryName")
        }

        return candidateCanonical
    }

    private fun hasWindowsDrivePrefix(path: String): Boolean {
        return path.length >= 2 && path[0].isLetter() && path[1] == ':'
    }
}
