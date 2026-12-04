package com.silentcall.p0.service

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class OverlayController(
    private val context: Context,
    private val onSpeaker: () -> Unit,
    private val onNext: () -> Unit,
    private val onStop: () -> Unit
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var root: View? = null

    private var statusView: TextView? = null
    private var questionView: TextView? = null
    private var timerView: TextView? = null
    private var speakerView: TextView? = null

    fun show(): Boolean {
        if (root != null) return true
        if (!Settings.canDrawOverlays(context)) return false

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(Color.parseColor("#E61C1C1E"))
                setStroke(dp(1), Color.parseColor("#40FFFFFF"))
            }
        }

        val title = TextView(context).apply {
            text = "SilentCall P0"
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        container.addView(title)

        statusView = TextView(context).apply {
            text = "正在准备"
            setTextColor(Color.parseColor("#AEAEB2"))
            textSize = 13f
        }
        container.addView(statusView)

        questionView = TextView(context).apply {
            text = ""
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(0, dp(6), 0, dp(2))
        }
        container.addView(questionView)

        timerView = TextView(context).apply {
            text = "00:00"
            setTextColor(Color.parseColor("#0A84FF"))
            textSize = 22f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        container.addView(timerView)

        speakerView = TextView(context).apply {
            text = "免提：未确认"
            setTextColor(Color.parseColor("#FF9F0A"))
            textSize = 13f
            setPadding(0, dp(2), 0, dp(6))
        }
        container.addView(speakerView)

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        row.addView(button("我已开免提", "#0A84FF", onSpeaker), weightParams())
        row.addView(button("下一句", "#3A3A3C", onNext), weightParams())
        row.addView(button("结束", "#FF453A", onStop), weightParams())
        container.addView(row)

        val wrapper = FrameLayout(context).apply {
            setPadding(dp(14), 0, dp(14), 0)
            addView(container)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP
            y = dp(72)
        }

        return runCatching {
            windowManager.addView(wrapper, params)
            root = wrapper
            true
        }.getOrDefault(false)
    }

    fun hide() {
        root?.let { runCatching { windowManager.removeView(it) } }
        root = null
        statusView = null
        questionView = null
        timerView = null
        speakerView = null
    }

    fun setStatus(text: String) {
        statusView?.text = text
    }

    fun setQuestion(text: String) {
        questionView?.text = text
    }

    fun setTimer(text: String) {
        timerView?.text = text
    }

    fun setSpeaker(on: Boolean) {
        speakerView?.text = if (on) "免提：已确认" else "免提：未确认"
        speakerView?.setTextColor(Color.parseColor(if (on) "#30D158" else "#FF9F0A"))
    }

    private fun button(text: String, color: String, action: () -> Unit): Button =
        Button(context).apply {
            this.text = text
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(Color.parseColor(color))
            setOnClickListener { action() }
        }

    private fun weightParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginStart = dp(4)
            marginEnd = dp(4)
        }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
