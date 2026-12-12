package app.zapfile.ui.design

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** How much glass this phone gets right now. */
enum class GlassLevel {
    /** Android 13 and newer: blur plus a soft glowing edge drawn by a small GPU shader. */
    FULL,
    /** Android 12: blur only (frosted glass). */
    BLUR,
    /** Android 8 to 11, low-memory phones, Battery Saver, or "Reduce transparency and motion": solid, slightly see-through panels. */
    SOLID,
}

/** What the screens may use. Read it with [LocalEffects]. */
@Immutable
data class Effects(
    val glass: GlassLevel,
    /** Fewer and shorter animations: on when the phone's "Remove animations" is on, or the Settings switch. */
    val reduceMotion: Boolean,
    /** Light taps on presses. Android's own vibration setting still applies on top. */
    val haptics: Boolean = true,
    /** Why effects were turned down, for testing (for example "battery saver"). */
    val reason: String = "",
) {
    val edgeGlow: Boolean get() = glass == GlassLevel.FULL
    val blur: Boolean get() = glass != GlassLevel.SOLID
}

val LocalEffects = staticCompositionLocalOf { Effects(GlassLevel.SOLID, reduceMotion = false) }

/** Decides the effects from the Android version, the phone's memory, Battery Saver, the animation setting and the app's own switch. */
object EffectsPolicy {

    /** Phones with this little memory per app get solid panels. Blur needs extra graphics memory. */
    private const val LOW_MEMORY_CLASS_MB = 128

    fun decide(
        sdk: Int,
        lowMemory: Boolean,
        batterySaver: Boolean,
        animationsOff: Boolean,
        userReduce: Boolean,
    ): Effects {
        val byVersion = when {
            sdk >= Build.VERSION_CODES.TIRAMISU -> GlassLevel.FULL
            sdk >= Build.VERSION_CODES.S -> GlassLevel.BLUR
            else -> GlassLevel.SOLID
        }
        val reason = when {
            userReduce -> "settings switch"
            batterySaver -> "battery saver"
            lowMemory -> "low memory"
            byVersion == GlassLevel.SOLID -> "android version"
            else -> ""
        }
        val glass = if (userReduce || batterySaver || lowMemory) GlassLevel.SOLID else byVersion
        return Effects(glass = glass, reduceMotion = userReduce || animationsOff, reason = reason)
    }

    fun isLowMemory(context: Context): Boolean {
        val am = context.getSystemService(ActivityManager::class.java) ?: return false
        return am.isLowRamDevice || am.memoryClass <= LOW_MEMORY_CLASS_MB
    }

    fun isBatterySaver(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true

    fun animationsOff(context: Context): Boolean =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}

/**
 * The effects for this phone, kept up to date while the app is open:
 * switching Battery Saver or "Remove animations" changes them at once.
 */
@Composable
fun rememberEffects(userReduce: Boolean): Effects {
    val context = LocalContext.current
    val lowMemory = remember { EffectsPolicy.isLowMemory(context) }
    var batterySaver by remember { mutableStateOf(EffectsPolicy.isBatterySaver(context)) }
    var animationsOff by remember { mutableStateOf(EffectsPolicy.animationsOff(context)) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                batterySaver = EffectsPolicy.isBatterySaver(context)
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                animationsOff = EffectsPolicy.animationsOff(context)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer,
        )
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
            context.contentResolver.unregisterContentObserver(observer)
        }
    }
    return remember(lowMemory, batterySaver, animationsOff, userReduce) {
        EffectsPolicy.decide(Build.VERSION.SDK_INT, lowMemory, batterySaver, animationsOff, userReduce)
    }
}
