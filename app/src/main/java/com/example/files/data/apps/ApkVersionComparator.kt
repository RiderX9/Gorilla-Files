package com.example.files.data.apps

import com.example.files.domain.model.ApkInstallScenario
import java.math.BigInteger

object ApkVersionComparator {

    fun determineScenario(newVersionCode: Long, installedVersionCode: Long?): ApkInstallScenario {
        if (installedVersionCode == null) return ApkInstallScenario.INSTALL
        return when {
            newVersionCode > installedVersionCode -> ApkInstallScenario.UPDATE
            newVersionCode == installedVersionCode -> ApkInstallScenario.REINSTALL
            else -> ApkInstallScenario.DOWNGRADE
        }
    }

    /**
     * Compares two human-readable version strings (e.g. "2.10.1-beta.2" vs "2.2.0").
     * Splits on '.' and '-', comparing numeric segments numerically and falling back
     * to case-insensitive lexical comparison for pre-release / alphanumeric segments.
     */
    fun compareVersionStrings(a: String, b: String): Int {
        val cleanA = a.trim()
        val cleanB = b.trim()
        if (cleanA == cleanB) return 0
        if (cleanA.isEmpty()) return -1
        if (cleanB.isEmpty()) return 1

        val tokensA = tokenize(cleanA)
        val tokensB = tokenize(cleanB)
        val maxLen = maxOf(tokensA.size, tokensB.size)

        for (i in 0 until maxLen) {
            val tokA = tokensA.getOrNull(i)
            val tokB = tokensB.getOrNull(i)

            if (tokA != null && tokB != null) {
                val cmp = compareSegments(tokA.value, tokB.value)
                if (cmp != 0) return cmp
            } else if (tokA == null && tokB != null) {
                val numB = tokB.value.toBigIntegerOrNull()
                if (numB != null) {
                    if (numB > BigInteger.ZERO) return -1
                } else {
                    // A hyphen-prefixed non-numeric suffix (e.g. "-alpha", "-rc1") is a pre-release
                    // of the preceding version, so "1.0.0" > "1.0.0-beta".
                    return if (tokB.separator == '-') 1 else -1
                }
            } else if (tokA != null && tokB == null) {
                val numA = tokA.value.toBigIntegerOrNull()
                if (numA != null) {
                    if (numA > BigInteger.ZERO) return 1
                } else {
                    return if (tokA.separator == '-') -1 else 1
                }
            }
        }
        return 0
    }

    private data class VersionToken(
        val separator: Char,
        val value: String
    )

    private fun tokenize(version: String): List<VersionToken> {
        val result = ArrayList<VersionToken>(4)
        var currentSeparator = '.'
        val sb = StringBuilder()
        for (ch in version) {
            if (ch == '.' || ch == '-') {
                result.add(VersionToken(currentSeparator, sb.toString()))
                sb.setLength(0)
                currentSeparator = ch
            } else {
                sb.append(ch)
            }
        }
        result.add(VersionToken(currentSeparator, sb.toString()))
        return result
    }

    private fun compareSegments(segA: String, segB: String): Int {
        if (segA == segB) return 0
        val numA = segA.toBigIntegerOrNull()
        val numB = segB.toBigIntegerOrNull()
        if (numA != null && numB != null) {
            return numA.compareTo(numB)
        }
        // Handle leading digits inside alphanumeric segments like "rc2" vs "rc10" or "1a" vs "2a"
        val lexIgnoreCase = naturalAlphaNumericCompare(segA, segB)
        if (lexIgnoreCase != 0) return lexIgnoreCase
        return segA.compareTo(segB).coerceIn(-1, 1)
    }

    private fun naturalAlphaNumericCompare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        while (ia < a.length && ib < b.length) {
            val ca = a[ia]
            val cb = b[ib]
            if (ca.isDigit() && cb.isDigit()) {
                val startA = ia
                while (ia < a.length && a[ia].isDigit()) ia++
                val startB = ib
                while (ib < b.length && b[ib].isDigit()) ib++
                val numA = a.substring(startA, ia).toBigInteger()
                val numB = b.substring(startB, ib).toBigInteger()
                val cmp = numA.compareTo(numB)
                if (cmp != 0) return cmp
            } else {
                val la = ca.lowercaseChar()
                val lb = cb.lowercaseChar()
                if (la != lb) return la.compareTo(lb).coerceIn(-1, 1)
                ia++
                ib++
            }
        }
        return (a.length - ia).compareTo(b.length - ib)
    }
}
