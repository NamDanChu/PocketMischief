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

    var showOnFoldCoverScreen: Boolean
        get() = prefs.getBoolean(KEY_FOLD_COVER, true)
        set(value) = prefs.edit().putBoolean(KEY_FOLD_COVER, value).apply()

    var mischiefIntensity: MischiefIntensity
        get() = MischiefIntensity.fromLevel(prefs.getInt(KEY_INTENSITY, MischiefIntensity.NORMAL.level))
        set(value) = prefs.edit().putInt(KEY_INTENSITY, value.level).apply()

    var serviceEnabled: Boolean
        get() = prefs.getBoolean(KEY_SERVICE_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_SERVICE_ENABLED, value).apply()

    companion object {
        private const val PREFS_NAME = "pocket_mischief_prefs"
        private const val KEY_CHARACTER_ID = "character_id"
        private const val KEY_FOLD_COVER = "show_on_fold_cover"
        private const val KEY_INTENSITY = "mischief_intensity"
        private const val KEY_SERVICE_ENABLED = "service_enabled"
        const val DEFAULT_CHARACTER = "cat_momo"
        val AVAILABLE_CHARACTERS = listOf("cat_momo", "cat_luna", "cat_coco")
    }
}
