package com.example.gymtracker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.graphics.drawable.Icon
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.*
import kotlin.coroutines.resume

object TimerManager {
    var timerRemaining = mutableIntStateOf(0)
    var timerTotal = mutableIntStateOf(0)
    var isTimerRunning = mutableStateOf(false)
    var isTimerMuted = mutableStateOf(false)

    var targetEndTimeMs = mutableLongStateOf(0L)
    private var timerJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val timerLock = Any()

    private const val NOTIF_ID = 999
    private const val FINISH_ALARM_ID = 1001
    private const val CHANNEL_ID_ALERT = "timer_channel_alert"
    private const val CHANNEL_ID_VIBRATE = "timer_channel_vibrate"
    /** Silent channel for the countdown: only the end of the rest may alert. */
    private const val CHANNEL_ID_PROGRESS = "timer_channel_progress"
    /** HyperOS islands do not animate the Android chronometer: they need one update per second. */
    private val needsPerSecondNotification: Boolean = Build.MANUFACTURER.lowercase(Locale.ROOT) in setOf("xiaomi", "redmi", "poco")
    private var notificationManager: NotificationManager? = null

    private var restored = false

    fun restore(context: Context, resume: Boolean = true) {
        synchronized(timerLock) {
            if (restored) return
            restored = true
            val prefs = context.getSharedPreferences("gym_timer", Context.MODE_PRIVATE)
            timerTotal.intValue = prefs.getInt("total", 0).coerceAtLeast(0)
            timerRemaining.intValue = prefs.getInt("remaining", 0).coerceAtLeast(0)
            targetEndTimeMs.longValue = prefs.getLong("end", 0L)
            isTimerMuted.value = prefs.getBoolean("muted", false)
            isTimerRunning.value = prefs.getBoolean("running", false) && timerTotal.intValue > 0 && targetEndTimeMs.longValue > 0L
            if (isTimerRunning.value && resume) {
                val end = targetEndTimeMs.longValue
                timerRemaining.intValue = remainingTimerSeconds(end, System.currentTimeMillis())
                if (timerRemaining.intValue == 0) finishTimer(context)
                else resumeTimer(context, end)
            }
        }
    }

    private fun persist(context: Context) {
        context.getSharedPreferences("gym_timer", Context.MODE_PRIVATE).edit {
            putInt("total", timerTotal.intValue)
            putInt("remaining", timerRemaining.intValue)
            putLong("end", targetEndTimeMs.longValue)
            putBoolean("running", isTimerRunning.value)
            putBoolean("muted", isTimerMuted.value)
        }
    }

    fun setMuted(context: Context, muted: Boolean) {
        restore(context, resume = false)
        isTimerMuted.value = muted
        persist(context)
        updateNotification(context)
    }

    private fun init(context: Context) {
        AppLanguageState.ensureLoaded(context)
        if (notificationManager == null) {
            notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val alertChannel = NotificationChannel(CHANNEL_ID_ALERT, tr("Chronomètre (son)"), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = tr("Alertes de fin de repos avec son")
                    enableVibration(true)
                }
                val vibrateChannel = NotificationChannel(CHANNEL_ID_VIBRATE, tr("Chronomètre (vibration)"), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = tr("Alertes de fin de repos sans son")
                    setSound(null, null)
                    enableVibration(true)
                }
                val progressChannel = NotificationChannel(CHANNEL_ID_PROGRESS, tr("Chronomètre (compte à rebours)"), NotificationManager.IMPORTANCE_LOW).apply {
                    description = tr("Temps de repos restant, sans son ni vibration")
                    setSound(null, null)
                    enableVibration(false)
                }
                notificationManager?.createNotificationChannel(alertChannel)
                notificationManager?.createNotificationChannel(vibrateChannel)
                notificationManager?.createNotificationChannel(progressChannel)
            }
        }
    }

    private fun getPendingIntent(context: Context, action: String): PendingIntent {
        val intent = Intent(context, TimerActionReceiver::class.java).apply {
            this.action = action
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        return PendingIntent.getBroadcast(
            context, action.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun getFinishPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, TimerActionReceiver::class.java).apply { action = "FINISH_TIMER" }
        return PendingIntent.getBroadcast(
            context,
            FINISH_ALARM_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Android 14+ no longer grants exact alarms by default: the end of rest could ring late. */
    fun canRingOnTime(context: Context): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
    }

    private fun scheduleFinishAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = targetEndTimeMs.longValue
        if (triggerAt <= 0L) return
        val pi = getFinishPendingIntent(context)
        try {
            if (!canRingOnTime(context)) {
                // Without the permission, ask for the closest possible inexact alarm.
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                @Suppress("DEPRECATION")
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (e: SecurityException) {
            // Fallback for Android 12+ without exact alarm permission.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                @Suppress("DEPRECATION")
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
    }

    private fun cancelFinishAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(getFinishPendingIntent(context))
    }

    private fun triggerTimerAlert(context: Context) {
        val appContext = context.applicationContext
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

        if (vibrator.hasVibrator()) {
            val pattern = longArrayOf(0, 200, 100, 200, 100, 200)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, -1)
            }
        }

        if (!isTimerMuted.value) {
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val ringtone = RingtoneManager.getRingtone(appContext, uri)
                ringtone?.play()
            } catch (e: Exception) {
                android.util.Log.w("GymTracker", "Sonnerie de fin de repos impossible", e)
            }
        }
    }

    private fun notificationsCanAlert(context: Context): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = manager.getNotificationChannel(if (isTimerMuted.value) CHANNEL_ID_VIBRATE else CHANNEL_ID_ALERT)
            if (channel != null && channel.importance < NotificationManager.IMPORTANCE_DEFAULT) return false
        }
        return true
    }

    fun finishTimer(context: Context) {
        synchronized(timerLock) {
            restore(context, resume = false)
            if (!isTimerRunning.value || timerTotal.intValue <= 0) return
            if (targetEndTimeMs.longValue > System.currentTimeMillis()) {
                scheduleFinishAlarm(context)
                return
            }
            isTimerRunning.value = false
            timerRemaining.intValue = 0
            targetEndTimeMs.longValue = 0L
            cancelFinishAlarm(context)
            persist(context)
            init(context)
            // One alert only: the notification channel rings and vibrates; the manual
            // alert is a fallback when notifications cannot alert.
            if (!notificationsCanAlert(context)) triggerTimerAlert(context)
            updateNotification(context, alertNow = true)
        }
    }

    fun updateNotification(context: Context, alertNow: Boolean = false) {
        init(context)
        if (isTimerRunning.value && targetEndTimeMs.longValue > 0L) {
            val now = System.currentTimeMillis()
            val diff = remainingTimerSeconds(targetEndTimeMs.longValue, now)
            if (diff <= 0) {
                finishTimer(context)
                return
            } else if (timerRemaining.intValue != diff) {
                timerRemaining.intValue = diff
            }
        }
        if (timerRemaining.intValue == 0 && timerTotal.intValue == 0) {
            notificationManager?.cancel(NOTIF_ID)
            return
        }

        val title = when {
            timerRemaining.intValue == 0 -> tr("Terminé")
            isTimerRunning.value -> tr("Repos")
            else -> tr("Pause@@état du minuteur")
        }
        val remainingText = String.format(
            Locale.getDefault(),
            "%02d:%02d",
            timerRemaining.intValue / 60,
            timerRemaining.intValue % 60
        )

        val finished = timerRemaining.intValue == 0 && timerTotal.intValue > 0
        val channelId = when {
            !finished -> CHANNEL_ID_PROGRESS
            isTimerMuted.value -> CHANNEL_ID_VIBRATE
            else -> CHANNEL_ID_ALERT
        }
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_timer)
            .setContentTitle(title)
            .setPriority(if (finished) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_LOW)
            .setCategory(if (finished) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STOPWATCH)
            .setOngoing(isTimerRunning.value)
            .setOnlyAlertOnce(!alertNow)
            .setSilent(!alertNow)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TIMER_SCREEN, true)
        }
        builder.setContentIntent(
            PendingIntent.getActivity(
                context,
                NOTIF_ID,
                openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        )

        if (finished) {
            builder.setContentText(tr("Repos terminé"))
            if (alertNow && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                // Before Android 8 there are no channels: the notification carries the alert.
                if (!isTimerMuted.value) builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                builder.setDefaults(NotificationCompat.DEFAULT_VIBRATE)
            }
            builder.addAction(android.R.drawable.ic_media_play, tr("Relancer"), getPendingIntent(context, "RESTART_TIMER"))
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, tr("Fermer"), getPendingIntent(context, "STOP_TIMER"))
        } else if (isTimerRunning.value) {
            // Le décompte animé est le chronomètre système (en-tête). Le texte n'est pas reposté chaque
            // seconde : y mettre le temps restant le figerait. L'heure de fin, elle, reste exacte.
            val endTime = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(targetEndTimeMs.longValue))
            builder.setContentText(tr("Fin à %s", endTime))
            // The system animates the countdown: no need to repost every second.
            builder.setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setWhen(targetEndTimeMs.longValue)
                .setShowWhen(true)

            builder.addAction(android.R.drawable.ic_media_pause, tr("Pause@@bouton du minuteur"), getPendingIntent(context, "PAUSE_TIMER"))
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, tr("Arrêter"), getPendingIntent(context, "STOP_TIMER"))
        } else {
            builder.setContentText(remainingText)
            builder.addAction(android.R.drawable.ic_media_play, tr("Reprendre"), getPendingIntent(context, "RESUME_TIMER"))
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, tr("Arrêter"), getPendingIntent(context, "STOP_TIMER"))
        }
        val notification = builder.build()
        addXiaomiHyperIslandData(context, notification, title)
        notificationManager?.notify(NOTIF_ID, notification)
    }

    /** Adds Xiaomi's documented Focus Notification payload. Android ignores these extras on other devices. */
    private fun addXiaomiHyperIslandData(context: Context, notification: Notification, title: String) {
        val remaining = timerRemaining.intValue
        val timeText = if (remaining > 0) {
            String.format(Locale.getDefault(), "%02d:%02d", remaining / 60, remaining % 60)
        } else {
            tr("Repos terminé")
        }
        val running = isTimerRunning.value
        val finished = remaining == 0 && timerTotal.intValue > 0
        val toggleKey = if (running) "miui.focus.timer_pause" else "miui.focus.timer_resume"
        val restartKey = "miui.focus.timer_restart"
        val stopKey = "miui.focus.timer_stop"
        val focusActions = Bundle().apply {
            fun action(key: String, label: String, iconRes: Int, intentAction: String) {
                putParcelable(
                    key,
                    Notification.Action.Builder(
                        Icon.createWithResource(context, iconRes),
                        label,
                        getPendingIntent(context, intentAction)
                    ).build()
                )
            }
            if (!finished) {
                action(
                    toggleKey,
                    if (running) tr("Pause@@bouton du minuteur") else tr("Reprendre"),
                    if (running) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (running) "PAUSE_TIMER" else "RESUME_TIMER"
                )
            }
            action(restartKey, tr("Relancer"), android.R.drawable.ic_menu_rotate, "RESTART_TIMER")
            action(stopKey, tr("Arrêter"), android.R.drawable.ic_menu_close_clear_cancel, "STOP_TIMER")
        }
        notification.extras.putBundle("miui.focus.actions", focusActions)
        notification.extras.putBundle("miui.focus.pics", Bundle().apply {
            putParcelable("miui.focus.pic_timer", Icon.createWithResource(context, context.applicationInfo.icon))
        })
        val textInfo = JSONObject()
            .put("title", if (finished) tr("Terminé") else if (running) tr("Repos") else tr("Pause@@état du minuteur"))
            .put("showHighlightColor", false)
        val islandActions = JSONArray().apply {
            if (!finished) put(JSONObject().put("action", toggleKey))
            put(JSONObject().put("action", restartKey))
            put(JSONObject().put("action", stopKey))
        }
        val now = System.currentTimeMillis()
        val timerInfo = if (running) {
            JSONObject()
                .put("timerType", -1)
                .put("timerWhen", targetEndTimeMs.longValue)
                .put("timerSystemCurrent", now)
        } else null
        val smallIslandTimer = JSONObject()
            .put("type", 6)
            .put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_timer"))
            .put("textInfo", JSONObject()
                .put("title", timeText)
                .put("showHighlightColor", true))
            .apply { if (timerInfo != null) put("timerInfo", timerInfo) }
        val expandedTimer = JSONObject()
            .put("digit", timeText)
            .apply { if (timerInfo != null) put("timerInfo", timerInfo) }
        notification.extras.putString(
            "miui.focus.param",
            JSONObject().put(
                "param_v2",
                JSONObject()
                    .put("protocol", 1)
                    .put("updatable", true)
                    // Updates carry the new second, but must not force the island open again.
                    .put("enableFloat", false)
                    .put("ticker", title)
                    .put("actions", islandActions)
                    .put("baseInfo", JSONObject()
                        .put("title", title)
                        // baseInfo is used by the expanded Focus Notification view.
                        // Its content must carry the ticking value, not a static label.
                        .put("content", if (finished) tr("Série suivante") else timeText)
                        .put("type", 2))
                    .put("hintInfo", JSONObject()
                        .put("type", 1)
                        .put("title", if (finished) tr("Terminé") else if (running) tr("Actif") else tr("En pause")))
                    .put("param_island", JSONObject()
                        .put("islandProperty", 2)
                        .put("islandOrder", false)
                        .put("bigIslandArea", JSONObject().put("imageTextInfoLeft", JSONObject()
                            .put("type", 1)
                            .put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_timer"))
                            .put("textInfo", textInfo))
                            .put("sameWidthDigitInfo", expandedTimer))
                        .put("smallIslandArea", JSONObject().put("imageTextInfoRight", smallIslandTimer)))
            ).toString()
        )
    }

    fun setTimer(context: Context, seconds: Int) {
        synchronized(timerLock) {
            restore(context, resume = false)
            if (seconds <= 0) return
            pauseTimer(context)
            timerTotal.intValue = seconds
            timerRemaining.intValue = seconds
            targetEndTimeMs.longValue = 0L
            persist(context)
            updateNotification(context)
        }
    }

    fun resumeTimer(context: Context, preservedEndTimeMs: Long? = null) {
        synchronized(timerLock) {
            restore(context, resume = false)
            val appContext = context.applicationContext
            // A repeated notification action must keep the deadline of a running timer.
            val existingDeadline = targetEndTimeMs.longValue.takeIf { isTimerRunning.value && it > 0L }
            if (timerRemaining.intValue <= 0 && timerTotal.intValue > 0) timerRemaining.intValue = timerTotal.intValue
            if (timerRemaining.intValue <= 0) return

            isTimerRunning.value = true
            targetEndTimeMs.longValue = preservedEndTimeMs ?: existingDeadline ?: (System.currentTimeMillis() + (timerRemaining.intValue * 1000L))
            persist(context)
            scheduleFinishAlarm(appContext)
            updateNotification(appContext)

            timerJob?.cancel()
            timerJob = scope.launch {
                while (isTimerRunning.value && timerRemaining.intValue > 0) {
                    val now = System.currentTimeMillis()
                    val diff = remainingTimerSeconds(targetEndTimeMs.longValue, now)

                    if (diff <= 0) {
                        withContext(Dispatchers.Main) {
                            finishTimer(appContext)
                        }
                        break
                    } else if (timerRemaining.intValue != diff) {
                        withContext(Dispatchers.Main) {
                            timerRemaining.intValue = diff
                            // HyperOS does not update the custom island text from Compose state:
                            // only there, re-post once per displayed second. Elsewhere the
                            // notification chronometer counts down by itself.
                            if (needsPerSecondNotification) updateNotification(appContext)
                        }
                    }
                    // Wake up at the next displayed second instead of polling every 200 ms.
                    val untilNextSecond = (targetEndTimeMs.longValue - System.currentTimeMillis()) % 1_000L
                    delay(if (untilNextSecond in 1L..999L) untilNextSecond + 5L else 1_000L)
                }
            }
        }
    }

    fun pauseTimer(context: Context) {
        synchronized(timerLock) {
            restore(context, resume = false)
            isTimerRunning.value = false
            timerJob?.cancel()
            cancelFinishAlarm(context)
            if (targetEndTimeMs.longValue > 0) {
                val now = System.currentTimeMillis()
                val diff = remainingTimerSeconds(targetEndTimeMs.longValue, now)
                timerRemaining.intValue = maxOf(0, diff)
            }
            targetEndTimeMs.longValue = 0L
            persist(context)
            updateNotification(context)
        }
    }

    fun resetTimer(context: Context) {
        synchronized(timerLock) {
            restore(context, resume = false)
            isTimerRunning.value = false
            timerJob?.cancel()
            timerRemaining.intValue = 0
            timerTotal.intValue = 0
            targetEndTimeMs.longValue = 0L
            cancelFinishAlarm(context)
            persist(context)
            updateNotification(context)
        }
    }

    fun addTimeToTimer(context: Context, seconds: Int) {
        synchronized(timerLock) {
            restore(context, resume = false)
            val newTime = (timerRemaining.intValue.toLong() + seconds).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            if (newTime <= 0) {
                resetTimer(context)
            } else {
                timerRemaining.intValue = newTime
                if (timerRemaining.intValue > timerTotal.intValue) timerTotal.intValue = timerRemaining.intValue
                if (isTimerRunning.value) {
                    targetEndTimeMs.longValue += (seconds * 1000L)
                    scheduleFinishAlarm(context)
                }
            }
            persist(context)
            updateNotification(context)
        }
    }
}
