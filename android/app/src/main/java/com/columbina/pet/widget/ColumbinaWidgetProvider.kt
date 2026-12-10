package com.columbina.pet.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.BatteryManager
import android.provider.Settings
import android.widget.RemoteViews
import com.columbina.pet.R
import com.columbina.pet.data.QuoteRepository
import com.columbina.pet.service.PetForegroundService
import com.columbina.pet.ui.MainActivity
import java.util.Calendar
import kotlin.random.Random

class ColumbinaWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        ColumbinaWidgetWorker.schedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        ColumbinaWidgetWorker.cancel(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        ColumbinaWidgetWorker.schedule(context)
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TAP_POSE -> {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val svcState = PetForegroundService.state.value
                val isFloatingOut = svcState.isRunning && svcState.isVisible
                if (isFloatingOut) {
                    val currentSpirit = prefs.getInt(KEY_SPIRIT_QUOTE_INDEX, 0)
                    prefs.edit()
                        .putInt(KEY_SPIRIT_QUOTE_INDEX, currentSpirit + 1)
                        .apply()
                } else {
                    val current = prefs.getInt(KEY_POSE_INDEX, 0)
                    prefs.edit()
                        .putInt(KEY_POSE_INDEX, current + 1)
                        .putBoolean(KEY_MANUAL_TAP, true)
                        .apply()
                }
                refreshAll(context)
            }
            ACTION_RELEASE_PET -> {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_MANUAL_TAP, false)
                    .putInt(KEY_SPIRIT_QUOTE_INDEX, 0)
                    .apply()
                if (Settings.canDrawOverlays(context)) {
                    val serviceState = PetForegroundService.state.value
                    if (!serviceState.isRunning) {
                        PetForegroundService.start(context)
                    } else if (!serviceState.isVisible) {
                        PetForegroundService.sendAction(context, PetForegroundService.ACTION_TOGGLE_VISIBILITY)
                    }
                } else {
                    val launch = Intent(context, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    context.startActivity(launch)
                }
                refreshAll(context)
            }
            ACTION_RECALL_PET -> {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_MANUAL_TAP, false)
                    .putInt(KEY_SPIRIT_QUOTE_INDEX, 0)
                    .apply()
                PetForegroundService.sendAction(context, PetForegroundService.ACTION_STOP)
                refreshAll(context)
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "columbina_widget_prefs"
        private const val KEY_POSE_INDEX = "pose_index"
        private const val KEY_MANUAL_TAP = "manual_tap"
        private const val KEY_SPIRIT_QUOTE_INDEX = "spirit_quote_index"

        const val ACTION_TAP_POSE = "com.columbina.pet.widget.ACTION_TAP_POSE"
        const val ACTION_RELEASE_PET = "com.columbina.pet.widget.ACTION_RELEASE_PET"
        const val ACTION_RECALL_PET = "com.columbina.pet.widget.ACTION_RECALL_PET"

        fun refreshAll(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, ColumbinaWidgetProvider::class.java)
            )
            for (id in ids) {
                updateWidget(appContext, manager, id)
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val svcState = PetForegroundService.state.value
            val isFloatingOut = svcState.isRunning && svcState.isVisible
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val battery = readBatteryPercent(context)
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val poseIdx = prefs.getInt(KEY_POSE_INDEX, 0)
            val spiritQuoteIdx = prefs.getInt(KEY_SPIRIT_QUOTE_INDEX, 0)
            val manualTap = prefs.getBoolean(KEY_MANUAL_TAP, false)
            val quotes = QuoteRepository.loadDefaultQuotes(context)

            val ui = WidgetStateResolver.resolve(
                isFloatingOut = isFloatingOut,
                hourOfDay = hour,
                batteryPercent = battery,
                poseIndex = poseIdx,
                quotes = quotes,
                spiritQuoteIndex = spiritQuoteIdx,
                manualTap = manualTap
            )

            val views = RemoteViews(context.packageName, R.layout.widget_columbina)
            views.setImageViewResource(R.id.widget_portrait, drawableForPose(ui.pose))
            views.setTextViewText(
                R.id.widget_status_badge,
                if (ui.isFloatingOut) "☾ 哥伦比娅 · 外出中" else "☾ 哥伦比娅 · 在小窝"
            )
            views.setTextViewText(R.id.widget_quote, ui.quote)
            views.setTextViewText(R.id.widget_action_btn, ui.buttonLabel)

            if (ui.isFloatingOut) {
                views.setInt(R.id.widget_action_btn, "setBackgroundResource", R.drawable.widget_btn_recall)
                views.setTextColor(R.id.widget_action_btn, Color.parseColor("#6B364F"))
                views.setOnClickPendingIntent(
                    R.id.widget_action_btn,
                    broadcastPendingIntent(context, 101, ACTION_RECALL_PET)
                )
            } else {
                views.setInt(R.id.widget_action_btn, "setBackgroundResource", R.drawable.widget_btn_release)
                views.setTextColor(R.id.widget_action_btn, Color.WHITE)
                views.setOnClickPendingIntent(
                    R.id.widget_action_btn,
                    broadcastPendingIntent(context, 102, ACTION_RELEASE_PET)
                )
            }

            // Clicking the portrait in resting mode cycles pose & quote
            views.setOnClickPendingIntent(
                R.id.widget_portrait,
                broadcastPendingIntent(context, 103, ACTION_TAP_POSE)
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun drawableForPose(pose: WidgetPose): Int = when (pose) {
            WidgetPose.IDLE -> R.drawable.widget_pet_idle
            WidgetPose.HAPPY -> R.drawable.widget_pet_happy
            WidgetPose.SPIRIT -> R.drawable.widget_pet_spirit
            WidgetPose.SHY -> R.drawable.widget_pet_shy
            WidgetPose.SLEEP -> R.drawable.widget_pet_sleep
            WidgetPose.MOON_EMPTY -> R.drawable.widget_moon_empty
        }

        private fun readBatteryPercent(context: Context): Int {
            val bm = context.getSystemService(BatteryManager::class.java) ?: return 100
            val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            return if (pct in 0..100) pct else 100
        }

        private fun broadcastPendingIntent(
            context: Context,
            requestCode: Int,
            action: String
        ): PendingIntent {
            val intent = Intent(context, ColumbinaWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
