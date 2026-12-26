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

/** The colour themes. All of them have a light and a dark side (see ui/Palettes.kt). */
enum class Palette(val label: String) {
    ALDER("Alder"), CRIMSON("Crimson"), ROSE("Rosé Pine"), CATPPUCCIN("Catppuccin"), GRUVBOX("Gruvbox"),
    KANAGAWA("Kanagawa"), NORD("Nord"), TOKYO("Tokyo Night"), MIDNIGHT("Midnight"),
}

enum class Mode(val label: String) { LIGHT("Light"), DARK("Dark"), PHONE("Same as phone") }

/** The look the user picked, remembered between starts and shared by both windows of the app. */
object Look {
    var style by mutableStateOf(Style.TILES); private set
    var mode by mutableStateOf(Mode.PHONE); private set
    var palette by mutableStateOf(Palette.ALDER); private set
    /** Folders as a list instead of big pages. */
    var rows by mutableStateOf(false); private set
    private var ready = false

    private fun prefs(ctx: Context) = Library.prefs(ctx)

    fun init(ctx: Context) {
        if (ready) return
        ready = true
        style = runCatching { Style.valueOf(prefs(ctx).getString("style", null)!!) }.getOrDefault(Style.TILES)
        palette = runCatching { Palette.valueOf(prefs(ctx).getString("palette", null)!!) }.getOrDefault(Palette.ALDER)
        rows = prefs(ctx).getBoolean("rows", false)
        mode = runCatching { Mode.valueOf(prefs(ctx).getString("mode", null)!!) }.getOrDefault(Mode.PHONE)
    }

    fun chooseRows(ctx: Context, on: Boolean) {
        rows = on
        prefs(ctx).edit().putBoolean("rows", on).apply()
    }

    fun choose(ctx: Context, p: Palette) {
        palette = p
        prefs(ctx).edit().putString("palette", p.name).apply()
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
