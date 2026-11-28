package com.example.files.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.files.domain.model.*
import com.example.files.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "files_settings")

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : SettingsRepository {

    private object Keys {
        val THEME = stringPreferencesKey("theme")
        val ACCENT = stringPreferencesKey("accent")
        val FONT_STYLE = stringPreferencesKey("font_style")
        val BOTTOM_BAR_STYLE = stringPreferencesKey("bottom_bar_style")
        val FOLDER_VIEW = stringPreferencesKey("folder_view")
        val SHOW_HIDDEN = booleanPreferencesKey("show_hidden_files")
        val SORT_BY = stringPreferencesKey("sort_by")
        val FOLDERS_FIRST = booleanPreferencesKey("folders_first")
        val SHOW_EXTENSIONS = booleanPreferencesKey("show_file_extensions")
        val LOOP_VIDEOS = booleanPreferencesKey("loop_videos")
        val MOVE_TO_RECYCLE_BIN = booleanPreferencesKey("move_to_recycle_bin")
        val ENABLE_PIP_MODE = booleanPreferencesKey("enable_pip_mode")
        val SHOW_SCROLLBAR = booleanPreferencesKey("show_scrollbar")
        val AUTO_HIDE_BOTTOM_BAR = booleanPreferencesKey("auto_hide_bottom_bar")
        val SHOW_BOTTOM_SCRIM = booleanPreferencesKey("show_bottom_scrim")
        val SHOW_CREATE_PILL = booleanPreferencesKey("show_create_pill")
        val KEEP_DELETED_DAYS = intPreferencesKey("keep_deleted_days")
        val SHOW_SIZES_RECENT = booleanPreferencesKey("show_sizes_in_recent")
        val LOCK_APP = booleanPreferencesKey("lock_app")
        val HIDE_PREVIEW = booleanPreferencesKey("hide_preview_in_recents")
        val VAULT_ENABLED = booleanPreferencesKey("vault_enabled")
        val VAULT_METHOD = stringPreferencesKey("vault_unlock_method")
        val VAULT_AUTOLOCK_MS = longPreferencesKey("vault_autolock_ms")
        val ROOT_ACCESS = booleanPreferencesKey("root_access")
        val MOUNT_SYSTEM_RW = booleanPreferencesKey("mount_system_rw")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_completed")
        val HOME_CARD_ORDER = stringPreferencesKey("home_card_order")
        val ICON_PACK = stringPreferencesKey("icon_pack")
    }

    override val settings: Flow<AppSettings> = context.settingsDataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
            val rootEnabled = prefs[Keys.ROOT_ACCESS] ?: false
            AppSettings(
                theme = ThemeMode.fromLabel(prefs[Keys.THEME] ?: ThemeMode.SYSTEM.label),
                accent = AccentChoice.fromName(prefs[Keys.ACCENT] ?: AccentChoice.ADAPTIVE.name),
                fontStyle = AppFontStyle.fromName(prefs[Keys.FONT_STYLE]),
                bottomBarStyle = BottomBarStyle.fromName(
                    prefs[Keys.BOTTOM_BAR_STYLE] ?: BottomBarStyle.SPLIT.name
                ),
                folderView = FolderViewMode.fromLabel(prefs[Keys.FOLDER_VIEW] ?: FolderViewMode.LIST.label),
                showHiddenFiles = prefs[Keys.SHOW_HIDDEN] ?: false,
                sortBy = SortField.fromLabel(prefs[Keys.SORT_BY] ?: SortField.NAME.label),
                foldersFirst = prefs[Keys.FOLDERS_FIRST] ?: true,
                showFileExtensions = prefs[Keys.SHOW_EXTENSIONS] ?: true,
                loopVideos = prefs[Keys.LOOP_VIDEOS] ?: false,
                moveToRecycleBin = prefs[Keys.MOVE_TO_RECYCLE_BIN] ?: true,
                enablePipMode = prefs[Keys.ENABLE_PIP_MODE] ?: false,
                showScrollbar = prefs[Keys.SHOW_SCROLLBAR] ?: false,
                autoHideBottomBar = prefs[Keys.AUTO_HIDE_BOTTOM_BAR] ?: false,
                showBottomScrim = prefs[Keys.SHOW_BOTTOM_SCRIM] ?: false,
                showCreatePill = prefs[Keys.SHOW_CREATE_PILL] ?: true,
                keepDeletedDays = TrashRetentionDays.fromDays(prefs[Keys.KEEP_DELETED_DAYS] ?: 30),
                showSizesInRecent = prefs[Keys.SHOW_SIZES_RECENT] ?: true,
                lockApp = prefs[Keys.LOCK_APP] ?: false,
                hidePreviewInRecents = prefs[Keys.HIDE_PREVIEW] ?: false,
                vaultEnabled = prefs[Keys.VAULT_ENABLED] ?: false,
                vaultUnlockMethod = VaultUnlockMethod.fromLabel(
                    prefs[Keys.VAULT_METHOD] ?: VaultUnlockMethod.BIOMETRIC.label
                ),
                vaultAutoLock = VaultAutoLock.fromTimeout(prefs[Keys.VAULT_AUTOLOCK_MS] ?: 0L),
                rootAccess = rootEnabled,
                mountSystemRw = if (rootEnabled) (prefs[Keys.MOUNT_SYSTEM_RW] ?: false) else false,
                onboardingCompleted = prefs[Keys.ONBOARDING_DONE] ?: false,
                homeCardOrder = HomeCardId.fromStorageString(prefs[Keys.HOME_CARD_ORDER]),
                iconPack = AppIconPack.fromName(prefs[Keys.ICON_PACK])
            )
        }

    override suspend fun getSnapshot(): AppSettings = settings.first()

    override suspend fun setTheme(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME] = mode.label }
    }

    override suspend fun setAccent(accent: AccentChoice) {
        context.settingsDataStore.edit { it[Keys.ACCENT] = accent.name }
    }

    override suspend fun setFontStyle(style: AppFontStyle) {
        context.settingsDataStore.edit { it[Keys.FONT_STYLE] = style.name }
    }

    override suspend fun setBottomBarStyle(style: BottomBarStyle) {
        context.settingsDataStore.edit { it[Keys.BOTTOM_BAR_STYLE] = style.name }
    }

    override suspend fun setFolderView(mode: FolderViewMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.FOLDER_VIEW] = mode.label
            prefs.asMap().keys
                .filter { it.name.startsWith("view_override_") }
                .forEach { prefs.remove(it) }
        }
    }

    override fun observeScopedFolderView(scopeKey: String): Flow<FolderViewMode?> {
        val key = stringPreferencesKey("view_override_$scopeKey")
        return context.settingsDataStore.data
            .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
            .map { prefs -> prefs[key]?.let(FolderViewMode::fromLabel) }
    }

    override suspend fun setScopedFolderView(scopeKey: String, mode: FolderViewMode) {
        val key = stringPreferencesKey("view_override_$scopeKey")
        context.settingsDataStore.edit { it[key] = mode.label }
    }

    override suspend fun setShowHiddenFiles(show: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_HIDDEN] = show }
    }

    override suspend fun setSortBy(field: SortField) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SORT_BY] = field.label
            prefs.asMap().keys
                .filter { it.name.startsWith("sort_override_") }
                .forEach { prefs.remove(it) }
        }
    }

    override fun observeScopedSortBy(scopeKey: String): Flow<SortField?> {
        val key = stringPreferencesKey("sort_override_$scopeKey")
        return context.settingsDataStore.data
            .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
            .map { prefs -> prefs[key]?.let(SortField::fromLabel) }
    }

    override suspend fun setScopedSortBy(scopeKey: String, field: SortField) {
        val key = stringPreferencesKey("sort_override_$scopeKey")
        context.settingsDataStore.edit { it[key] = field.label }
    }

    override suspend fun setFoldersFirst(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.FOLDERS_FIRST] = enabled }
    }

    override suspend fun setShowFileExtensions(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_EXTENSIONS] = enabled }
    }

    override suspend fun setShowCreatePill(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_CREATE_PILL] = enabled }
    }

    override suspend fun setLoopVideos(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.LOOP_VIDEOS] = enabled }
    }

    override suspend fun setMoveToRecycleBin(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.MOVE_TO_RECYCLE_BIN] = enabled }
    }

    override suspend fun setEnablePipMode(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.ENABLE_PIP_MODE] = enabled }
    }

    override suspend fun setShowScrollbar(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_SCROLLBAR] = enabled }
    }

    override suspend fun setAutoHideBottomBar(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_HIDE_BOTTOM_BAR] = enabled }
    }

    override suspend fun setShowBottomScrim(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_BOTTOM_SCRIM] = enabled }
    }

    override suspend fun setKeepDeletedDays(days: TrashRetentionDays) {
        context.settingsDataStore.edit { it[Keys.KEEP_DELETED_DAYS] = days.days }
    }

    override suspend fun setShowSizesInRecent(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_SIZES_RECENT] = enabled }
    }

    override suspend fun setLockApp(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.LOCK_APP] = enabled }
    }

    override suspend fun setHidePreviewInRecents(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.HIDE_PREVIEW] = enabled }
    }

    override suspend fun setVaultEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.VAULT_ENABLED] = enabled }
    }

    override suspend fun setVaultUnlockMethod(method: VaultUnlockMethod) {
        context.settingsDataStore.edit { it[Keys.VAULT_METHOD] = method.label }
    }

    override suspend fun setVaultAutoLock(autoLock: VaultAutoLock) {
        context.settingsDataStore.edit { it[Keys.VAULT_AUTOLOCK_MS] = autoLock.timeoutMs }
    }

    override suspend fun setRootAccess(enabled: Boolean) {
        context.settingsDataStore.edit {
            it[Keys.ROOT_ACCESS] = enabled
            if (!enabled) {
                it[Keys.MOUNT_SYSTEM_RW] = false
            }
        }
    }

    override suspend fun setMountSystemRw(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.MOUNT_SYSTEM_RW] = enabled }
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        context.settingsDataStore.edit { it[Keys.ONBOARDING_DONE] = completed }
    }

    override suspend fun setHomeCardOrder(order: List<HomeCardId>) {
        context.settingsDataStore.edit {
            it[Keys.HOME_CARD_ORDER] = HomeCardId.toStorageString(order)
        }
    }

    override suspend fun setIconPack(iconPack: AppIconPack) {
        context.settingsDataStore.edit {
            it[Keys.ICON_PACK] = iconPack.name
        }
    }
}
