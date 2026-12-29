package com.pocketmischief.app.economy

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.pocketmischief.app.character.CharacterRegistry
import java.time.LocalDate

class ChuruWallet(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val balance: Int
        get() = prefs.getInt(KEY_BALANCE, 0).coerceAtLeast(0)

    val accumulatedActiveMs: Long
        get() = prefs.getLong(KEY_ACTIVE_MS, 0L).coerceAtLeast(0L)

    fun msUntilNextHourlyReward(): Long {
        val rem = accumulatedActiveMs % HOUR_MS
        return (HOUR_MS - rem).coerceIn(0L, HOUR_MS)
    }

    fun formatTimeUntilNextReward(): String {
        val ms = msUntilNextHourlyReward()
        val totalMin = ((ms + 59_999L) / 60_000L).coerceIn(1L, 60L)
        return if (totalMin >= 60L) "60분" else "${totalMin}분"
    }

    fun hourlyProgressPercent(): Int {
        val rem = accumulatedActiveMs % HOUR_MS
        return ((rem * 100L) / HOUR_MS).toInt().coerceIn(0, 100)
    }

    /**
     * Adds active overlay time (in ms) and grants +30 churu per full hour crossed.
     * Returns the number of churu granted in this call (0 if no hour boundary crossed).
     */
    fun recordActiveDeltaMs(deltaMs: Long): Int {
        if (deltaMs <= 0L) return 0
        val currentMs = accumulatedActiveMs + deltaMs
        val hoursEarned = (currentMs / HOUR_MS).toInt()
        val remainingMs = currentMs % HOUR_MS
        val reward = hoursEarned * CHURU_PER_HOUR

        val editor = prefs.edit().putLong(KEY_ACTIVE_MS, remainingMs)
        if (reward > 0) {
            editor.putInt(KEY_BALANCE, balance + reward)
        }
        editor.apply()

        if (reward > 0) {
            notifyEconomyChanged()
        }
        return reward
    }

    fun dailyInteractionCountToday(): Int {
        val today = LocalDate.now().toString()
        val savedDate = prefs.getString(KEY_INTERACTION_DATE, "") ?: ""
        return if (savedDate == today) {
            prefs.getInt(KEY_INTERACTION_COUNT, 0).coerceIn(0, MAX_DAILY_INTERACTIONS)
        } else {
            0
        }
    }

    /**
     * Grants +1 churu for a user interaction (tap/pet/belly/widget tap), up to 20/day.
     * Returns true if +1 churu was granted.
     */
    fun recordInteractionReward(): Boolean {
        val today = LocalDate.now().toString()
        val savedDate = prefs.getString(KEY_INTERACTION_DATE, "") ?: ""
        val count = if (savedDate == today) prefs.getInt(KEY_INTERACTION_COUNT, 0) else 0
        if (count >= MAX_DAILY_INTERACTIONS) return false

        prefs.edit()
            .putString(KEY_INTERACTION_DATE, today)
            .putInt(KEY_INTERACTION_COUNT, count + 1)
            .putInt(KEY_BALANCE, balance + INTERACTION_CHURU)
            .apply()
        notifyEconomyChanged()
        return true
    }

    fun addChuru(amount: Int) {
        if (amount <= 0) return
        prefs.edit().putInt(KEY_BALANCE, balance + amount).apply()
        notifyEconomyChanged()
    }

    fun spendChuru(amount: Int): Boolean {
        if (amount <= 0) return true
        val cur = balance
        if (cur < amount) return false
        prefs.edit().putInt(KEY_BALANCE, cur - amount).apply()
        notifyEconomyChanged()
        return true
    }

    fun getOwnedSkinIds(): Set<String> {
        val saved = prefs.getStringSet(KEY_OWNED_SKINS, emptySet()) ?: emptySet()
        return CharacterRegistry.FREE_IDS + saved
    }

    fun isOwned(characterId: String): Boolean = getOwnedSkinIds().contains(characterId)

    /**
     * Unlocks a skin. Returns true if newly unlocked, false if already owned.
     */
    fun unlockSkin(characterId: String): Boolean {
        if (isOwned(characterId)) return false
        val updated = (prefs.getStringSet(KEY_OWNED_SKINS, emptySet()) ?: emptySet()).toMutableSet()
        updated.add(characterId)
        prefs.edit().putStringSet(KEY_OWNED_SKINS, updated).apply()
        notifyEconomyChanged()
        return true
    }

    /**
     * Credits a Play Billing purchase exactly once per purchaseToken.
     */
    fun creditPurchaseOnce(purchaseToken: String, churuAmount: Int): Boolean {
        if (purchaseToken.isBlank() || churuAmount <= 0) return false
        val tokens = (prefs.getStringSet(KEY_PURCHASE_TOKENS, emptySet()) ?: emptySet()).toMutableSet()
        if (tokens.contains(purchaseToken)) return false
        tokens.add(purchaseToken)
        prefs.edit()
            .putStringSet(KEY_PURCHASE_TOKENS, tokens)
            .putInt(KEY_BALANCE, balance + churuAmount)
            .apply()
        notifyEconomyChanged()
        return true
    }

    private fun notifyEconomyChanged() {
        val intent = Intent(ACTION_ECONOMY_UPDATED).setPackage(appContext.packageName)
        appContext.sendBroadcast(intent)
    }

    companion object {
        private const val PREFS_NAME = "pocket_mischief_economy"
        private const val KEY_BALANCE = "churu_balance"
        private const val KEY_ACTIVE_MS = "active_accumulated_ms"
        private const val KEY_INTERACTION_DATE = "interaction_date"
        private const val KEY_INTERACTION_COUNT = "interaction_count"
        private const val KEY_OWNED_SKINS = "owned_skin_ids"
        private const val KEY_PURCHASE_TOKENS = "processed_purchase_tokens"

        const val HOUR_MS = 3_600_000L
        const val CHURU_PER_HOUR = 30
        const val INTERACTION_CHURU = 1
        const val MAX_DAILY_INTERACTIONS = 20
        const val ACTION_ECONOMY_UPDATED = "com.pocketmischief.app.ACTION_ECONOMY_UPDATED"
    }
}
