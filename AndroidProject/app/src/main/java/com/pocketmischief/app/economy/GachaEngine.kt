package com.pocketmischief.app.economy

import android.content.Context
import com.pocketmischief.app.character.CharacterRegistry
import com.pocketmischief.app.character.SkinRarity
import com.pocketmischief.app.character.SkinSpec
import kotlin.random.Random

data class GachaPullResult(
    val skin: SkinSpec,
    val isNew: Boolean,
    val refundChuru: Int
)

data class GachaOddsRow(
    val rarity: SkinRarity,
    val tierPercent: Int,
    val skins: List<SkinSpec>,
    val perSkinPercent: Double
)

class GachaEngine(
    private val context: Context,
    private val wallet: ChuruWallet
) {
    fun getPool(): List<SkinSpec> = CharacterRegistry.getGachaPool(context)

    fun getOddsTable(): List<GachaOddsRow> {
        val pool = getPool()
        val tiers = listOf(SkinRarity.COMMON, SkinRarity.RARE, SkinRarity.LEGENDARY)
        return tiers.map { tier ->
            val skins = pool.filter { it.rarity == tier }
            val perSkin = if (skins.isNotEmpty()) tier.pullRatePercent.toDouble() / skins.size else 0.0
            GachaOddsRow(tier, tier.pullRatePercent, skins, perSkin)
        }
    }

    fun pullSingle(): GachaPullResult? {
        val pool = getPool()
        if (pool.isEmpty()) return null
        if (!wallet.spendChuru(SINGLE_PULL_COST)) return null
        return executeOneRoll(pool)
    }

    fun pullTen(): List<GachaPullResult>? {
        val pool = getPool()
        if (pool.isEmpty()) return null
        if (!wallet.spendChuru(TEN_PULL_COST)) return null
        return List(10) { executeOneRoll(pool) }
    }

    private fun executeOneRoll(pool: List<SkinSpec>): GachaPullResult {
        val roll = Random.nextInt(100)
        val desiredTier = when {
            roll < 70 -> SkinRarity.COMMON
            roll < 95 -> SkinRarity.RARE
            else -> SkinRarity.LEGENDARY
        }
        val tierSkins = pool.filter { it.rarity == desiredTier }
        val candidates = if (tierSkins.isNotEmpty()) tierSkins else pool
        val picked = candidates[Random.nextInt(candidates.size)]

        val newlyUnlocked = wallet.unlockSkin(picked.id)
        val refund = if (newlyUnlocked) 0 else picked.rarity.duplicateRefund
        if (refund > 0) {
            wallet.addChuru(refund)
        }
        return GachaPullResult(
            skin = picked,
            isNew = newlyUnlocked,
            refundChuru = refund
        )
    }

    companion object {
        const val SINGLE_PULL_COST = 100
        const val TEN_PULL_COST = 1000
    }
}
