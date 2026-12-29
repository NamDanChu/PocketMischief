package com.pocketmischief.app.settings

import android.content.Context
import android.content.SharedPreferences

enum class MischiefIntensity(val level: Int, val label: String, val description: String) {
    GENTLE(0, "순함", "조용히 쉬거나 가끔 천천히 걸어다녀요"),
    NORMAL(1, "보통", "적당한 빈도로 돌아다니고 장난을 쳐요"),
    WILD(2, "심함", "활발하게 뛰어다니고 자주 장난을 쳐요!");

    companion object {
        fun fromLevel(level: Int): MischiefIntensity =
            entries.firstOrNull { it.level == level } ?: NORMAL
    }
}

class PetSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var selectedCharacterId: String
        get() = prefs.getString(KEY_CHARACTER_ID, DEFAULT_CHARACTER) ?: DEFAULT_CHARACTER
        set(value) = prefs.edit().putString(KEY_CHARACTER_ID, value).apply()

    var allowedAppPackages: Set<String>
        get() = prefs.getStringSet(KEY_ALLOWED_APPS, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_ALLOWED_APPS, value.toSet()).apply()

    var mischiefIntensity: MischiefIntensity
        get() = MischiefIntensity.fromLevel(prefs.getInt(KEY_INTENSITY, MischiefIntensity.NORMAL.level))
        set(value) = prefs.edit().putInt(KEY_INTENSITY, value.level).apply()

    var biteOpenEffectEnabled: Boolean
        get() = prefs.getBoolean(KEY_BITE_OPEN, true)
        set(value) = prefs.edit().putBoolean(KEY_BITE_OPEN, value).apply()

    var showOnFoldCoverScreen: Boolean
        get() = prefs.getBoolean(KEY_FOLD_COVER, true)
        set(value) = prefs.edit().putBoolean(KEY_FOLD_COVER, value).apply()

    var throwIconEnabled: Boolean
        get() = prefs.getBoolean(KEY_THROW_ICON, true)
        set(value) = prefs.edit().putBoolean(KEY_THROW_ICON, value).apply()

    var peekBubbleEnabled: Boolean
        get() = prefs.getBoolean(KEY_PEEK_BUBBLE, true)
        set(value) = prefs.edit().putBoolean(KEY_PEEK_BUBBLE, value).apply()

    var loafEnabled: Boolean
        get() = prefs.getBoolean(KEY_LOAF, true)
        set(value) = prefs.edit().putBoolean(KEY_LOAF, value).apply()

    var wallClimbEnabled: Boolean
        get() = prefs.getBoolean(KEY_WALL_CLIMB, true)
        set(value) = prefs.edit().putBoolean(KEY_WALL_CLIMB, value).apply()

    var gravityPhysicsEnabled: Boolean
        get() = prefs.getBoolean(KEY_GRAVITY_PHYSICS, true)
        set(value) = prefs.edit().putBoolean(KEY_GRAVITY_PHYSICS, value).apply()

    var appPlatformLandingEnabled: Boolean
        get() = prefs.getBoolean(KEY_APP_PLATFORM_LANDING, true)
        set(value) = prefs.edit().putBoolean(KEY_APP_PLATFORM_LANDING, value).apply()

    var alwaysShowMode: Boolean
        get() = prefs.getBoolean(KEY_ALWAYS_SHOW, true)
        set(value) = prefs.edit().putBoolean(KEY_ALWAYS_SHOW, value).apply()

    var chatBellyBlockEnabled: Boolean
        get() = prefs.getBoolean(KEY_CHAT_BELLY, true)
        set(value) = prefs.edit().putBoolean(KEY_CHAT_BELLY, value).apply()

    var serviceEnabled: Boolean
        get() = prefs.getBoolean(KEY_SERVICE_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_SERVICE_ENABLED, value).apply()

    var servicePaused: Boolean
        get() = prefs.getBoolean(KEY_SERVICE_PAUSED, false)
        set(value) = prefs.edit().putBoolean(KEY_SERVICE_PAUSED, value).apply()

    // v1.6.0 Edge handle & panel settings
    var edgeHandleEnabled: Boolean
        get() = prefs.getBoolean(KEY_EDGE_HANDLE_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_EDGE_HANDLE_ENABLED, value).apply()

    var edgeHandleRightSide: Boolean
        get() = prefs.getBoolean(KEY_EDGE_HANDLE_RIGHT, true)
        set(value) = prefs.edit().putBoolean(KEY_EDGE_HANDLE_RIGHT, value).apply()

    var edgeHandleYFraction: Float
        get() = prefs.getFloat(KEY_EDGE_HANDLE_Y_FRAC, 0.42f).coerceIn(0.12f, 0.85f)
        set(value) = prefs.edit().putFloat(KEY_EDGE_HANDLE_Y_FRAC, value.coerceIn(0.12f, 0.85f)).apply()

    // v1.6.0 Home widget defaults
    var widgetBackgroundId: String
        get() = prefs.getString(KEY_WIDGET_BG, DEFAULT_WIDGET_BG) ?: DEFAULT_WIDGET_BG
        set(value) = prefs.edit().putString(KEY_WIDGET_BG, value).apply()

    var widgetCharacterId: String
        get() = prefs.getString(KEY_WIDGET_CHAR, "") ?: ""
        set(value) = prefs.edit().putString(KEY_WIDGET_CHAR, value).apply()

    fun getWidgetBgForId(appWidgetId: Int): String =
        prefs.getString("widget_bg_$appWidgetId", null) ?: widgetBackgroundId

    fun setWidgetBgForId(appWidgetId: Int, bgId: String) {
        prefs.edit().putString("widget_bg_$appWidgetId", bgId).apply()
    }

    fun getWidgetCharForId(appWidgetId: Int): String {
        val perWidget = prefs.getString("widget_char_$appWidgetId", null)
        if (!perWidget.isNullOrBlank()) return perWidget
        val global = widgetCharacterId
        return if (global.isNotBlank()) global else selectedCharacterId
    }

    fun setWidgetCharForId(appWidgetId: Int, charId: String) {
        prefs.edit().putString("widget_char_$appWidgetId", charId).apply()
    }

    fun clearWidgetConfig(appWidgetId: Int) {
        prefs.edit()
            .remove("widget_bg_$appWidgetId")
            .remove("widget_char_$appWidgetId")
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "pocket_mischief_prefs"
        private const val KEY_CHARACTER_ID = "character_id"
        private const val KEY_ALLOWED_APPS = "allowed_apps"
        private const val KEY_INTENSITY = "mischief_intensity"
        private const val KEY_BITE_OPEN = "bite_open_effect"
        private const val KEY_FOLD_COVER = "show_on_fold_cover"
        private const val KEY_THROW_ICON = "throw_icon_enabled"
        private const val KEY_PEEK_BUBBLE = "peek_bubble_enabled"
        private const val KEY_LOAF = "loaf_enabled"
        private const val KEY_WALL_CLIMB = "wall_climb_enabled"
        private const val KEY_GRAVITY_PHYSICS = "gravity_physics_enabled"
        private const val KEY_APP_PLATFORM_LANDING = "app_platform_landing_enabled"
        private const val KEY_ALWAYS_SHOW = "always_show_mode"
        private const val KEY_SERVICE_ENABLED = "service_enabled"
        private const val KEY_SERVICE_PAUSED = "service_paused"
        private const val KEY_CHAT_BELLY = "chat_belly_block_enabled"
        private const val KEY_EDGE_HANDLE_ENABLED = "edge_handle_enabled"
        private const val KEY_EDGE_HANDLE_RIGHT = "edge_handle_right_side"
        private const val KEY_EDGE_HANDLE_Y_FRAC = "edge_handle_y_fraction"
        private const val KEY_WIDGET_BG = "widget_background_id"
        private const val KEY_WIDGET_CHAR = "widget_character_id"
        const val DEFAULT_CHARACTER = "cat_momo"
        const val DEFAULT_WIDGET_BG = "widget_bg_cushion"
        val AVAILABLE_CHARACTERS = listOf("cat_momo", "cat_luna", "cat_coco")
    }
}
