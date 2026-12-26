package com.pocketmischief.app.character

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject

data class AnimationSpec(
    val name: String,
    val file: String,
    val frameCount: Int,
    val fps: Int,
    val loop: Boolean,
    val frames: List<Bitmap>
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

    fun loadCharacter(characterId: String): Boolean {
        releaseBitmaps()
        return try {
            val basePath = "characters/$characterId"
            val jsonText = context.assets.open("$basePath/animations.json").bufferedReader().use { it.readText() }
            val root = JSONObject(jsonText)
            val fw = root.optInt("frameWidth", 128)
            val fh = root.optInt("frameHeight", 128)
            metadata = CharacterMetadata(
                characterId = root.optString("characterId", characterId),
                displayName = root.optString("displayName", characterId),
                description = root.optString("description", ""),
                frameWidth = fw,
                frameHeight = fh
            )

            val animObj = root.getJSONObject("animations")
            val keys = animObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val spec = animObj.getJSONObject(key)
                val file = spec.getString("file")
                val frameCount = spec.getInt("frames")
                val fps = spec.optInt("fps", 8).coerceAtLeast(1)
                val loop = spec.optBoolean("loop", true)

                val sheet = context.assets.open("$basePath/$file").use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
                val sliced = mutableListOf<Bitmap>()
                if (sheet != null) {
                    val actualFw = (sheet.width / frameCount).coerceAtLeast(1)
                    val actualFh = sheet.height
                    for (i in 0 until frameCount) {
                        val x = (i * actualFw).coerceAtMost(sheet.width - actualFw)
                        sliced.add(Bitmap.createBitmap(sheet, x, 0, actualFw, actualFh))
                    }
                    sheet.recycle()
                }
                animations[key] = AnimationSpec(
                    name = key,
                    file = file,
                    frameCount = sliced.size.coerceAtLeast(1),
                    fps = fps,
                    loop = loop,
                    frames = sliced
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

    fun getAnimationFrames(name: String): List<Bitmap> =
        animations[name]?.frames ?: emptyList()

    fun getAnimationFps(name: String): Int =
        animations[name]?.fps ?: 8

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
    }

    companion object {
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
                first
            } catch (_: Exception) {
                null
            }
        }
    }
}
