package com.example.files.domain.model

import kotlinx.serialization.Serializable

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED");

    companion object {
        fun fromLabel(value: String): ThemeMode =
            entries.firstOrNull { it.label.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true) }
                ?: SYSTEM
    }
}

/**
 * Selectable accent presets ported from GorillaGallery so apps share an identical palette.
 */
enum class AccentChoice(val colorArgb: Long) {
    ADAPTIVE(0xFF1F9D5CL),
    RED(0xFFC62828L),
    CRIMSON(0xFFEC5464L),
    ROSE(0xFFD81B60L),
    PURPLE(0xFF8E24AAL),
    DEEP_PURPLE(0xFF5E35B1L),
    INDIGO(0xFF3949ABL),
    BLUE(0xFF1E88E5L),
    SKY_BLUE(0xFF039BE5L),
    CYAN(0xFF00ACC1L),
    ELECTRIC_CYAN(0xFF00E5FFL),
    TEAL(0xFF00897BL),
    GREEN(0xFF43A047L),
    LIGHT_GREEN(0xFF7CB342L),
    LIME(0xFFC0CA33L),
    YELLOW(0xFFFDD835L),
    AMBER(0xFFFFB300L),
    ORANGE(0xFFFB8C00L),
    DEEP_ORANGE(0xFFF4511EL),
    BLUE_GREY(0xFF546E7AL);

    val label: String
        get() = name.lowercase().replace('_', ' ').split(' ')
            .joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

    fun resolveColor(isDark: Boolean): androidx.compose.ui.graphics.Color = when (this) {
        ADAPTIVE -> if (isDark) androidx.compose.ui.graphics.Color(0xFF8FE3B0) else androidx.compose.ui.graphics.Color(0xFF1F9D5C)
        else -> androidx.compose.ui.graphics.Color(colorArgb)
    }

    companion object {
        fun fromName(value: String): AccentChoice =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: ADAPTIVE
    }
}

enum class FolderViewMode(val label: String) {
    LIST("List"),
    GRID("Grid");

    companion object {
        fun fromLabel(value: String): FolderViewMode =
            entries.firstOrNull { it.label.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true) }
                ?: LIST
    }
}

enum class SortField(val label: String) {
    DATE_MODIFIED("Newest date first"),
    DATE_OLDEST("Oldest date first"),
    SIZE("Largest first"),
    SIZE_SMALLEST("Smallest first"),
    NAME("Name A → Z"),
    NAME_DESC("Name Z → A");

    companion object {
        fun fromLabel(value: String): SortField = when {
            value.equals("Date modified", ignoreCase = true) -> DATE_MODIFIED
            value.equals("Size", ignoreCase = true) -> SIZE
            value.equals("Name", ignoreCase = true) -> NAME
            else -> entries.firstOrNull {
                it.label.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            } ?: NAME
        }
    }
}

enum class TrashRetentionDays(val days: Int, val label: String) {
    DAYS_7(7, "7 days"),
    DAYS_14(14, "14 days"),
    DAYS_30(30, "30 days");

    companion object {
        fun fromDays(days: Int): TrashRetentionDays =
            entries.firstOrNull { it.days == days } ?: DAYS_30
    }
}

enum class VaultUnlockMethod(val label: String) {
    BIOMETRIC("Biometric"),
    PIN("PIN");

    companion object {
        fun fromLabel(value: String): VaultUnlockMethod =
            entries.firstOrNull { it.label.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true) }
                ?: BIOMETRIC
    }
}

enum class VaultAutoLock(val timeoutMs: Long, val label: String) {
    IMMEDIATELY(0L, "Immediately"),
    ONE_MINUTE(60_000L, "1 minute"),
    FIVE_MINUTES(300_000L, "5 minutes");

    companion object {
        fun fromTimeout(ms: Long): VaultAutoLock =
            entries.firstOrNull { it.timeoutMs == ms } ?: IMMEDIATELY
    }
}

enum class AppFontStyle(val label: String) {
    DEFAULT("Default"),
    SYSTEM("System"),
    COMIC_SANS("Comic Sans"),
    ZILLA_SLAB("Zilla Slab"),
    JETBRAINS_MONO("JetBrains Mono"),
    SF_PRO("SF Pro"),
    LINOTTE("Linotte");

    companion object {
        fun fromName(name: String?): AppFontStyle =
            entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

enum class BottomBarStyle(val label: String) {
    SPLIT("Split"),
    FULL("Full");

    companion object {
        fun fromName(value: String): BottomBarStyle =
            entries.firstOrNull {
                it.name.equals(value, ignoreCase = true) || it.label.equals(value, ignoreCase = true)
            } ?: SPLIT
    }
}

@Serializable
enum class AppIconPack(val label: String, val aliasClassName: String) {
    DEFAULT("Default", "com.example.files.MainActivityDefault"),
    BLUE("Blue", "com.example.files.MainActivityBlue"),
    YELLOW("Yellow", "com.example.files.MainActivityYellow");

    companion object {
        fun fromName(value: String?): AppIconPack =
            entries.firstOrNull {
                it.name.equals(value, ignoreCase = true) || it.label.equals(value, ignoreCase = true)
            } ?: DEFAULT
    }
}

@Serializable
enum class HomeCardId(val label: String) {
    RECENT_FILES("Recent files"),
    CATEGORIES("Categories"),
    STORAGE("Storage"),
    UTILITIES("Utilities");

    companion object {
        fun normalizeOrder(order: List<HomeCardId>): List<HomeCardId> {
            val seen = LinkedHashSet<HomeCardId>(entries.size)
            order.forEach { seen.add(it) }
            entries.forEach { seen.add(it) }
            return seen.toList()
        }

        fun fromStorageString(raw: String?): List<HomeCardId> {
            if (raw.isNullOrBlank()) return entries.toList()
            val parsed = raw.split(',')
                .mapNotNull { token -> entries.firstOrNull { it.name == token.trim() } }
            return normalizeOrder(parsed)
        }

        fun toStorageString(order: List<HomeCardId>): String =
            normalizeOrder(order).joinToString(",") { it.name }
    }
}

@Serializable
data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: AccentChoice = AccentChoice.ADAPTIVE,
    val fontStyle: AppFontStyle = AppFontStyle.DEFAULT,
    val bottomBarStyle: BottomBarStyle = BottomBarStyle.SPLIT,
    val folderView: FolderViewMode = FolderViewMode.LIST,
    val showHiddenFiles: Boolean = false,
    val sortBy: SortField = SortField.NAME,
    val foldersFirst: Boolean = true,
    val showFileExtensions: Boolean = true,
    val loopVideos: Boolean = false,
    val moveToRecycleBin: Boolean = true,
    val enablePipMode: Boolean = false,
    val showScrollbar: Boolean = false,
    val autoHideBottomBar: Boolean = false,
    val showBottomScrim: Boolean = false,
    val showCreatePill: Boolean = true,
    val keepDeletedDays: TrashRetentionDays = TrashRetentionDays.DAYS_30,
    val showSizesInRecent: Boolean = true,
    val lockApp: Boolean = false,
    val hidePreviewInRecents: Boolean = false,
    val vaultEnabled: Boolean = false,
    val vaultUnlockMethod: VaultUnlockMethod = VaultUnlockMethod.BIOMETRIC,
    val vaultAutoLock: VaultAutoLock = VaultAutoLock.IMMEDIATELY,
    val rootAccess: Boolean = false,
    val mountSystemRw: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val homeCardOrder: List<HomeCardId> = HomeCardId.entries,
    val iconPack: AppIconPack = AppIconPack.DEFAULT
)
