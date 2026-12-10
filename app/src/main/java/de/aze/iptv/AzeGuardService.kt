package de.aze.iptv

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent

/**
 * waipu-Wächter für den waipu.tv 4K Stick (kein Root nötig).
 * Die waipu-App startet sich dort beim Einschalten selbst und lässt sich nicht abschalten.
 * Als Bedienungshilfe wird dieser Dienst von Android bei jedem Start automatisch eingeschaltet:
 *  - Kommt waipu nach vorne: Autostart an → Aze-IPTV öffnen, sonst → Startbildschirm (z. B. Projectivy).
 *  - Kurz nach dem Einschalten und Autostart an → Aze-IPTV öffnen.
 * Aktivieren einmalig in den Bedienungshilfen oder per ADB (siehe Einstellungen → Autostart).
 */
class AzeGuardService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var lastAction = 0L

    private fun autostart() =
        getSharedPreferences("aze", Context.MODE_PRIVATE).getBoolean("autostart", false)

    private fun openAze() = runCatching {
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        )
    }

    private fun leaveWaipu() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAction < 800) {
            // waipu hat sich gleich wieder nach vorne gesetzt → kurz danach nochmal
            main.removeCallbacksAndMessages(RETRY)
            main.postAtTime({ lastAction = 0; leaveWaipu() }, RETRY, SystemClock.uptimeMillis() + 900)
            return
        }
        lastAction = now
        if (autostart()) openAze() else performGlobalAction(GLOBAL_ACTION_HOME)
    }

    override fun onServiceConnected() {
        // Nur direkt nach dem Einschalten (nicht beim Aktivieren oder nach einem App-Update)
        if (SystemClock.elapsedRealtime() < 3 * 60_000L && autostart()) {
            main.postDelayed({ openAze() }, 4000)
        }
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (e.packageName?.toString() != WAIPU) return
        leaveWaipu()
    }

    override fun onInterrupt() {}

    companion object {
        const val WAIPU = "de.exaring.waipu"
        private val RETRY = Any()

        /** Ist der Wächter in den Bedienungshilfen eingeschaltet? */
        fun isEnabled(ctx: Context): Boolean {
            val list = android.provider.Settings.Secure.getString(
                ctx.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return list.split(':').any { it.startsWith(ctx.packageName + "/") && it.endsWith("AzeGuardService") }
        }

        /** Läuft die App auf einem Gerät mit waipu.tv-App (z. B. waipu.tv 4K Stick)? */
        fun waipuInstalled(ctx: Context): Boolean =
            runCatching { ctx.packageManager.getPackageInfo(WAIPU, 0); true }.getOrDefault(false)
    }
}
