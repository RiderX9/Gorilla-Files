# Android Platform Limitations & Real App Behavior (`LIMITATIONS.md`)

1. **Clearing Other Apps' Cache & Data Without Root**:
   - Stock Android forbids third-party apps from invoking `CLEAR_APP_USER_DATA` or `DELETE_CACHE_FILES` on other packages.
   - **Behavior**: When **Root access** is enabled, Files runs `pm clear <pkg>` or deletes internal/DE/external cache directories via `libsu` and refreshes `StorageStatsManager`. Without Root, Files states clearly in the confirmation sheet that Android requires using the system App Storage screen and opens `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` (and `StorageManager.ACTION_CLEAR_APP_CACHE` / `ACTION_INTERNAL_STORAGE_SETTINGS` for Clear All Cache), refreshing sizes on return.
2. **Force-Stopping & Disabling System Apps Without Root**:
   - `FORCE_STOP_PACKAGES` and `CHANGE_COMPONENT_ENABLED_STATE` (for third-party/system packages) are privileged permissions.
   - **Behavior**: With Root enabled, Files executes `am force-stop <pkg>` and `pm disable-user --user 0 <pkg>` / `pm enable <pkg>`. Without Root, Files opens `ACTION_APPLICATION_DETAILS_SETTINGS` with honest UI copy.
3. **APK Version Downgrades Without Root**:
   - Stock Android's `PackageInstaller` rejects downgrades (`INSTALL_FAILED_VERSION_DOWNGRADE`) for production-signed apps.
   - **Behavior**: With Root enabled, Files runs `pm install -r -d` via `libsu`. Without Root, the Downgrade sheet warns that Android blocks direct downgrades and offers uninstalling the current version first or proceeding to handle system conflict feedback transparently.
4. **Access to `/Android/data` and `/Android/obb` on Android 11–16**:
   - Even with `MANAGE_EXTERNAL_STORAGE`, Android restricts direct `File` access to `Android/data` and `Android/obb`, and Android 13+ blocks SAF folder grants on those paths.
   - **Behavior**: With Root enabled, Files reads/writes `/data/media/0/Android/data` & `obb` via `libsu`. Without Root, Files attempts SAF tree access on API 30–32 where allowed, and displays an explicit Android platform restriction notice on API 33+ when unreadable.
5. **Read-Only `EROFS` / Shared-Blocks System Partitions (Root)**:
   - On Android 10+ devices using `EROFS` or deduplicated `ext4` dynamic partitions without an overlay module, the Linux kernel rejects `mount -o remount,rw /system`.
   - **Behavior**: Files checks `/proc/mounts` after executing `mount -o remount,rw`; if the partition remains `ro`, the setting reverts immediately and explains why the kernel rejected read-write remounting.
6. **RAR5 & Password-Protected PDFs on Older APIs**:
   - `junrar` supports RAR v1–v4 archives; RAR5 headers are detected and reported clearly with an `"Open with"` option rather than failing silently.
   - `android.graphics.pdf.PdfRenderer` supports `LoadParams` password unlocking on API 35+; on API 26–34, password-protected PDFs are detected cleanly (`SecurityException`) and offer opening in an external PDF reader.
