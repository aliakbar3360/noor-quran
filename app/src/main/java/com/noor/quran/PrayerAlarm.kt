package com.noor.quran

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object PrayerAlarmScheduler {
    private const val PREFS = "noor_prayer_settings"
    private const val CHANNEL_ID = "noor_prayer_times"

    fun schedule(context: Context, latitude: Double, longitude: Double, label: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("lat", latitude.toFloat()).putFloat("lon", longitude.toFloat())
            .putString("label", label).apply()
        createChannel(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        for (dayOffset in 0..6) {
            val date = today.plusDays(dayOffset.toLong())
            val prayerDay = PrayerCalculator.calculate(latitude, longitude, date, zone, label)
            prayerDay.moments.filter { it.name != "طلوع آفتاب" && it.name != "غروب آفتاب" }.forEach { moment ->
                if (moment.dateTime.isAfter(java.time.ZonedDateTime.now(zone))) {
                    val requestCode = (date.toEpochDay().toInt() * 31 + moment.name.hashCode()) and 0x7fffffff
                    val intent = Intent(context, PrayerAlarmReceiver::class.java).apply {
                        putExtra("prayer_name", moment.name)
                        putExtra("city_label", label)
                    }
                    val pending = PendingIntent.getBroadcast(
                        context, requestCode, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    setPrayerAlarm(alarmManager, moment.dateTime.toInstant().toEpochMilli(), pending)
                    val reminderTime = moment.dateTime.minusMinutes(10)
                    if (reminderTime.isAfter(java.time.ZonedDateTime.now(zone))) {
                        val reminderIntent = Intent(context, PrayerAlarmReceiver::class.java).apply {
                            putExtra("prayer_name", moment.name)
                            putExtra("city_label", label)
                            putExtra("is_reminder", true)
                        }
                        val reminderPending = PendingIntent.getBroadcast(
                            context, requestCode xor 0x40000000, reminderIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        setPrayerAlarm(alarmManager, reminderTime.toInstant().toEpochMilli(), reminderPending)
                    }
                }
            }
        }
    }

    private fun setPrayerAlarm(manager: AlarmManager, triggerAt: Long, pending: PendingIntent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && manager.canScheduleExactAlarms()) {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    }

    fun restore(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains("lat")) return
        schedule(context, prefs.getFloat("lat", 0f).toDouble(), prefs.getFloat("lon", 0f).toDouble(),
            prefs.getString("label", "موقعیت فعلی") ?: "موقعیت فعلی")
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(CHANNEL_ID, "اعلان‌های اوقات شرعی", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "اعلان هنگام فرا رسیدن وقت نماز"
                setSound(android.provider.Settings.System.DEFAULT_NOTIFICATION_URI, null)
            }
            manager.createNotificationChannel(channel)
        }
    }
}

class PrayerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prayer = intent.getStringExtra("prayer_name") ?: "وقت نماز"
        val city = intent.getStringExtra("city_label") ?: "موقعیت فعلی"
        val isReminder = intent.getBooleanExtra("is_reminder", false)
        val notification = NotificationCompat.Builder(context, "noor_prayer_times")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (isReminder) "۱۰ دقیقه تا اذان $prayer" else "نور | $prayer")
            .setContentText(if (isReminder) "ده دقیقه تا وقت نماز در $city باقی مانده است." else "وقت نماز در $city فرا رسیده است.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(prayer.hashCode() + if (isReminder) 1 else 0, notification)
        } catch (_: SecurityException) { }
        val audioUri = context.getSharedPreferences("noor_prayer_settings", Context.MODE_PRIVATE)
            .getString("adhan_uri", null)
        if (!isReminder && !audioUri.isNullOrBlank()) {
            try {
                androidx.core.content.ContextCompat.startForegroundService(
                    context, Intent(context, PrayerAdhanService::class.java)
                )
            } catch (_: Exception) { }
        }
        PrayerAlarmScheduler.restore(context)
    }
}

class PrayerBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_TIME_CHANGED ||
            intent.action == Intent.ACTION_TIMEZONE_CHANGED ||
            intent.action == "android.intent.action.DATE_CHANGED") {
            PrayerAlarmScheduler.restore(context)
        }
    }
}
