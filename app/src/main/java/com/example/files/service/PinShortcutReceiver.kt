package com.example.files.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

class PinShortcutReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val label = intent.getStringExtra(EXTRA_LABEL) ?: "Shortcut"
        _pinnedEvents.tryEmit("Shortcut for \"$label\" added to home screen")
    }

    companion object {
        const val EXTRA_LABEL = "shortcut_label"
        private val _pinnedEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val pinnedEvents: SharedFlow<String> = _pinnedEvents
    }
}
