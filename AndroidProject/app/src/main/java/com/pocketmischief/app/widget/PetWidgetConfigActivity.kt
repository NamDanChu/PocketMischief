package com.pocketmischief.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.pocketmischief.app.R
import com.pocketmischief.app.character.CharacterRegistry
import com.pocketmischief.app.economy.ChuruWallet
import com.pocketmischief.app.settings.PetSettings
import kotlin.math.roundToInt

class PetWidgetConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var settings: PetSettings
    private lateinit var wallet: ChuruWallet
    private var selectedBgId = PetSettings.DEFAULT_WIDGET_BG
    private var selectedCharId = PetSettings.DEFAULT_CHARACTER

    private lateinit var bgContainer: LinearLayout
    private lateinit var charContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        setContentView(R.layout.activity_widget_config)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        settings = PetSettings(this)
        wallet = ChuruWallet(this)
        selectedBgId = settings.getWidgetBgForId(appWidgetId)
        selectedCharId = CharacterRegistry.resolveUsableCharacterId(this, settings.getWidgetCharForId(appWidgetId))

        bgContainer = findViewById(R.id.widgetConfigBgContainer)
        charContainer = findViewById(R.id.widgetConfigCharContainer)

        renderBgChoices()
        renderCharChoices()

        findViewById<MaterialButton>(R.id.btnSaveWidgetConfig).setOnClickListener {
            settings.setWidgetBgForId(appWidgetId, selectedBgId)
            settings.setWidgetCharForId(appWidgetId, selectedCharId)
            settings.widgetBackgroundId = selectedBgId
            settings.widgetCharacterId = selectedCharId

            val manager = AppWidgetManager.getInstance(this)
            PetHomeWidgetProvider.updateWidget(this, manager, appWidgetId, happyReaction = false)

            val resultValue = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            setResult(RESULT_OK, resultValue)
            finish()
        }
    }

    private fun renderBgChoices() {
        bgContainer.removeAllViews()
        val density = resources.displayMetrics.density
        for (bg in PetHomeWidgetProvider.BACKGROUNDS) {
            val selected = bg.id == selectedBgId
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                val p = (10 * density).roundToInt()
                setPadding(p, p, p, p)
                background = GradientDrawable().apply {
                    setColor(if (selected) Color.parseColor("#FFF1E5") else Color.WHITE)
                    cornerRadius = 14f * density
                    setStroke(
                        ((if (selected) 2f else 1f) * density).roundToInt(),
                        Color.parseColor(if (selected) "#EA7A2E" else "#E7DFD8")
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    (86 * density).roundToInt(),
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (8 * density).roundToInt() }
                setOnClickListener {
                    selectedBgId = bg.id
                    renderBgChoices()
                }
            }
            val preview = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams((56 * density).roundToInt(), (56 * density).roundToInt())
                val resId = resources.getIdentifier(bg.id, "drawable", packageName)
                if (resId != 0) setImageResource(resId) else setBackgroundColor(bg.fallbackColor)
            }
            val tv = TextView(this).apply {
                text = bg.label
                textSize = 11.5f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1F1A17"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (6 * density).roundToInt() }
            }
            card.addView(preview)
            card.addView(tv)
            bgContainer.addView(card)
        }
    }

    private fun renderCharChoices() {
        charContainer.removeAllViews()
        val density = resources.displayMetrics.density
        val owned = wallet.getOwnedSkinIds()
        val specs = CharacterRegistry.getAvailableSkins(this).filter { owned.contains(it.id) }
        for (spec in specs) {
            val selected = spec.id == selectedCharId
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                val p = (10 * density).roundToInt()
                setPadding(p, p, p, p)
                background = GradientDrawable().apply {
                    setColor(if (selected) Color.parseColor("#FFF1E5") else Color.WHITE)
                    cornerRadius = 14f * density
                    setStroke(
                        ((if (selected) 2f else 1f) * density).roundToInt(),
                        Color.parseColor(if (selected) "#EA7A2E" else "#E7DFD8")
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    (86 * density).roundToInt(),
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (8 * density).roundToInt() }
                setOnClickListener {
                    selectedCharId = spec.id
                    renderCharChoices()
                }
            }
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams((52 * density).roundToInt(), (52 * density).roundToInt())
                CharacterRegistry.loadPreviewBitmap(this@PetWidgetConfigActivity, spec.id)?.let { setImageBitmap(it) }
            }
            val tv = TextView(this).apply {
                text = spec.displayName
                textSize = 11.5f
                maxLines = 1
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1F1A17"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (6 * density).roundToInt() }
            }
            card.addView(iv)
            card.addView(tv)
            charContainer.addView(card)
        }
    }
}
