package com.autodj.dj

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock

/**
 * Keeps the processor and Wi-Fi on for as long as a set plays. The decks only hold the processor while
 * they have sound: one that lost its connection lets go, and with the screen off the phone would fall
 * asleep before the engine could open the song again.
 */
class StayAwake(context: Context) {
    private val cpu = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BPM.ai:mix").apply { setReferenceCounted(false) }

    @Suppress("DEPRECATION")
    private val wifi = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
        ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "BPM.ai:mix")?.apply { setReferenceCounted(false) }
    private var held = false

    fun hold(on: Boolean) {
        if (on == held) return
        held = on
        if (on) {
            cpu.acquire()
            runCatching { wifi?.acquire() }
        } else {
            cpu.release()
            runCatching { wifi?.release() }
        }
    }
}

private var askedAt = 0L
private var answer = true

/** Whether the phone has a connection to the internet, asked at most once a second. Assumes so when it can't tell. Main thread. */
fun online(context: Context): Boolean {
    val now = SystemClock.elapsedRealtime()
    if (askedAt != 0L && now - askedAt < 1000) return answer
    askedAt = now
    answer = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)
    return answer
}

/** How a deck in trouble is treated: opened again after a while, or given up. */
object Patience {
    const val TRIES = 5
    const val TRIES_IF_MANY_FAIL = 9

    /** A song from the internet may stop to load for this long; a file has no reason to. */
    const val STREAM_STALL_MS = 15_000L

    /** How long to wait before try number [n] (0 is the first): quick at first, then every half a minute. */
    fun waitMs(n: Int) = (1000L shl n.coerceIn(0, 5)).coerceAtMost(30_000L)

    /** Offline a song is never at fault. Songs failing one after another probably aren't either: that is the connection. */
    fun giveUp(streamed: Boolean, online: Boolean, tries: Int, failedInARow: Int) = when {
        !streamed -> tries >= 1
        !online -> false
        failedInARow >= 3 -> tries >= TRIES_IF_MANY_FAIL
        else -> tries >= TRIES
    }

    /** The longest silence a set waits through before it pauses. */
    const val LONGEST_WAIT_MS = 30 * 60_000L
}

/**
 * Why the music last stopped by itself, for Settings. The phone doesn't say when it closes an app, so a
 * mark is left while a set plays; finding it at the next launch means the app was closed mid-set.
 */
object LastStop {
    private fun prefs(context: Context) = context.getSharedPreferences("last_stop", 0)

    fun playing(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("playing", on).apply()
    }

    fun note(context: Context, why: String) {
        prefs(context).edit().putString("why", why).putLong("at", System.currentTimeMillis()).apply()
    }

    /** At launch, before anything plays. */
    fun check(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean("playing", false)) return
        p.edit().putBoolean("playing", false).apply()
        val exit = if (Build.VERSION.SDK_INT < 30) null else runCatching {
            context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
        }.getOrNull()
        val why = if (exit == null || Build.VERSION.SDK_INT < 30) "The phone closed BPM.ai" else when (exit.reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> "The phone ran out of memory and closed BPM.ai"
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "BPM.ai crashed (${exit.description ?: "no details"})"
            ApplicationExitInfo.REASON_ANR -> "BPM.ai stopped responding"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "The phone closed BPM.ai for using too much power"
            ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED -> "BPM.ai was closed or updated"
            else -> "The phone closed BPM.ai (reason ${exit.reason}${exit.description?.let { ": $it" } ?: ""})"
        }
        p.edit().putString("why", why).putLong("at", exit?.timestamp ?: System.currentTimeMillis()).apply()
    }

    fun last(context: Context): Pair<String, Long>? = prefs(context).let { p -> p.getString("why", null)?.let { it to p.getLong("at", 0) } }
}
