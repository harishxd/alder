package com.harish.vault

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How the folders on the home screen are drawn. */
enum class Style(val label: String, val about: String) {
    TILES("Tiles", "Folders as colour tiles, side by side"),
    STACK("Stack", "Folders in a pile, with your pages sliding out as you scroll"),
}

enum class Mode(val label: String) { LIGHT("Light"), DARK("Dark"), PHONE("Same as phone") }

/** The look the user picked, remembered between starts and shared by both windows of the app. */
object Look {
    var style by mutableStateOf(Style.TILES); private set
    var mode by mutableStateOf(Mode.PHONE); private set
    private var ready = false

    private fun prefs(ctx: Context) = Library.prefs(ctx)

    fun init(ctx: Context) {
        if (ready) return
        ready = true
        style = runCatching { Style.valueOf(prefs(ctx).getString("style", null)!!) }.getOrDefault(Style.TILES)
        mode = runCatching { Mode.valueOf(prefs(ctx).getString("mode", null)!!) }.getOrDefault(Mode.PHONE)
    }

    fun choose(ctx: Context, s: Style) {
        style = s
        prefs(ctx).edit().putString("style", s.name).apply()
    }

    fun choose(ctx: Context, m: Mode) {
        mode = m
        prefs(ctx).edit().putString("mode", m.name).apply()
        // Tells Android too, so the start-up screen has the right colour (Android 12+).
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
            when (m) {
                Mode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                Mode.DARK -> UiModeManager.MODE_NIGHT_YES
                Mode.PHONE -> UiModeManager.MODE_NIGHT_AUTO
            },
        )
    }
}
