package com.pocketmischief.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.pocketmischief.app.service.PetOverlayService

/**
 * v0.1.0 Minimal launcher Activity to grant overlay permission and start/stop PetOverlayService.
 */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }
        val title = TextView(this).apply {
            text = "Pocket Mischief v0.1.0"
            textSize = 22f
        }
        val btnStart = Button(this).apply {
            text = "고양이 오버레이 시작"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } else {
                    ContextCompat.startForegroundService(
                        this@MainActivity,
                        Intent(this@MainActivity, PetOverlayService::class.java)
                    )
                }
            }
        }
        val btnStop = Button(this).apply {
            text = "오버레이 종료"
            setOnClickListener {
                stopService(Intent(this@MainActivity, PetOverlayService::class.java))
            }
        }
        root.addView(title)
        root.addView(btnStart)
        root.addView(btnStop)
        setContentView(root)
    }
}
