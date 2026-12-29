package com.pocketmischief.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import com.pocketmischief.app.accessibility.ScreenInspectorBridge
import com.pocketmischief.app.billing.BillingManager
import com.pocketmischief.app.character.CharacterRegistry
import com.pocketmischief.app.character.Layer2EffectType
import com.pocketmischief.app.character.SkinRarity
import com.pocketmischief.app.character.SkinSpec
import com.pocketmischief.app.detection.AppUsageDetector
import com.pocketmischief.app.economy.ChuruWallet
import com.pocketmischief.app.economy.GachaEngine
import com.pocketmischief.app.economy.GachaPullResult
import com.pocketmischief.app.service.PetOverlayService
import com.pocketmischief.app.settings.MischiefIntensity
import com.pocketmischief.app.settings.PetSettings
import com.pocketmischief.app.widget.PetHomeWidgetProvider
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var settings: PetSettings
    private lateinit var wallet: ChuruWallet
    private lateinit var gachaEngine: GachaEngine
    private lateinit var billingManager: BillingManager
    private lateinit var usageDetector: AppUsageDetector

    // Navigation & Tabs
    private lateinit var bottomNav: BottomNavigationView
    private lateinit var tvTopChuruPill: TextView
    private lateinit var tabHome: ScrollView
    private lateinit var tabGacha: ScrollView
    private lateinit var tabCollection: ScrollView
    private lateinit var tabSettings: ScrollView

    // Home Tab
    private lateinit var ivHomeCurrentCat: ImageView
    private lateinit var tvHomeCurrentCatName: TextView
    private lateinit var tvServiceBadge: TextView
    private lateinit var switchService: MaterialSwitch
    private lateinit var tvHomeChuruBalance: TextView
    private lateinit var progressChuruHour: ProgressBar
    private lateinit var tvHomeNextChuru: TextView
    private lateinit var tvHomeInteractionBonus: TextView
    private lateinit var tvOverlayPermStatus: TextView
    private lateinit var btnOverlayPerm: MaterialButton
    private lateinit var tvUsagePermStatus: TextView
    private lateinit var btnUsagePerm: MaterialButton
    private lateinit var rowAccessibilityPerm: View
    private lateinit var tvAccessibilityPermStatus: TextView
    private lateinit var btnAccessibilityPerm: MaterialButton
    private lateinit var btnOpenAppInfo: MaterialButton
    private lateinit var rowNotifPerm: View
    private lateinit var tvNotifPermStatus: TextView
    private lateinit var btnNotifPerm: MaterialButton
    private lateinit var tvDetectionLiveStatus: TextView

    // Gacha & Shop Tab
    private lateinit var cardGachaReveal: MaterialCardView
    private lateinit var tvGachaRarityBadge: TextView
    private lateinit var ivGachaResult: ImageView
    private lateinit var tvGachaResultTitle: TextView
    private lateinit var tvGachaResultSub: TextView
    private lateinit var btnPullOne: MaterialButton
    private lateinit var btnPullTen: MaterialButton
    private lateinit var tvGachaOddsBody: TextView
    private lateinit var tvShopNotice: TextView
    private lateinit var shopProductsContainer: LinearLayout

    // Collection Tab
    private lateinit var tvCollectionCount: TextView
    private lateinit var collectionGrid: LinearLayout

    // Settings Tab
    private lateinit var switchEdgeHandle: MaterialSwitch
    private lateinit var toggleEdgeSide: MaterialButtonToggleGroup
    private lateinit var settingsWidgetBgContainer: LinearLayout
    private lateinit var switchAlwaysShow: MaterialSwitch
    private lateinit var tvSelectedAppsSummary: TextView
    private lateinit var btnSelectApps: MaterialButton
    private lateinit var toggleIntensity: MaterialButtonToggleGroup
    private lateinit var tvIntensityDesc: TextView
    private lateinit var switchFoldCover: MaterialSwitch
    private lateinit var switchGravityPhysics: MaterialSwitch
    private lateinit var switchAppPlatforms: MaterialSwitch
    private lateinit var switchWallClimb: MaterialSwitch
    private lateinit var switchBiteOpen: MaterialSwitch
    private lateinit var switchThrowIcon: MaterialSwitch
    private lateinit var switchPeekBubble: MaterialSwitch
    private lateinit var switchLoaf: MaterialSwitch
    private lateinit var switchChatBelly: MaterialSwitch
    private lateinit var btnPreviewBite: MaterialButton
    private lateinit var btnPreviewThrow: MaterialButton
    private lateinit var btnPreviewBubble: MaterialButton
    private lateinit var btnPreviewWallClimb: MaterialButton
    private lateinit var btnPreviewBelly: MaterialButton

    private var updatingUi = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val liveStatusRunnable = object : Runnable {
        override fun run() {
            if (tabHome.visibility == View.VISIBLE) {
                refreshDetectionLiveStatus(
                    usageDetector.hasUsageStatsPermission(),
                    ScreenInspectorBridge.isAccessibilityEnabled(this@MainActivity)
                )
                refreshEconomyUi()
            }
            mainHandler.postDelayed(this, 1500L)
        }
    }

    private val economyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshEconomyUi()
            renderCollectionGrid()
        }
    }

    private val notifPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionCards()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settings = PetSettings(this)
        wallet = ChuruWallet(this)
        gachaEngine = GachaEngine(this, wallet)
        usageDetector = AppUsageDetector(this)
        billingManager = BillingManager(
            context = this,
            wallet = wallet,
            onProductsUpdated = { mainHandler.post { renderShopProducts() } },
            onPurchaseFeedback = { msg ->
                mainHandler.post {
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    refreshEconomyUi()
                }
            }
        )

        bindViews()
        setupListeners()
        syncUiFromSettings()
        renderOddsTable()
        renderShopProducts()
        renderCollectionGrid()
        renderSettingsWidgetBgPicker()
        refreshEconomyUi()

        billingManager.start()
        handleNavigationIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(ChuruWallet.ACTION_ECONOMY_UPDATED)
        ContextCompat.registerReceiver(this, economyReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        syncUiFromSettings()
        refreshPermissionCards()
        refreshEconomyUi()
        renderCollectionGrid()
        billingManager.refreshPurchases()
        mainHandler.removeCallbacks(liveStatusRunnable)
        mainHandler.postDelayed(liveStatusRunnable, 500L)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(liveStatusRunnable)
        runCatching { unregisterReceiver(economyReceiver) }
        super.onPause()
    }

    override fun onDestroy() {
        billingManager.end()
        super.onDestroy()
    }

    private fun handleNavigationIntent(intent: Intent?) {
        val tab = intent?.getStringExtra(EXTRA_OPEN_TAB) ?: return
        when (tab) {
            TAB_GACHA -> bottomNav.selectedItemId = R.id.nav_gacha
            TAB_COLLECTION -> bottomNav.selectedItemId = R.id.nav_collection
            TAB_SETTINGS -> bottomNav.selectedItemId = R.id.nav_settings
            else -> bottomNav.selectedItemId = R.id.nav_home
        }
    }

    private fun bindViews() {
        bottomNav = findViewById(R.id.bottomNav)
        tvTopChuruPill = findViewById(R.id.tvTopChuruPill)
        tabHome = findViewById(R.id.tabHome)
        tabGacha = findViewById(R.id.tabGacha)
        tabCollection = findViewById(R.id.tabCollection)
        tabSettings = findViewById(R.id.tabSettings)

        ivHomeCurrentCat = findViewById(R.id.ivHomeCurrentCat)
        tvHomeCurrentCatName = findViewById(R.id.tvHomeCurrentCatName)
        tvServiceBadge = findViewById(R.id.tvServiceBadge)
        switchService = findViewById(R.id.switchService)
        tvHomeChuruBalance = findViewById(R.id.tvHomeChuruBalance)
        progressChuruHour = findViewById(R.id.progressChuruHour)
        tvHomeNextChuru = findViewById(R.id.tvHomeNextChuru)
        tvHomeInteractionBonus = findViewById(R.id.tvHomeInteractionBonus)
        tvOverlayPermStatus = findViewById(R.id.tvOverlayPermStatus)
        btnOverlayPerm = findViewById(R.id.btnOverlayPerm)
        tvUsagePermStatus = findViewById(R.id.tvUsagePermStatus)
        btnUsagePerm = findViewById(R.id.btnUsagePerm)
        rowAccessibilityPerm = findViewById(R.id.rowAccessibilityPerm)
        tvAccessibilityPermStatus = findViewById(R.id.tvAccessibilityPermStatus)
        btnAccessibilityPerm = findViewById(R.id.btnAccessibilityPerm)
        btnOpenAppInfo = findViewById(R.id.btnOpenAppInfo)
        rowNotifPerm = findViewById(R.id.rowNotifPerm)
        tvNotifPermStatus = findViewById(R.id.tvNotifPermStatus)
        btnNotifPerm = findViewById(R.id.btnNotifPerm)
        tvDetectionLiveStatus = findViewById(R.id.tvDetectionLiveStatus)

        if (!BuildConfig.ENABLE_ACCESSIBILITY) {
            rowAccessibilityPerm.visibility = View.GONE
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            rowNotifPerm.visibility = View.GONE
        }

        cardGachaReveal = findViewById(R.id.cardGachaReveal)
        tvGachaRarityBadge = findViewById(R.id.tvGachaRarityBadge)
        ivGachaResult = findViewById(R.id.ivGachaResult)
        tvGachaResultTitle = findViewById(R.id.tvGachaResultTitle)
        tvGachaResultSub = findViewById(R.id.tvGachaResultSub)
        btnPullOne = findViewById(R.id.btnPullOne)
        btnPullTen = findViewById(R.id.btnPullTen)
        tvGachaOddsBody = findViewById(R.id.tvGachaOddsBody)
        tvShopNotice = findViewById(R.id.tvShopNotice)
        shopProductsContainer = findViewById(R.id.shopProductsContainer)

        tvCollectionCount = findViewById(R.id.tvCollectionCount)
        collectionGrid = findViewById(R.id.collectionGrid)

        switchEdgeHandle = findViewById(R.id.switchEdgeHandle)
        toggleEdgeSide = findViewById(R.id.toggleEdgeSide)
        settingsWidgetBgContainer = findViewById(R.id.settingsWidgetBgContainer)
        switchAlwaysShow = findViewById(R.id.switchAlwaysShow)
        tvSelectedAppsSummary = findViewById(R.id.tvSelectedAppsSummary)
        btnSelectApps = findViewById(R.id.btnSelectApps)
        toggleIntensity = findViewById(R.id.toggleIntensity)
        tvIntensityDesc = findViewById(R.id.tvIntensityDesc)
        switchFoldCover = findViewById(R.id.switchFoldCover)
        switchGravityPhysics = findViewById(R.id.switchGravityPhysics)
        switchAppPlatforms = findViewById(R.id.switchAppPlatforms)
        switchWallClimb = findViewById(R.id.switchWallClimb)
        switchBiteOpen = findViewById(R.id.switchBiteOpen)
        switchThrowIcon = findViewById(R.id.switchThrowIcon)
        switchPeekBubble = findViewById(R.id.switchPeekBubble)
        switchLoaf = findViewById(R.id.switchLoaf)
        switchChatBelly = findViewById(R.id.switchChatBelly)
        btnPreviewBite = findViewById(R.id.btnPreviewBite)
        btnPreviewThrow = findViewById(R.id.btnPreviewThrow)
        btnPreviewBubble = findViewById(R.id.btnPreviewBubble)
        btnPreviewWallClimb = findViewById(R.id.btnPreviewWallClimb)
        btnPreviewBelly = findViewById(R.id.btnPreviewBelly)

        // Default preview cat on gacha stage
        CharacterRegistry.loadPreviewBitmap(this, "cat_momo")?.let { ivGachaResult.setImageBitmap(it) }
    }

    private fun setupListeners() {
        bottomNav.setOnItemSelectedListener { item ->
            tabHome.visibility = if (item.itemId == R.id.nav_home) View.VISIBLE else View.GONE
            tabGacha.visibility = if (item.itemId == R.id.nav_gacha) View.VISIBLE else View.GONE
            tabCollection.visibility = if (item.itemId == R.id.nav_collection) View.VISIBLE else View.GONE
            tabSettings.visibility = if (item.itemId == R.id.nav_settings) View.VISIBLE else View.GONE
            if (item.itemId == R.id.nav_collection) renderCollectionGrid()
            if (item.itemId == R.id.nav_gacha) {
                refreshEconomyUi()
                renderOddsTable()
            }
            true
        }

        tvTopChuruPill.setOnClickListener {
            bottomNav.selectedItemId = R.id.nav_gacha
        }

        switchService.setOnCheckedChangeListener { _, isChecked ->
            if (updatingUi) return@setOnCheckedChangeListener
            if (isChecked) {
                if (!Settings.canDrawOverlays(this)) {
                    updatingUi = true
                    switchService.isChecked = false
                    updatingUi = false
                    Toast.makeText(this, "먼저 '다른 앱 위에 표시' 권한을 허용해 주세요.", Toast.LENGTH_SHORT).show()
                    openOverlayPermissionSettings()
                    return@setOnCheckedChangeListener
                }
                settings.serviceEnabled = true
                settings.servicePaused = false
                ContextCompat.startForegroundService(this, Intent(this, PetOverlayService::class.java))
            } else {
                settings.serviceEnabled = false
                settings.servicePaused = false
                startService(Intent(this, PetOverlayService::class.java).apply {
                    action = PetOverlayService.ACTION_STOP
                })
            }
            refreshServiceBadge()
        }

        btnOverlayPerm.setOnClickListener { openOverlayPermissionSettings() }
        btnUsagePerm.setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        btnAccessibilityPerm.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        btnOpenAppInfo.setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            })
        }
        btnNotifPerm.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        // Gacha buttons
        btnPullOne.setOnClickListener { performSinglePull() }
        btnPullTen.setOnClickListener { performTenPull() }

        // Edge handle settings
        switchEdgeHandle.setOnCheckedChangeListener { _, checked ->
            if (updatingUi) return@setOnCheckedChangeListener
            settings.edgeHandleEnabled = checked
            notifyServiceSettingsUpdated()
        }
        toggleEdgeSide.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (updatingUi || !isChecked) return@addOnButtonCheckedListener
            settings.edgeHandleRightSide = (checkedId == R.id.btnEdgeRight)
            notifyServiceSettingsUpdated()
        }

        // Existing settings listeners
        switchAlwaysShow.setOnCheckedChangeListener { _, checked ->
            if (updatingUi) return@setOnCheckedChangeListener
            settings.alwaysShowMode = checked
            updateSelectedAppsSummary()
            notifyServiceSettingsUpdated()
        }
        btnSelectApps.setOnClickListener { showAppPickerDialog() }
        toggleIntensity.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (updatingUi || !isChecked) return@addOnButtonCheckedListener
            val intensity = when (checkedId) {
                R.id.btnIntensityGentle -> MischiefIntensity.GENTLE
                R.id.btnIntensityWild -> MischiefIntensity.WILD
                else -> MischiefIntensity.NORMAL
            }
            settings.mischiefIntensity = intensity
            tvIntensityDesc.text = intensity.description
            notifyServiceSettingsUpdated()
        }
        switchFoldCover.setOnCheckedChangeListener { _, c ->
            if (!updatingUi) { settings.showOnFoldCoverScreen = c; notifyServiceSettingsUpdated() }
        }
        switchGravityPhysics.setOnCheckedChangeListener { _, c ->
            if (!updatingUi) { settings.gravityPhysicsEnabled = c; notifyServiceSettingsUpdated() }
        }
        switchAppPlatforms.setOnCheckedChangeListener { _, c ->
            if (!updatingUi) { settings.appPlatformLandingEnabled = c; notifyServiceSettingsUpdated() }
        }
        switchWallClimb.setOnCheckedChangeListener { _, c ->
            if (!updatingUi) { settings.wallClimbEnabled = c; notifyServiceSettingsUpdated() }
        }
        switchBiteOpen.setOnCheckedChangeListener { _, c ->
            if (!updatingUi) { settings.biteOpenEffectEnabled = c; notifyServiceSettingsUpdated() }
        }
        switchThrowIcon.setOnCheckedChangeListener { _, c ->
            if (!updatingUi) { settings.throwIconEnabled = c; notifyServiceSettingsUpdated() }
        }
        switchPeekBubble.setOnCheckedChangeListener { _, c ->
            if (!updatingUi) { settings.peekBubbleEnabled = c; notifyServiceSettingsUpdated() }
        }
        switchLoaf.setOnCheckedChangeListener { _, c ->
            if (!updatingUi) { settings.loafEnabled = c; notifyServiceSettingsUpdated() }
        }
        switchChatBelly.setOnCheckedChangeListener { _, c ->
            if (!updatingUi) { settings.chatBellyBlockEnabled = c; notifyServiceSettingsUpdated() }
        }

        btnPreviewBite.setOnClickListener { triggerPreviewEffect(Layer2EffectType.BITE_OPEN) }
        btnPreviewThrow.setOnClickListener { triggerPreviewEffect(Layer2EffectType.THROW_ICON) }
        btnPreviewBubble.setOnClickListener { triggerPreviewEffect(Layer2EffectType.PEEK_BUBBLE) }
        btnPreviewWallClimb.setOnClickListener { triggerPreviewWallClimb() }
        btnPreviewBelly.setOnClickListener { triggerPreviewBelly() }
    }

    // --- Gacha & Shop ---

    private fun performSinglePull() {
        if (gachaEngine.getPool().isEmpty()) {
            Toast.makeText(this, "현재 뽑을 수 있는 스킨 리소스를 준비 중이에요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (wallet.balance < GachaEngine.SINGLE_PULL_COST) {
            Toast.makeText(this, "츄르가 부족해요! (필요: ${GachaEngine.SINGLE_PULL_COST} 츄르)", Toast.LENGTH_SHORT).show()
            return
        }
        val result = gachaEngine.pullSingle() ?: return
        showGachaReveal(result)
        refreshEconomyUi()
        renderCollectionGrid()
    }

    private fun performTenPull() {
        if (gachaEngine.getPool().isEmpty()) {
            Toast.makeText(this, "현재 뽑을 수 있는 스킨 리소스를 준비 중이에요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (wallet.balance < GachaEngine.TEN_PULL_COST) {
            Toast.makeText(this, "츄르가 부족해요! (필요: ${GachaEngine.TEN_PULL_COST} 츄르)", Toast.LENGTH_SHORT).show()
            return
        }
        val results = gachaEngine.pullTen() ?: return
        val best = results.maxByOrNull { it.skin.rarity.ordinal } ?: results.last()
        showGachaReveal(best)
        refreshEconomyUi()
        renderCollectionGrid()

        val summary = results.mapIndexed { idx, r ->
            val tag = if (r.isNew) "NEW!" else "중복 +${r.refundChuru}츄르"
            "${idx + 1}. [${r.skin.rarity.label}] ${r.skin.displayName} ($tag)"
        }.joinToString("\n")
        val totalRefund = results.sumOf { it.refundChuru }
        AlertDialog.Builder(this)
            .setTitle("🎉 10회 뽑기 결과")
            .setMessage("$summary\n\n총 중복 환급: +${totalRefund} 츄르")
            .setPositiveButton("확인", null)
            .show()
    }

    private fun showGachaReveal(result: GachaPullResult) {
        val rarity = result.skin.rarity
        cardGachaReveal.strokeColor = rarity.glowColor
        tvGachaRarityBadge.text = "✨ ${rarity.label} 등급"
        tvGachaRarityBadge.setTextColor(rarity.badgeTextColor)
        tvGachaRarityBadge.background = GradientDrawable().apply {
            setColor(rarity.badgeBgColor)
            cornerRadius = 24f * resources.displayMetrics.density
        }
        CharacterRegistry.loadPreviewBitmap(this, result.skin.id)?.let { ivGachaResult.setImageBitmap(it) }
        tvGachaResultTitle.text = result.skin.displayName
        tvGachaResultSub.text = if (result.isNew) {
            "🎉 NEW! 새로운 고양이를 획득했어요! '내 고양이' 탭에서 바로 장착해 보세요."
        } else {
            "이미 보유 중인 고양이예요 · 중복 환급 +${result.refundChuru} 츄르 지급!"
        }

        // Light pop-in reveal animation
        ivGachaResult.scaleX = 0.65f
        ivGachaResult.scaleY = 0.65f
        ivGachaResult.alpha = 0.2f
        ivGachaResult.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260L).start()
    }

    private fun renderOddsTable() {
        val rows = gachaEngine.getOddsTable()
        val sb = StringBuilder()
        for (row in rows) {
            val names = if (row.skins.isEmpty()) "준비 중" else row.skins.joinToString(", ") { it.displayName }
            val eachStr = if (row.skins.isNotEmpty()) String.format("%.2f%%", row.perSkinPercent) else "-"
            sb.append("• ").append(row.rarity.label).append(" 등급: ")
                .append(row.tierPercent).append("%")
                .append(" (개별 ").append(eachStr).append(" · 중복 환급 ")
                .append(row.rarity.duplicateRefund).append("츄르)\n")
                .append("   └ ").append(names).append("\n")
        }
        sb.append("※ 모든 등급 내 스킨은 균등 확률로 추첨됩니다. (기본 고양이 모모·루나·코코는 무료 제공)")
        tvGachaOddsBody.text = sb.toString().trim()
    }

    private fun renderShopProducts() {
        shopProductsContainer.removeAllViews()
        val density = resources.displayMetrics.density
        val enabled = billingManager.isBillingEnabled
        tvShopNotice.text = if (enabled) {
            "Google Play 결제로 츄르를 바로 충전할 수 있어요. 결제 금액은 Play 스토어 기준입니다."
        } else {
            "플레이 스토어 버전에서만 구매할 수 있어요. (현재 직접 설치용 Full 버전)"
        }

        for (spec in BillingManager.PRODUCTS) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val p = (12 * density).roundToInt()
                setPadding(p, (10 * density).roundToInt(), p, (10 * density).roundToInt())
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (enabled) "#FAF7F4" else "#F2F0EE"))
                    cornerRadius = 14f * density
                    setStroke((1 * density).roundToInt(), Color.parseColor("#E7DFD8"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (8 * density).roundToInt() }
            }

            val labelCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            labelCol.addView(TextView(this).apply {
                text = "🐟 ${spec.title}"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#1F1A17"))
            })
            labelCol.addView(TextView(this).apply {
                text = if (enabled) "소모성 인앱 상품 (${spec.productId})" else "플레이 스토어 전용"
                textSize = 11.5f
                setTextColor(Color.parseColor("#6E625B"))
            })

            val buyBtn = MaterialButton(this).apply {
                text = billingManager.getFormattedPrice(spec.productId)
                isEnabled = enabled
                alpha = if (enabled) 1f else 0.5f
                setOnClickListener {
                    billingManager.launchPurchase(this@MainActivity, spec.productId)
                }
            }

            row.addView(labelCol)
            row.addView(buyBtn)
            shopProductsContainer.addView(row)
        }
    }

    // --- Collection Grid ---

    private fun renderCollectionGrid() {
        collectionGrid.removeAllViews()
        val density = resources.displayMetrics.density
        val allSkins = CharacterRegistry.getAllSkins(this)
        val ownedIds = wallet.getOwnedSkinIds()
        val selectedId = settings.selectedCharacterId
        val ownedCount = allSkins.count { ownedIds.contains(it.id) }
        tvCollectionCount.text = "보유 중 $ownedCount / ${allSkins.size}"

        val grayFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })

        var idx = 0
        while (idx < allSkins.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (10 * density).roundToInt() }
            }
            for (col in 0 until 2) {
                val spec = allSkins.getOrNull(idx + col)
                if (spec == null) {
                    row.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                    })
                } else {
                    row.addView(buildSkinCard(spec, ownedIds.contains(spec.id), spec.id == selectedId, grayFilter, col == 0, density))
                }
            }
            collectionGrid.addView(row)
            idx += 2
        }
    }

    private fun buildSkinCard(
        spec: SkinSpec,
        owned: Boolean,
        selected: Boolean,
        grayFilter: ColorMatrixColorFilter,
        addEndMargin: Boolean,
        density: Float
    ): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val p = (12 * density).roundToInt()
            setPadding(p, p, p, p)
            background = GradientDrawable().apply {
                setColor(if (selected) Color.parseColor("#FFF1E5") else Color.WHITE)
                cornerRadius = 16f * density
                setStroke(
                    ((if (selected) 2f else 1f) * density).roundToInt(),
                    if (selected) Color.parseColor("#EA7A2E") else Color.parseColor("#E7DFD8")
                )
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (addEndMargin) marginEnd = (10 * density).roundToInt()
            }
            setOnClickListener {
                if (!spec.assetAvailable) {
                    Toast.makeText(this@MainActivity, "아직 리소스가 준비 중인 고양이예요.", Toast.LENGTH_SHORT).show()
                } else if (!owned) {
                    Toast.makeText(this@MainActivity, "뽑기 탭에서 획득할 수 있어요!", Toast.LENGTH_SHORT).show()
                } else {
                    settings.selectedCharacterId = spec.id
                    notifyServiceSettingsUpdated()
                    PetHomeWidgetProvider.updateAllWidgets(this@MainActivity)
                    refreshCurrentCatHero()
                    renderCollectionGrid()
                    Toast.makeText(this@MainActivity, "${spec.displayName}(으)로 변경했어요!", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val badge = TextView(this).apply {
            text = spec.rarity.label
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(spec.rarity.badgeTextColor)
            setPadding((8 * density).roundToInt(), (2 * density).roundToInt(), (8 * density).roundToInt(), (2 * density).roundToInt())
            background = GradientDrawable().apply {
                setColor(spec.rarity.badgeBgColor)
                cornerRadius = 12f * density
            }
        }

        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams((72 * density).roundToInt(), (72 * density).roundToInt()).apply {
                topMargin = (6 * density).roundToInt()
            }
            val bmp = CharacterRegistry.loadPreviewBitmap(this@MainActivity, spec.id)
                ?: CharacterRegistry.loadPreviewBitmap(this@MainActivity, "cat_momo")
            if (bmp != null) setImageBitmap(bmp)
            if (!owned || !spec.assetAvailable) {
                colorFilter = grayFilter
                alpha = 0.42f
            }
        }

        val nameTv = TextView(this).apply {
            text = spec.displayName
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1F1A17"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6 * density).roundToInt() }
        }

        val statusTv = TextView(this).apply {
            text = when {
                !spec.assetAvailable -> "준비 중"
                selected -> "✓ 장착 중"
                owned -> "탭하여 장착"
                else -> "🔒 미보유"
            }
            textSize = 11.5f
            setTextColor(
                when {
                    selected -> Color.parseColor("#C55E19")
                    owned -> Color.parseColor("#1B7F4B")
                    else -> Color.parseColor("#6E625B")
                }
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (2 * density).roundToInt() }
        }

        card.addView(badge)
        card.addView(iv)
        card.addView(nameTv)
        card.addView(statusTv)
        return card
    }

    // --- Settings Widget Background Picker ---

    private fun renderSettingsWidgetBgPicker() {
        settingsWidgetBgContainer.removeAllViews()
        val density = resources.displayMetrics.density
        val currentBg = settings.widgetBackgroundId
        for (bg in PetHomeWidgetProvider.BACKGROUNDS) {
            val selected = bg.id == currentBg
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                val p = (8 * density).roundToInt()
                setPadding(p, p, p, p)
                background = GradientDrawable().apply {
                    setColor(if (selected) Color.parseColor("#FFF1E5") else Color.parseColor("#FAF7F4"))
                    cornerRadius = 12f * density
                    setStroke(
                        ((if (selected) 2f else 1f) * density).roundToInt(),
                        Color.parseColor(if (selected) "#EA7A2E" else "#E7DFD8")
                    )
                }
                layoutParams = LinearLayout.LayoutParams(
                    (78 * density).roundToInt(),
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (8 * density).roundToInt() }
                setOnClickListener {
                    settings.widgetBackgroundId = bg.id
                    PetHomeWidgetProvider.updateAllWidgets(this@MainActivity)
                    renderSettingsWidgetBgPicker()
                    Toast.makeText(this@MainActivity, "위젯 배경을 '${bg.label}'(으)로 바꿨어요.", Toast.LENGTH_SHORT).show()
                }
            }
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams((48 * density).roundToInt(), (48 * density).roundToInt())
                val resId = resources.getIdentifier(bg.id, "drawable", packageName)
                if (resId != 0) setImageResource(resId) else setBackgroundColor(bg.fallbackColor)
            }
            val tv = TextView(this).apply {
                text = bg.label
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1F1A17"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (4 * density).roundToInt() }
            }
            card.addView(iv)
            card.addView(tv)
            settingsWidgetBgContainer.addView(card)
        }
    }

    // --- Economy & Sync Helpers ---

    private fun refreshEconomyUi() {
        val bal = wallet.balance
        tvTopChuruPill.text = "🐟 ${bal} 츄르"
        tvHomeChuruBalance.text = "${bal} 츄르"
        progressChuruHour.progress = wallet.hourlyProgressPercent()
        tvHomeNextChuru.text =
            "다음 츄르(+30)까지 ${wallet.formatTimeUntilNextReward()} 남음 · 화면 위 고양이가 켜져 있으면 자동 적립"
        tvHomeInteractionBonus.text =
            "오늘 쓰다듬기 보너스: ${wallet.dailyInteractionCountToday()} / ${ChuruWallet.MAX_DAILY_INTERACTIONS} 츄르"
    }

    private fun refreshCurrentCatHero() {
        val id = CharacterRegistry.resolveUsableCharacterId(this, settings.selectedCharacterId)
        val spec = CharacterRegistry.findById(this, id)
        tvHomeCurrentCatName.text = spec?.displayName ?: "치즈냥 모모"
        CharacterRegistry.loadPreviewBitmap(this, id)?.let { ivHomeCurrentCat.setImageBitmap(it) }
    }

    private fun syncUiFromSettings() {
        updatingUi = true
        switchService.isChecked = settings.serviceEnabled
        switchEdgeHandle.isChecked = settings.edgeHandleEnabled
        toggleEdgeSide.check(if (settings.edgeHandleRightSide) R.id.btnEdgeRight else R.id.btnEdgeLeft)
        switchAlwaysShow.isChecked = settings.alwaysShowMode
        toggleIntensity.check(
            when (settings.mischiefIntensity) {
                MischiefIntensity.GENTLE -> R.id.btnIntensityGentle
                MischiefIntensity.WILD -> R.id.btnIntensityWild
                MischiefIntensity.NORMAL -> R.id.btnIntensityNormal
            }
        )
        tvIntensityDesc.text = settings.mischiefIntensity.description
        switchFoldCover.isChecked = settings.showOnFoldCoverScreen
        switchGravityPhysics.isChecked = settings.gravityPhysicsEnabled
        switchAppPlatforms.isChecked = settings.appPlatformLandingEnabled
        switchWallClimb.isChecked = settings.wallClimbEnabled
        switchBiteOpen.isChecked = settings.biteOpenEffectEnabled
        switchThrowIcon.isChecked = settings.throwIconEnabled
        switchPeekBubble.isChecked = settings.peekBubbleEnabled
        switchLoaf.isChecked = settings.loafEnabled
        switchChatBelly.isChecked = settings.chatBellyBlockEnabled
        updatingUi = false

        refreshCurrentCatHero()
        refreshServiceBadge()
        updateSelectedAppsSummary()
    }

    private fun refreshServiceBadge() {
        val running = settings.serviceEnabled
        val paused = settings.servicePaused
        when {
            running && !paused -> {
                tvServiceBadge.text = "실행 중"
                tvServiceBadge.setBackgroundResource(R.drawable.bg_pill_ok)
                tvServiceBadge.setTextColor(ContextCompat.getColor(this, R.color.pm_ok_text))
            }
            running && paused -> {
                tvServiceBadge.text = "일시정지"
                tvServiceBadge.setBackgroundResource(R.drawable.bg_pill_warn)
                tvServiceBadge.setTextColor(ContextCompat.getColor(this, R.color.pm_warn_text))
            }
            else -> {
                tvServiceBadge.text = "꺼짐"
                tvServiceBadge.setBackgroundResource(R.drawable.bg_pill_warn)
                tvServiceBadge.setTextColor(ContextCompat.getColor(this, R.color.pm_warn_text))
            }
        }
    }

    private fun refreshPermissionCards() {
        val overlayOk = Settings.canDrawOverlays(this)
        tvOverlayPermStatus.text = if (overlayOk) "허용됨" else "다른 앱 위에 고양이를 표시하려면 필요해요"
        btnOverlayPerm.text = if (overlayOk) "완료" else "설정"

        val usageOk = usageDetector.hasUsageStatsPermission()
        tvUsagePermStatus.text = if (usageOk) {
            "허용됨 (선택한 앱 전용 표시·물어뜯기 등장 사용 가능)"
        } else {
            "미허용 (항상 표시 모드는 바로 동작해요)"
        }
        btnUsagePerm.text = if (usageOk) "완료" else "설정"

        val accOk = ScreenInspectorBridge.isAccessibilityEnabled(this)
        tvAccessibilityPermStatus.text = if (accOk) {
            "허용됨 (실제 아이콘 던지기·앱 상단 벽타기 활성)"
        } else {
            "미허용 (실제 아이콘 클릭 차단·앱 상단 인식에 필요)"
        }
        btnAccessibilityPerm.text = if (accOk) "완료" else "설정"
        refreshDetectionLiveStatus(usageOk, accOk)

        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        tvNotifPermStatus.text = if (notifOk) "허용됨" else "상단 알림의 일시정지·종료 버튼을 표시해요"
        btnNotifPerm.text = if (notifOk) "완료" else "허용"
    }

    private fun appLabelFor(pkg: String?): String {
        if (pkg.isNullOrEmpty()) return "없음"
        if (pkg == packageName) return "Pocket Mischief (이 앱)"
        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrNull()
        return if (label.isNullOrEmpty()) pkg else "$label ($pkg)"
    }

    private fun refreshDetectionLiveStatus(usageOk: Boolean, accOk: Boolean) {
        val detected = runCatching { usageDetector.getCurrentForegroundPackage() }.getOrNull()
        val sb = StringBuilder()
        sb.append("현재 앱 인식 (사용 정보 접근): ").append(if (usageOk) "허용됨" else "미허용")
        sb.append("\n감지된 현재 앱: ").append(appLabelFor(detected))
        val lastOther = AppUsageDetector.lastExternalForegroundPackage
        if (!lastOther.isNullOrEmpty() && lastOther != detected) {
            sb.append("\n최근 감지된 다른 앱: ").append(appLabelFor(lastOther))
        }
        if (BuildConfig.ENABLE_ACCESSIBILITY) {
            val a11yPkg = ScreenInspectorBridge.getActiveWindowPackage()
            val icons = ScreenInspectorBridge.getDetectedIcons().size
            val platforms = ScreenInspectorBridge.getDetectedPlatforms().size
            sb.append("\n화면·아이콘 인식 (접근성): ").append(if (accOk) "켜짐" else "꺼짐")
            if (accOk) {
                sb.append("\n접근성이 본 화면: ").append(appLabelFor(a11yPkg))
                sb.append(" · 아이콘 ").append(icons).append("개 · 발판 ").append(platforms).append("개")
            } else {
                sb.append("\nAndroid 13+ 직접 설치 APK는 '앱 정보 > 우측 상단 ⋮ > 제한된 설정 허용' 후 접근성을 켜주세요.")
            }
        }
        tvDetectionLiveStatus.text = sb.toString()
    }

    private fun updateSelectedAppsSummary() {
        val count = settings.allowedAppPackages.size
        if (settings.alwaysShowMode) {
            tvSelectedAppsSummary.text = "항상 표시 ON (물어뜯기 대상 앱 ${count}개)"
            tvSelectedAppsSummary.setTextColor(ContextCompat.getColor(this, R.color.pm_ok_text))
        } else if (count == 0) {
            tvSelectedAppsSummary.text = "선택된 앱이 없으면 캐릭터가 나타나지 않습니다"
            tvSelectedAppsSummary.setTextColor(ContextCompat.getColor(this, R.color.pm_warn_text))
        } else {
            tvSelectedAppsSummary.text = "선택된 앱 ${count}개에서만 고양이가 나타납니다"
            tvSelectedAppsSummary.setTextColor(ContextCompat.getColor(this, R.color.pm_ok_text))
        }
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun notifyServiceSettingsUpdated() {
        if (!settings.serviceEnabled) return
        val intent = Intent(this, PetOverlayService::class.java).apply {
            action = PetOverlayService.ACTION_SETTINGS_UPDATED
        }
        startService(intent)
    }

    private fun triggerPreviewEffect(effectType: Layer2EffectType) {
        if (!settings.serviceEnabled) {
            Toast.makeText(this, "먼저 홈 탭에서 고양이를 켜 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        startService(Intent(this, PetOverlayService::class.java).apply {
            action = PetOverlayService.ACTION_PREVIEW_EFFECT
            putExtra(PetOverlayService.EXTRA_EFFECT_TYPE, effectType.name)
        })
    }

    private fun triggerPreviewBelly() {
        if (!settings.serviceEnabled) {
            Toast.makeText(this, "먼저 홈 탭에서 고양이를 켜 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        startService(Intent(this, PetOverlayService::class.java).apply {
            action = PetOverlayService.ACTION_PREVIEW_BELLY
        })
    }

    private fun triggerPreviewWallClimb() {
        if (!settings.serviceEnabled) {
            Toast.makeText(this, "먼저 홈 탭에서 고양이를 켜 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        startService(Intent(this, PetOverlayService::class.java).apply {
            action = PetOverlayService.ACTION_PREVIEW_WALL_CLIMB
        })
    }

    // --- Installed Apps Picker Dialog (preserved from v1.5.1) ---

    private data class AppEntry(val label: String, val packageName: String, val icon: Drawable)

    private fun showAppPickerDialog() {
        val pm = packageManager
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launchIntent, 0)
            .mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == packageName) return@mapNotNull null
                AppEntry(ri.loadLabel(pm).toString(), pkg, ri.loadIcon(pm))
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }

        val selected = settings.allowedAppPackages.toMutableSet()
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_app_picker, null)
        val etSearch = dialogView.findViewById<EditText>(R.id.etSearchApps)
        val rvApps = dialogView.findViewById<RecyclerView>(R.id.rvAppPicker)
        val adapter = AppPickerAdapter(apps, selected)
        rvApps.layoutManager = LinearLayoutManager(this)
        rvApps.adapter = adapter

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                adapter.filter(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        AlertDialog.Builder(this)
            .setTitle("고양이가 등장할 앱 선택")
            .setView(dialogView)
            .setNeutralButton("전체 해제") { _, _ ->
                settings.allowedAppPackages = emptySet()
                updateSelectedAppsSummary()
                notifyServiceSettingsUpdated()
            }
            .setNegativeButton("취소", null)
            .setPositiveButton("저장") { _, _ ->
                settings.allowedAppPackages = selected
                updateSelectedAppsSummary()
                notifyServiceSettingsUpdated()
            }
            .show()
    }

    private class AppPickerAdapter(
        private val allItems: List<AppEntry>,
        private val selectedPackages: MutableSet<String>
    ) : RecyclerView.Adapter<AppPickerAdapter.VH>() {

        private var filtered: List<AppEntry> = allItems

        fun filter(query: String) {
            val q = query.trim().lowercase()
            filtered = if (q.isEmpty()) allItems else allItems.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app_picker, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = filtered.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = filtered[position]
            holder.ivIcon.setImageDrawable(item.icon)
            holder.tvLabel.text = item.label
            holder.tvPkg.text = item.packageName
            holder.cb.setOnCheckedChangeListener(null)
            holder.cb.isChecked = selectedPackages.contains(item.packageName)
            holder.itemView.setOnClickListener { holder.cb.toggle() }
            holder.cb.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) selectedPackages.add(item.packageName) else selectedPackages.remove(item.packageName)
            }
        }

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val ivIcon: ImageView = v.findViewById(R.id.ivAppIcon)
            val tvLabel: TextView = v.findViewById(R.id.tvAppLabel)
            val tvPkg: TextView = v.findViewById(R.id.tvAppPackage)
            val cb: CheckBox = v.findViewById(R.id.cbAppSelected)
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val TAB_HOME = "home"
        const val TAB_GACHA = "gacha"
        const val TAB_COLLECTION = "collection"
        const val TAB_SETTINGS = "settings"
    }
}
