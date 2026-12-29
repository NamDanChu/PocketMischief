package com.pocketmischief.app.character

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

enum class SkinRarity(
    val label: String,
    val badgeTextColor: Int,
    val badgeBgColor: Int,
    val glowColor: Int,
    val pullRatePercent: Int,
    val duplicateRefund: Int
) {
    FREE(
        label = "기본",
        badgeTextColor = 0xFF1B7F4B.toInt(),
        badgeBgColor = 0xFFE7F8EE.toInt(),
        glowColor = 0xFF4CAF50.toInt(),
        pullRatePercent = 0,
        duplicateRefund = 0
    ),
    COMMON(
        label = "일반",
        badgeTextColor = 0xFF455A64.toInt(),
        badgeBgColor = 0xFFECEFF1.toInt(),
        glowColor = 0xFF78909C.toInt(),
        pullRatePercent = 70,
        duplicateRefund = 20
    ),
    RARE(
        label = "레어",
        badgeTextColor = 0xFF1565C0.toInt(),
        badgeBgColor = 0xFFE3F2FD.toInt(),
        glowColor = 0xFF2196F3.toInt(),
        pullRatePercent = 25,
        duplicateRefund = 40
    ),
    LEGENDARY(
        label = "전설",
        badgeTextColor = 0xFF9C5700.toInt(),
        badgeBgColor = 0xFFFFF4D6.toInt(),
        glowColor = 0xFFFFB300.toInt(),
        pullRatePercent = 5,
        duplicateRefund = 100
    )
}

data class SkinSpec(
    val id: String,
    val displayName: String,
    val description: String,
    val rarity: SkinRarity,
    val assetAvailable: Boolean
)

object CharacterRegistry {

    private data class DefaultEntry(
        val id: String,
        val fallbackName: String,
        val fallbackDesc: String,
        val rarity: SkinRarity
    )

    private val catalog = listOf(
        DefaultEntry("cat_momo", "치즈냥 모모", "장난기 가득한 따뜻한 치즈 태비 고양이", SkinRarity.FREE),
        DefaultEntry("cat_luna", "턱시도냥 루나", "밤하늘처럼 우아한 턱시도 고양이", SkinRarity.FREE),
        DefaultEntry("cat_coco", "삼색냥 코코", "통통 튀는 매력의 삼색 고양이", SkinRarity.FREE),
        DefaultEntry("skin_gray", "회색냥", "부드러운 회색 털이 포근한 고양이", SkinRarity.COMMON),
        DefaultEntry("skin_white", "흰냥", "눈송이처럼 하얗고 사랑스러운 고양이", SkinRarity.COMMON),
        DefaultEntry("skin_mackerel", "고등어냥", "선명한 줄무늬가 멋진 고등어 태비", SkinRarity.COMMON),
        DefaultEntry("skin_siamese", "샴냥", "푸른 눈과 포인트 무늬가 매력적인 샴 고양이", SkinRarity.RARE),
        DefaultEntry("skin_russianblue", "러시안블루", "은빛 푸른 털과 초록 눈의 우아한 고양이", SkinRarity.RARE),
        DefaultEntry("skin_legend", "전설냥", "반짝이는 오라를 품은 전설의 고양이", SkinRarity.LEGENDARY)
    )

    val FREE_IDS: Set<String> = setOf("cat_momo", "cat_luna", "cat_coco")

    private val previewCache = ConcurrentHashMap<String, Bitmap>()
    @Volatile
    private var cachedSpecs: List<SkinSpec>? = null

    fun getAllSkins(context: Context, forceRefresh: Boolean = false): List<SkinSpec> {
        if (!forceRefresh) {
            cachedSpecs?.let { return it }
        }
        val assets = context.applicationContext.assets
        val discoveredDirs = runCatching { assets.list("characters")?.toSet() ?: emptySet() }
            .getOrDefault(emptySet())

        val result = mutableListOf<SkinSpec>()
        val knownIds = HashSet<String>()

        for (entry in catalog) {
            knownIds.add(entry.id)
            val exists = discoveredDirs.contains(entry.id) && hasAnimationsJson(context, entry.id)
            val meta = if (exists) readMeta(context, entry.id) else null
            result.add(
                SkinSpec(
                    id = entry.id,
                    displayName = meta?.first?.takeIf { it.isNotBlank() } ?: entry.fallbackName,
                    description = meta?.second?.takeIf { it.isNotBlank() } ?: entry.fallbackDesc,
                    rarity = entry.rarity,
                    assetAvailable = exists
                )
            )
        }

        // Also gracefully discover any extra character folders added in assets/characters/
        for (dir in discoveredDirs.sorted()) {
            if (knownIds.contains(dir)) continue
            if (!hasAnimationsJson(context, dir)) continue
            val meta = readMeta(context, dir)
            result.add(
                SkinSpec(
                    id = dir,
                    displayName = meta?.first?.takeIf { it.isNotBlank() } ?: dir,
                    description = meta?.second ?: "",
                    rarity = SkinRarity.COMMON,
                    assetAvailable = true
                )
            )
        }

        cachedSpecs = result
        return result
    }

    fun getAvailableSkins(context: Context): List<SkinSpec> =
        getAllSkins(context).filter { it.assetAvailable }

    fun getGachaPool(context: Context): List<SkinSpec> =
        getAllSkins(context).filter { it.rarity != SkinRarity.FREE && it.assetAvailable }

    fun findById(context: Context, id: String): SkinSpec? =
        getAllSkins(context).firstOrNull { it.id == id }

    fun resolveUsableCharacterId(context: Context, requestedId: String): String {
        val spec = findById(context, requestedId)
        if (spec != null && spec.assetAvailable) return spec.id
        return "cat_momo"
    }

    fun loadPreviewBitmap(context: Context, characterId: String): Bitmap? {
        previewCache[characterId]?.let { if (!it.isRecycled) return it }
        return try {
            val basePath = "characters/$characterId"
            val jsonText = context.applicationContext.assets.open("$basePath/animations.json")
                .bufferedReader().use { it.readText() }
            val root = JSONObject(jsonText)
            val anims = root.optJSONObject("animations")
            val idleObj = anims?.optJSONObject("idle")
            val file = idleObj?.optString("file", "idle.png") ?: "idle.png"
            val frames = (idleObj?.optInt("frames", 6) ?: 6).coerceAtLeast(1)
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val sheet = context.applicationContext.assets.open("$basePath/$file").use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            val fw = (sheet.width / frames).coerceAtLeast(1)
            val fh = sheet.height.coerceAtLeast(1)
            val frame0 = Bitmap.createBitmap(sheet, 0, 0, fw, fh)
            if (frame0 !== sheet) sheet.recycle()
            previewCache[characterId] = frame0
            frame0
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Slices up to [maxFrames] small bitmaps (scaled to [targetSizePx]) from the given animation
     * for lightweight RemoteViews (AppWidget) usage, staying well under the Binder transaction limit.
     */
    fun loadWidgetFrames(
        context: Context,
        characterId: String,
        animName: String,
        maxFrames: Int = 4,
        targetSizePx: Int = 96
    ): List<Bitmap> {
        val safeId = resolveUsableCharacterId(context, characterId)
        return try {
            val basePath = "characters/$safeId"
            val jsonText = context.applicationContext.assets.open("$basePath/animations.json")
                .bufferedReader().use { it.readText() }
            val root = JSONObject(jsonText)
            val anims = root.optJSONObject("animations")
            val spec = anims?.optJSONObject(animName) ?: anims?.optJSONObject("idle") ?: return emptyList()
            val file = spec.optString("file", "idle.png")
            val totalFrames = spec.optInt("frames", 6).coerceAtLeast(1)
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val sheet = context.applicationContext.assets.open("$basePath/$file").use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return emptyList()
            val fw = (sheet.width / totalFrames).coerceAtLeast(1)
            val fh = sheet.height.coerceAtLeast(1)
            val count = minOf(maxFrames, totalFrames)
            val out = ArrayList<Bitmap>(count)
            for (i in 0 until count) {
                val frameIdx = if (count == 1) 0 else (i * (totalFrames - 1)) / (count - 1)
                val x = (frameIdx * fw).coerceAtMost((sheet.width - fw).coerceAtLeast(0))
                val cropped = Bitmap.createBitmap(sheet, x, 0, fw, fh)
                val scaled = Bitmap.createScaledBitmap(cropped, targetSizePx, targetSizePx, false)
                if (scaled !== cropped) cropped.recycle()
                out.add(scaled)
            }
            sheet.recycle()
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun hasAnimationsJson(context: Context, characterId: String): Boolean {
        return try {
            context.applicationContext.assets.open("characters/$characterId/animations.json").use { true }
        } catch (_: Exception) {
            false
        }
    }

    private fun readMeta(context: Context, characterId: String): Pair<String, String>? {
        return try {
            val text = context.applicationContext.assets.open("characters/$characterId/animations.json")
                .bufferedReader().use { it.readText() }
            val json = JSONObject(text)
            Pair(json.optString("displayName", ""), json.optString("description", ""))
        } catch (_: Exception) {
            null
        }
    }
}
