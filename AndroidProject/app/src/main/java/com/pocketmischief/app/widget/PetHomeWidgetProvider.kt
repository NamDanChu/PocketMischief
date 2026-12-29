package com.pocketmischief.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import com.pocketmischief.app.R
import com.pocketmischief.app.character.CharacterRegistry
import com.pocketmischief.app.economy.ChuruWallet
import com.pocketmischief.app.settings.PetSettings

data class WidgetBackgroundSpec(
    val id: String,
    val label: String,
    val fallbackColor: Int
)

/**
 * v1.6.0 Home Screen Widget ("바탕화면 한칸", 1x1 min, resizable up to 4x2):
 * - Displays chosen bundled background (falls back to warm color if PNG not yet bundled)
 *   and an animated ViewFlipper of 4 small frames (<150 KB total to stay well under Binder limit).
 * - Tap plays a happy reaction anim set + heart overlay and awards +1 interaction churu (up to 20/day).
 */
class PetHomeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id, happyReaction = false)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val settings = PetSettings(context)
        for (id in appWidgetIds) {
            settings.clearWidgetConfig(id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_TAP) {
            val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                val wallet = ChuruWallet(context)
                wallet.recordInteractionReward()

                val prefs = context.getSharedPreferences(WIDGET_RUNTIME_PREFS, Context.MODE_PRIVATE)
                val nextHappy = !prefs.getBoolean("happy_$widgetId", false)
                prefs.edit().putBoolean("happy_$widgetId", nextHappy).apply()

                val manager = AppWidgetManager.getInstance(context)
                updateWidget(context, manager, widgetId, happyReaction = nextHappy)
            }
        }
    }

    companion object {
        const val ACTION_WIDGET_TAP = "com.pocketmischief.app.ACTION_WIDGET_TAP"
        private const val WIDGET_RUNTIME_PREFS = "pocket_mischief_widget_state"

        val BACKGROUNDS = listOf(
            WidgetBackgroundSpec("widget_bg_cushion", "폭신한 방석", Color.parseColor("#FFE8D6")),
            WidgetBackgroundSpec("widget_bg_window", "햇살 창가", Color.parseColor("#DDF0FF")),
            WidgetBackgroundSpec("widget_bg_box", "택배 상자", Color.parseColor("#EFE0C9")),
            WidgetBackgroundSpec("widget_bg_cattower", "캣타워", Color.parseColor("#E6F2E4"))
        )

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PetHomeWidgetProvider::class.java))
            for (id in ids) {
                updateWidget(context, manager, id, happyReaction = false)
            }
        }

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            happyReaction: Boolean
        ) {
            val settings = PetSettings(context)
            val bgId = settings.getWidgetBgForId(appWidgetId)
            val charId = CharacterRegistry.resolveUsableCharacterId(context, settings.getWidgetCharForId(appWidgetId))

            val views = RemoteViews(context.packageName, R.layout.widget_pet_home)

            // Resolve background drawable dynamically so builds succeed even if PNGs are missing
            val resId = context.resources.getIdentifier(bgId, "drawable", context.packageName)
            if (resId != 0) {
                views.setImageViewResource(R.id.ivWidgetBg, resId)
                views.setInt(R.id.ivWidgetBg, "setBackgroundColor", Color.TRANSPARENT)
            } else {
                views.setImageViewResource(R.id.ivWidgetBg, android.R.color.transparent)
                val fallback = BACKGROUNDS.firstOrNull { it.id == bgId }?.fallbackColor
                    ?: Color.parseColor("#FFE8D6")
                views.setInt(R.id.ivWidgetBg, "setBackgroundColor", fallback)
            }

            // Load 4 small frames (96x96 px -> ~36 KB each, ~144 KB total)
            val animName = if (happyReaction) "show_belly" else "idle"
            val frames = CharacterRegistry.loadWidgetFrames(
                context = context,
                characterId = charId,
                animName = animName,
                maxFrames = 4,
                targetSizePx = 96
            )
            val frameViewIds = intArrayOf(R.id.ivWidgetFrame0, R.id.ivWidgetFrame1, R.id.ivWidgetFrame2, R.id.ivWidgetFrame3)
            for (i in frameViewIds.indices) {
                val bmp = frames.getOrNull(i) ?: frames.firstOrNull()
                if (bmp != null) {
                    views.setImageViewBitmap(frameViewIds[i], bmp)
                }
            }

            views.setViewVisibility(R.id.tvWidgetHeart, if (happyReaction) View.VISIBLE else View.GONE)

            val tapIntent = Intent(context, PetHomeWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_TAP
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, pendingIntent)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
