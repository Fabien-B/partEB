package com.eb19.parteb2

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * The launcher icon: V1's green one, or a black & white copy on e-ink screens, where the green turns to a grey
 * that hides the white drawing. Android has no "this screen is black & white" flag: the e-ink tablets the band
 * uses are Onyx Boox. The switch enables one of two launcher entries (AndroidManifest.xml) and only happens when
 * it changes, since launchers redraw their icons when it does.
 */
object LauncherIcon {
    private const val COLOUR = "com.eb19.parteb.MainActivity"
    private const val BW = "com.eb19.parteb2.BwLauncher"

    fun isEink(): Boolean = Build.MANUFACTURER.equals("ONYX", ignoreCase = true) || Build.BRAND.equals("ONYX", ignoreCase = true)

    fun apply(ctx: Context) {
        val bw = isEink()
        set(ctx, BW, bw)
        set(ctx, COLOUR, !bw)
    }

    private fun set(ctx: Context, cls: String, on: Boolean) {
        val pm = ctx.packageManager
        val c = ComponentName(ctx.packageName, cls)
        val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val now = pm.getComponentEnabledSetting(c)
        val isOn = now == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (now == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && cls == COLOUR)
        if (isOn != on) runCatching { pm.setComponentEnabledSetting(c, want, PackageManager.DONT_KILL_APP) }
    }
}
