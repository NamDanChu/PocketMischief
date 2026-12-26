package com.pocketmischief.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.pocketmischief.app.character.AnimationPlayer
import com.pocketmischief.app.character.Layer2EffectType
import com.pocketmischief.app.detection.AppUsageDetector
import com.pocketmischief.app.detection.InstalledAppInfo
import com.pocketmischief.app.service.PetOverlayService
import com.pocketmischief.app.settings.MischiefIntensity
import com.pocketmischief.app.settings.PetSettings

class MainActivity : AppCompatActivity() {

    private lateinit var settings: PetSettings
    private lateinit var usageDetector: AppUsageDetector

    private lateinit var tvServiceBadge: TextView
    private lateinit var switchService: MaterialSwitch
    private lateinit var tvOverlayPermStatus: TextView
    private lateinit var btnOverlayPerm: MaterialButton
    private lateinit var tvUsagePermStatus: TextView
    private lateinit var btnUsagePerm: MaterialButton
    private lateinit var tvNotifPermStatus: TextView
    private lateinit var btnNotifPerm: MaterialButton
    private lateinit var characterContainer: LinearLayout
    private lateinit var tvSelectedAppsSummary: TextView
    private lateinit var btnSelectApps: MaterialButton
    private lateinit var switchAllowWithoutUsage: MaterialSwitch
    private lateinit var tvIntensityDesc: TextView
    private lateinit var toggleIntensity: MaterialButtonToggleGroup
    private lateinit var switchBiteOpen: MaterialSwitch
    private lateinit var switchFoldCover: MaterialSwitch
    private lateinit var switchThrowIcon: MaterialSwitch
    private lateinit var switchPeekBubble: MaterialSwitch
    private lateinit var switchLoaf: MaterialSwitch
    private lateinit var btnPreviewBite: MaterialButton
    private lateinit var btnPreviewThrow: MaterialButton
    private lateinit var btnPreviewBubble: MaterialButton

    private val characterCards = mutableMapOf<String, View>()
    private var suppressSwitchCallbacks = false

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionCards()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settings = PetSettings(this)
        usageDetector = AppUsageDetector(this)

        bindViews()
        setupCharacterCards()
        setupListeners()
        syncUiFromSettings()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionCards()
        syncUiFromSettings()
    }

    private fun bindViews() {
        tvServiceBadge = findViewById(R.id.tvServiceBadge)
        switchService = findViewById(R.id.switchService)
        tvOverlayPermStatus = findViewById(R.id.tvOverlayPermStatus)
        btnOverlayPerm = findViewById(R.id.btnOverlayPerm)
        tvUsagePermStatus = findViewById(R.id.tvUsagePermStatus)
        btnUsagePerm = findViewById(R.id.btnUsagePerm)
        tvNotifPermStatus = findViewById(R.id.tvNotifPermStatus)
        btnNotifPerm = findViewById(R.id.btnNotifPerm)
        characterContainer = findViewById(R.id.characterContainer)
        tvSelectedAppsSummary = findViewById(R.id.tvSelectedAppsSummary)
        btnSelectApps = findViewById(R.id.btnSelectApps)
        switchAllowWithoutUsage = findViewById(R.id.switchAllowWithoutUsage)
        tvIntensityDesc = findViewById(R.id.tvIntensityDesc)
        toggleIntensity = findViewById(R.id.toggleIntensity)
        switchBiteOpen = findViewById(R.id.switchBiteOpen)
        switchFoldCover = findViewById(R.id.switchFoldCover)
        switchThrowIcon = findViewById(R.id.switchThrowIcon)
        switchPeekBubble = findViewById(R.id.switchPeekBubble)
        switchLoaf = findViewById(R.id.switchLoaf)
        btnPreviewBite = findViewById(R.id.btnPreviewBite)
        btnPreviewThrow = findViewById(R.id.btnPreviewThrow)
        btnPreviewBubble = findViewById(R.id.btnPreviewBubble)
    }

    private fun setupCharacterCards() {
        characterContainer.removeAllViews()
        characterCards.clear()
        val inflater = LayoutInflater.from(this)
        for (charId in PetSettings.AVAILABLE_CHARACTERS) {
            val card = inflater.inflate(R.layout.item_character_card, characterContainer, false)
            val iv = card.findViewById<ImageView>(R.id.ivCatPreview)
            val tv = card.findViewById<TextView>(R.id.tvCatName)
            val meta = AnimationPlayer.loadCharacterMetadata(this, charId)
            val bmp = AnimationPlayer.loadPreviewBitmap(this, charId)
            if (bmp != null) iv.setImageBitmap(bmp)
            tv.text = meta?.displayName ?: charId
            card.setOnClickListener {
                settings.selectedCharacterId = charId
                updateCharacterCardSelection()
                notifyServiceSettingsUpdated()
            }
            characterContainer.addView(card)
            characterCards[charId] = card
        }
        updateCharacterCardSelection()
    }

    private fun updateCharacterCardSelection() {
        val selected = settings.selectedCharacterId
        for ((id, card) in characterCards) {
            card.setBackgroundResource(
                if (id == selected) R.drawable.bg_card_selected else R.drawable.bg_card_normal
            )
        }
    }

    private fun setupListeners() {
        switchService.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            if (isChecked) {
                if (!Settings.canDrawOverlays(this)) {
                    suppressSwitchCallbacks = true
                    switchService.isChecked = false
                    suppressSwitchCallbacks = false
                    Toast.makeText(this, "먼저 오버레이 권한을 허용해 주세요.", Toast.LENGTH_SHORT).show()
                    openOverlayPermissionSettings()
                    return@setOnCheckedChangeListener
                }
                settings.serviceEnabled = true
                ContextCompat.startForegroundService(this, Intent(this, PetOverlayService::class.java))
            } else {
                settings.serviceEnabled = false
                stopService(Intent(this, PetOverlayService::class.java))
            }
            refreshServiceBadge()
        }

        btnOverlayPerm.setOnClickListener { openOverlayPermissionSettings() }
        btnUsagePerm.setOnClickListener {
            runCatching {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }.onFailure {
                Toast.makeText(this, "설정 > 앱 사용 기록 접근에서 허용해 주세요.", Toast.LENGTH_SHORT).show()
            }
        }
        btnNotifPerm.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                Toast.makeText(this, "이미 알림이 허용되어 있어요.", Toast.LENGTH_SHORT).show()
            }
        }

        btnSelectApps.setOnClickListener { showAppPickerDialog() }

        switchAllowWithoutUsage.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            settings.allowWithoutUsagePermission = isChecked
            updateSelectedAppsSummary()
            notifyServiceSettingsUpdated()
        }

        toggleIntensity.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressSwitchCallbacks) return@addOnButtonCheckedListener
            val intensity = when (checkedId) {
                R.id.btnIntensityGentle -> MischiefIntensity.GENTLE
                R.id.btnIntensityWild -> MischiefIntensity.WILD
                else -> MischiefIntensity.NORMAL
            }
            settings.mischiefIntensity = intensity
            tvIntensityDesc.text = intensity.description
            notifyServiceSettingsUpdated()
        }

        switchBiteOpen.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            settings.biteOpenEffectEnabled = isChecked
            notifyServiceSettingsUpdated()
        }

        switchFoldCover.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            settings.showOnFoldCoverScreen = isChecked
            notifyServiceSettingsUpdated()
        }

        switchThrowIcon.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            settings.throwIconEnabled = isChecked
            notifyServiceSettingsUpdated()
        }

        switchPeekBubble.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            settings.peekBubbleEnabled = isChecked
            notifyServiceSettingsUpdated()
        }

        switchLoaf.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            settings.loafEnabled = isChecked
            notifyServiceSettingsUpdated()
        }

        btnPreviewBite.setOnClickListener { triggerPreviewEffect(Layer2EffectType.BITE_OPEN) }
        btnPreviewThrow.setOnClickListener { triggerPreviewEffect(Layer2EffectType.THROW_ICON) }
        btnPreviewBubble.setOnClickListener { triggerPreviewEffect(Layer2EffectType.PEEK_BUBBLE) }
    }

    private fun triggerPreviewEffect(effectType: Layer2EffectType) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "미리보기를 위해 오버레이 권한을 먼저 허용해 주세요.", Toast.LENGTH_SHORT).show()
            openOverlayPermissionSettings()
            return
        }
        settings.serviceEnabled = true
        val intent = Intent(this, PetOverlayService::class.java).apply {
            action = PetOverlayService.ACTION_PREVIEW_EFFECT
            putExtra(PetOverlayService.EXTRA_EFFECT_TYPE, effectType.name)
        }
        ContextCompat.startForegroundService(this, intent)
        syncUiFromSettings()
    }

    private fun syncUiFromSettings() {
        suppressSwitchCallbacks = true
        switchService.isChecked = settings.serviceEnabled && Settings.canDrawOverlays(this)
        switchAllowWithoutUsage.isChecked = settings.allowWithoutUsagePermission
        switchBiteOpen.isChecked = settings.biteOpenEffectEnabled
        switchFoldCover.isChecked = settings.showOnFoldCoverScreen
        switchThrowIcon.isChecked = settings.throwIconEnabled
        switchPeekBubble.isChecked = settings.peekBubbleEnabled
        switchLoaf.isChecked = settings.loafEnabled

        val intensity = settings.mischiefIntensity
        tvIntensityDesc.text = intensity.description
        val targetBtn = when (intensity) {
            MischiefIntensity.GENTLE -> R.id.btnIntensityGentle
            MischiefIntensity.NORMAL -> R.id.btnIntensityNormal
            MischiefIntensity.WILD -> R.id.btnIntensityWild
        }
        toggleIntensity.check(targetBtn)
        suppressSwitchCallbacks = false

        updateCharacterCardSelection()
        updateSelectedAppsSummary()
        refreshServiceBadge()
    }

    private fun refreshServiceBadge() {
        val active = settings.serviceEnabled && Settings.canDrawOverlays(this)
        tvServiceBadge.text = if (active) "실행 중" else "대기 중"
        tvServiceBadge.setBackgroundResource(if (active) R.drawable.bg_pill_ok else R.drawable.bg_pill_warn)
        tvServiceBadge.setTextColor(
            ContextCompat.getColor(this, if (active) R.color.pm_ok_text else R.color.pm_warn_text)
        )
    }

    private fun refreshPermissionCards() {
        val overlayOk = Settings.canDrawOverlays(this)
        tvOverlayPermStatus.text = if (overlayOk) "허용됨" else "다른 앱 위에 고양이를 표시하려면 필요해요"
        btnOverlayPerm.text = if (overlayOk) "완료" else "설정"

        val usageOk = usageDetector.hasUsageStatsPermission()
        tvUsagePermStatus.text = if (usageOk) {
            "허용됨 (선택한 앱에서만 고양이가 등장해요)"
        } else {
            "미허용 (없어도 기본 모드로 바로 사용 가능)"
        }
        btnUsagePerm.text = if (usageOk) "완료" else "설정"

        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        tvNotifPermStatus.text = if (notifOk) "허용됨" else "상단 알림의 일시정지·종료 버튼을 표시해요"
        btnNotifPerm.text = if (notifOk) "완료" else "허용"
    }

    private fun updateSelectedAppsSummary() {
        val count = settings.allowedAppPackages.size
        if (count == 0) {
            tvSelectedAppsSummary.text = "선택된 앱이 없으면 캐릭터가 나타나지 않습니다"
            tvSelectedAppsSummary.setTextColor(ContextCompat.getColor(this, R.color.pm_warn_text))
        } else {
            tvSelectedAppsSummary.text = "선택된 앱 ${count}개에서 고양이가 나타납니다"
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
        if (settings.serviceEnabled && Settings.canDrawOverlays(this)) {
            startService(
                Intent(this, PetOverlayService::class.java).apply {
                    action = PetOverlayService.ACTION_SETTINGS_UPDATED
                }
            )
        }
    }

    private fun showAppPickerDialog() {
        val allApps = AppUsageDetector.getInstalledLauncherApps(this)
        val selected = settings.allowedAppPackages.toMutableSet()

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_app_picker, null)
        val etSearch = dialogView.findViewById<EditText>(R.id.etSearchApps)
        val btnSelectAll = dialogView.findViewById<MaterialButton>(R.id.btnSelectAllApps)
        val btnClearAll = dialogView.findViewById<MaterialButton>(R.id.btnClearAllApps)
        val rv = dialogView.findViewById<RecyclerView>(R.id.rvAppPicker)

        val adapter = AppPickerAdapter(allApps, selected)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                adapter.filter(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        btnSelectAll.setOnClickListener { adapter.selectAllVisible() }
        btnClearAll.setOnClickListener {
            selected.clear()
            adapter.notifyDataSetChanged()
        }

        AlertDialog.Builder(this)
            .setTitle("고양이가 나올 앱 선택")
            .setView(dialogView)
            .setPositiveButton("저장") { _, _ ->
                settings.allowedAppPackages = selected
                updateSelectedAppsSummary()
                notifyServiceSettingsUpdated()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private class AppPickerAdapter(
        private val allApps: List<InstalledAppInfo>,
        private val selected: MutableSet<String>
    ) : RecyclerView.Adapter<AppPickerAdapter.VH>() {

        private var filtered: List<InstalledAppInfo> = allApps

        fun filter(query: String) {
            val q = query.trim().lowercase()
            filtered = if (q.isEmpty()) {
                allApps
            } else {
                allApps.filter {
                    it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
                }
            }
            notifyDataSetChanged()
        }

        fun selectAllVisible() {
            filtered.forEach { selected.add(it.packageName) }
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
            holder.cb.isChecked = selected.contains(item.packageName)
            val toggle = {
                if (selected.contains(item.packageName)) {
                    selected.remove(item.packageName)
                } else {
                    selected.add(item.packageName)
                }
                holder.cb.isChecked = selected.contains(item.packageName)
            }
            holder.itemView.setOnClickListener { toggle() }
            holder.cb.setOnClickListener {
                if (holder.cb.isChecked) selected.add(item.packageName) else selected.remove(item.packageName)
            }
        }

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val ivIcon: ImageView = v.findViewById(R.id.ivAppIcon)
            val tvLabel: TextView = v.findViewById(R.id.tvAppLabel)
            val tvPkg: TextView = v.findViewById(R.id.tvAppPackage)
            val cb: CheckBox = v.findViewById(R.id.cbAppSelected)
        }
    }
}
