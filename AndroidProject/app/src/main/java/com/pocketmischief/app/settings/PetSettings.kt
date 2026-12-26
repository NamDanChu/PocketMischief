package com.pocketmischief.app.settings

import android.content.Context
import android.content.SharedPreferences

class PetSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var selectedCharacterId: String
        get() = prefs.getString(KEY_CHARACTER_ID, DEFAULT_CHARACTER) ?: DEFAULT_CHARACTER
        set(value) = prefs.edit().putString(KEY_CHARACTER_ID, value).apply()

    var serviceEnabled: Boolean
        get() = prefs.getBoolean(KEY_SERVICE_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_SERVICE_ENABLED, value).apply()

    companion object {
        private const val PREFS_NAME = "pocket_mischief_prefs"
        private const val KEY_CHARACTER_ID = "character_id"
        private const val KEY_SERVICE_ENABLED = "service_enabled"
        const val DEFAULT_CHARACTER = "cat_momo"
        val AVAILABLE_CHARACTERS = listOf("cat_momo", "cat_luna", "cat_coco")
    }
}
