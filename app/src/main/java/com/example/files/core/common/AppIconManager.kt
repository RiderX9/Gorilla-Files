package com.example.files.core.common

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.example.files.domain.model.AppIconPack

object AppIconManager {
    fun getActiveIconPack(context: Context): AppIconPack {
        val pm = context.packageManager
        val packageName = context.packageName
        return AppIconPack.entries.firstOrNull { pack ->
            val component = ComponentName(packageName, pack.aliasClassName)
            pm.getComponentEnabledSetting(component) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } ?: AppIconPack.DEFAULT
    }

    fun applyIconPack(context: Context, selected: AppIconPack) {
        val pm = context.packageManager
        val packageName = context.packageName
        AppIconPack.entries.forEach { pack ->
            val component = ComponentName(packageName, pack.aliasClassName)
            val targetState = if (pack == selected) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            if (pm.getComponentEnabledSetting(component) != targetState) {
                pm.setComponentEnabledSetting(
                    component,
                    targetState,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }
}
