package com.udai.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Floating bubble (v1.3.0) — jab agent doosri app mein kaam kar raha ho
 * (jaise YouTube), screen ke side mein bubble dikhta hai: agent kya kar raha
 * hai (live step), tap = app kholo, ✕ = task roko.
 */
class BubbleService : Service() {

    private var wm: WindowManager? = null
    private var root: LinearLayout? = null
    private var label: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastText = ""

    private val ticker = object : Runnable {
        override fun run() {
            val t = if (AgentLog.currentStep.isNotEmpty()) AgentLog.currentStep else "Agent taiyaar hai"
            if (t != lastText) {
                lastText = t
                label?.text = "🤖  $t"
            }
            handler.postDelayed(this, 600)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundWithNotification()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            addBubble()
        }
        handler.post(ticker)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        root?.let {
            try { wm?.removeView(it) } catch (e: Exception) { }
        }
        root = null
        super.onDestroy()
    }

    private fun startForegroundWithNotification() {
        val channelId = "agent_bubble"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Agent Bubble", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        val notif = builder
            .setContentTitle("Udai Agent kaam kar raha hai")
            .setContentText("Bubble screen par hai — tap karke dekho agent kya kar raha hai")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openIntent)
            .build()
        startForeground(42, notif)
    }

    private fun addBubble() {
        wm = getSystemService(WindowManager::class.java)
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val pill = GradientDrawable().apply {
            setColor(0xE61F1F1F.toInt())
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), 0xFF5F6368.toInt())
        }

        label = TextView(this).apply {
            text = "🤖  Agent taiyaar hai"
            setTextColor(Color.WHITE)
            textSize = 12.5f
            maxWidth = dp(230)
            setPadding(dp(14), dp(9), dp(8), dp(9))
            isSingleLine = false
            maxLines = 2
        }
        val stop = TextView(this).apply {
            text = "✕"
            setTextColor(0xFFFF8A80.toInt())
            textSize = 15f
            setPadding(dp(6), dp(9), dp(13), dp(9))
            setOnClickListener {
                StepExecutor.stopRequested = true
                AgentLog.step("Bubble se task roka gaya")
            }
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = pill
            addView(label)
            addView(stop)
        }
        root = layout

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(6)
            y = 0
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        layout.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params!!.x; startY = params!!.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (Math.abs(dx) > 12 || Math.abs(dy) > 12) moved = true
                    params!!.x = startX - dx
                    params!!.y = startY + dy
                    try { wm?.updateViewLayout(v, params) } catch (e: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val open = Intent(this@BubbleService, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        startActivity(open)
                    }
                    true
                }
                else -> false
            }
        }

        try {
            wm?.addView(layout, params)
        } catch (e: Exception) {
            root = null
        }
    }
}
