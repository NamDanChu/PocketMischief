package com.pocketmischief.app.character

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.SystemClock
import org.json.JSONObject
import kotlin.math.roundToInt

data class AnimationSpec(
    val name: String,
    val file: String,
    val frameCount: Int,
    val fps: Int,
    val loop: Boolean,
    val frames: List<Bitmap>,
    val renderScale: Float = 1.0f,
    val faceSeparated: Boolean = false,
    val faceAnchors: List<Pair<Int, Int>> = emptyList(),
    val defaultExpression: String = "normal"
)

data class CharacterMetadata(
    val characterId: String,
    val displayName: String,
    val description: String,
    val frameWidth: Int,
    val frameHeight: Int
)

class AnimationPlayer(private val context: Context) {
    private val animations = mutableMapOf<String, AnimationSpec>()
    var metadata: CharacterMetadata? = null
        private set

    var currentAnimationName: String = "idle"
        private set
    private var currentFrameIndex: Int = 0
    var flipHorizontal: Boolean = false
    var rotationDegrees: Float = 0f

    private val expressions = mutableMapOf<String, Bitmap>()
    private val slicedByFile = HashMap<String, List<Bitmap>>()
    private val decodeOptions = BitmapFactory.Options().apply {
        inScaled = false
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    var pixelArt: Boolean = false
        private set
    private var happyUntilMs: Long = 0L
    private var blinkEpochMs: Long = SystemClock.uptimeMillis()

    fun loadCharacter(characterId: String): Boolean {
        releaseBitmaps()
        return try {
            val basePath = "characters/$characterId"
            val jsonText = context.assets.open("$basePath/animations.json").bufferedReader().use { it.readText() }
            val root = JSONObject(jsonText)
            val fw = root.optInt("frameWidth", 128)
            val fh = root.optInt("frameHeight", 128)
            pixelArt = root.optBoolean("pixelArt", false)
            loadExpressions(basePath, root)
            metadata = CharacterMetadata(
                characterId = root.optString("characterId", characterId),
                displayName = root.optString("displayName", characterId),
                description = root.optString("description", ""),
                frameWidth = fw,
                frameHeight = fh
            )

            slicedByFile.clear()
            val animObj = root.getJSONObject("animations")
            val keys = animObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val spec = animObj.getJSONObject(key)
                val file = spec.getString("file")
                val frameCount = spec.getInt("frames")
                val fps = spec.optInt("fps", 8).coerceAtLeast(1)
                val loop = spec.optBoolean("loop", true)
                val renderScale = spec.optDouble("renderScale", 1.0).toFloat().coerceIn(0.4f, 2.5f)

                // v1.5.1: alias animations (sleep/dragged/angry/jump/peek/bite) reuse the same
                // strip file; decode + slice each file only once and share the immutable frames.
                val cached = slicedByFile[file]
                val sliced: List<Bitmap> = if (cached != null) {
                    cached
                } else {
                    val sheet = context.assets.open("$basePath/$file").use { stream ->
                        BitmapFactory.decodeStream(stream, null, decodeOptions)
                    }
                    val out = mutableListOf<Bitmap>()
                    if (sheet != null) {
                        val actualFw = (sheet.width / frameCount).coerceAtLeast(1)
                        val actualFh = sheet.height
                        for (i in 0 until frameCount) {
                            val x = (i * actualFw).coerceAtMost(sheet.width - actualFw)
                            out.add(Bitmap.createBitmap(sheet, x, 0, actualFw, actualFh))
                        }
                        sheet.recycle()
                    }
                    slicedByFile[file] = out
                    out
                }
                val anchors = mutableListOf<Pair<Int, Int>>()
                val anchorArr = spec.optJSONArray("faceAnchors")
                if (anchorArr != null) {
                    for (i in 0 until anchorArr.length()) {
                        val pair = anchorArr.optJSONArray(i)
                        if (pair != null && pair.length() >= 2) {
                            anchors.add(pair.optInt(0, 0) to pair.optInt(1, 0))
                        }
                    }
                } else {
                    val single = spec.optJSONArray("faceAnchor")
                    if (single != null && single.length() >= 2) {
                        anchors.add(single.optInt(0, 0) to single.optInt(1, 0))
                    }
                }
                animations[key] = AnimationSpec(
                    name = key,
                    file = file,
                    frameCount = sliced.size.coerceAtLeast(1),
                    fps = fps,
                    loop = loop,
                    frames = sliced,
                    renderScale = renderScale,
                    faceSeparated = spec.optBoolean("faceSeparated", false),
                    faceAnchors = anchors,
                    defaultExpression = spec.optString("defaultExpression", "normal")
                )
            }
            currentAnimationName = if (animations.containsKey("idle")) "idle" else animations.keys.firstOrNull() ?: "idle"
            currentFrameIndex = 0
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun loadExpressions(basePath: String, root: JSONObject) {
        expressions.values.forEach { if (!it.isRecycled) it.recycle() }
        expressions.clear()
        val exprObj = root.optJSONObject("expressions") ?: return
        val keys = exprObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val file = exprObj.optString(key, "")
            if (file.isEmpty()) continue
            try {
                val bmp = context.assets.open("$basePath/$file").use { BitmapFactory.decodeStream(it) }
                if (bmp != null) expressions[key] = bmp
            } catch (_: Exception) {
            }
        }
    }

    fun notifyTapped() {
        happyUntilMs = SystemClock.uptimeMillis() + 2400L
    }

    fun currentFaceBitmap(): Bitmap? {
        val spec = animations[currentAnimationName] ?: return null
        if (!spec.faceSeparated || expressions.isEmpty()) return null
        val now = SystemClock.uptimeMillis()
        val key = when {
            now < happyUntilMs && expressions.containsKey("happy") -> "happy"
            isBlinking(now) && expressions.containsKey("blink") -> "blink"
            else -> spec.defaultExpression
        }
        return expressions[key] ?: expressions["normal"]
    }

    fun currentFaceAnchor(): Pair<Int, Int> {
        val spec = animations[currentAnimationName] ?: return 0 to 0
        if (spec.faceAnchors.isEmpty()) return 0 to 0
        val idx = currentFrameIndex.coerceIn(0, spec.faceAnchors.lastIndex)
        return spec.faceAnchors[idx]
    }

    private fun isBlinking(now: Long): Boolean {
        val cycle = 3200L
        val phase = (now - blinkEpochMs).mod(cycle)
        return phase < 220L
    }

    fun setAnimation(name: String, forceRestart: Boolean = false) {
        val target = if (animations.containsKey(name)) name else "idle"
        if (currentAnimationName == target && !forceRestart) return
        currentAnimationName = target
        currentFrameIndex = 0
    }

    fun currentFrameBitmap(): Bitmap? {
        val spec = animations[currentAnimationName] ?: return null
        if (spec.frames.isEmpty()) return null
        val idx = currentFrameIndex.coerceIn(0, spec.frames.lastIndex)
        return spec.frames[idx]
    }

    fun currentRenderScale(): Float =
        animations[currentAnimationName]?.renderScale ?: 1.0f

    /**
     * Computes the uniform physical pixel draw size (width, height) for the current animation
     * given a base reference pet size in pixels (e.g. 96dp on main screen, smaller on Flip cover).
     */
    fun computeTargetDrawSize(basePetSizePx: Int): Pair<Int, Int> {
        val bmp = currentFrameBitmap() ?: return basePetSizePx to basePetSizePx
        val pixelScale = (basePetSizePx.toFloat() / REFERENCE_FRAME_PX) * currentRenderScale()
        val dw = (bmp.width * pixelScale).roundToInt().coerceAtLeast(1)
        val dh = (bmp.height * pixelScale).roundToInt().coerceAtLeast(1)
        return dw to dh
    }

    /** Visits (frameWidth, frameHeight, renderScale) of every loaded animation. */
    fun forEachAnimationFrameSize(action: (Int, Int, Float) -> Unit) {
        for (spec in animations.values) {
            val bmp = spec.frames.firstOrNull() ?: continue
            action(bmp.width, bmp.height, spec.renderScale)
        }
    }

    fun getAnimationFrames(name: String): List<Bitmap> =
        animations[name]?.frames ?: emptyList()

    fun frameDelayMs(): Long {
        val fps = animations[currentAnimationName]?.fps ?: 8
        return (1000L / fps.coerceAtLeast(1)).coerceIn(40L, 500L)
    }

    fun advanceFrame(): Boolean {
        val spec = animations[currentAnimationName] ?: return false
        if (spec.frames.size <= 1) return !spec.loop
        return if (currentFrameIndex + 1 < spec.frames.size) {
            currentFrameIndex++
            false
        } else if (spec.loop) {
            currentFrameIndex = 0
            false
        } else {
            true
        }
    }

    fun releaseBitmaps() {
        animations.values.forEach { spec ->
            spec.frames.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
        animations.clear()
        slicedByFile.clear()
        expressions.values.forEach { if (!it.isRecycled) it.recycle() }
        expressions.clear()
        pixelArt = false
    }

    companion object {
        const val REFERENCE_FRAME_PX = 148f

        private fun compositePreviewFace(context: Context, characterId: String, body: Bitmap): Bitmap {
            return try {
                val text = context.assets.open("characters/$characterId/animations.json")
                    .bufferedReader().use { it.readText() }
                val root = JSONObject(text)
                val idle = root.optJSONObject("animations")?.optJSONObject("idle")
                if (idle == null || !idle.optBoolean("faceSeparated", false)) return body
                val faceFile = root.optJSONObject("expressions")?.optString("normal", "") ?: return body
                if (faceFile.isEmpty()) return body
                val face = context.assets.open("characters/$characterId/$faceFile").use {
                    BitmapFactory.decodeStream(it)
                } ?: return body
                val out = body.copy(Bitmap.Config.ARGB_8888, true) ?: return body
                var ax = 0
                var ay = 0
                val anchors = idle.optJSONArray("faceAnchors")
                val firstAnchor = anchors?.optJSONArray(0)
                if (firstAnchor != null && firstAnchor.length() >= 2) {
                    ax = firstAnchor.optInt(0, 0)
                    ay = firstAnchor.optInt(1, 0)
                }
                Canvas(out).drawBitmap(face, ax.toFloat(), ay.toFloat(), null)
                face.recycle()
                if (out !== body && !body.isRecycled) body.recycle()
                out
            } catch (_: Exception) {
                body
            }
        }

        fun loadCharacterMetadata(context: Context, characterId: String): CharacterMetadata? {
            return try {
                val text = context.assets.open("characters/$characterId/animations.json")
                    .bufferedReader().use { it.readText() }
                val root = JSONObject(text)
                CharacterMetadata(
                    characterId = root.optString("characterId", characterId),
                    displayName = root.optString("displayName", characterId),
                    description = root.optString("description", ""),
                    frameWidth = root.optInt("frameWidth", 128),
                    frameHeight = root.optInt("frameHeight", 128)
                )
            } catch (_: Exception) {
                null
            }
        }

        fun loadPreviewBitmap(context: Context, characterId: String): Bitmap? {
            return try {
                val sheet = context.assets.open("characters/$characterId/idle.png").use {
                    BitmapFactory.decodeStream(it)
                } ?: return null
                val fw = sheet.height
                val first = Bitmap.createBitmap(sheet, 0, 0, fw.coerceAtMost(sheet.width), sheet.height)
                sheet.recycle()
                compositePreviewFace(context, characterId, first)
            } catch (_: Exception) {
                null
            }
        }
    }
}
