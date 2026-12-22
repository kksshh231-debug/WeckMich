package com.andik.wecker.alarm

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.andik.wecker.R
import com.andik.wecker.model.Alarm
import com.andik.wecker.model.Format

/**
 * Fest stehendes Popup am oberen Bildschirmrand (WindowManager-Overlay). Einige Hersteller-Oberflächen
 * (z. B. One UI) blenden normale Heads-up-Banner nach ca. 5 s aus; dieses Popup bleibt, bis es
 * geschlossen wird oder der Dienst es entfernt ([dismiss]).
 */
object AlarmOverlay {
    private var view: View? = null
    private var manager: WindowManager? = null

    fun show(context: Context, alarm: Alarm, compact: Boolean = true) {
        runCatching {
            dismiss()
            val app = context.applicationContext
            val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val dp = app.resources.displayMetrics.density
            fun px(v: Int) = (v * dp).toInt()
            fun send(action: String) {
                runCatching {
                    app.startService(Intent(app, AlarmService::class.java).setAction(action).putExtra(Alarms.EXTRA_ID, alarm.id))
                }
            }

            if (compact) {
                showCompact(app, wm, alarm) { send(it) }
                return@runCatching
            }
            val card = LinearLayout(app).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(20), px(16), px(20), px(12))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#F2202124"))
                    cornerRadius = 20 * dp
                }
                elevation = 12 * dp
                isClickable = true
                setOnClickListener { send(AlarmService.ACTION_DISMISS) }
            }
            card.addView(TextView(app).apply {
                text = Format.time(alarm.hour, alarm.minute)
                setTextColor(Color.WHITE)
                textSize = 32f
            })
            alarm.label.takeIf { it.isNotBlank() }?.let { label ->
                card.addView(TextView(app).apply {
                    text = label
                    setTextColor(Color.parseColor("#DDFFFFFF"))
                    textSize = 16f
                    maxLines = 2
                })
            }
            val buttons = LinearLayout(app).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
            }
            fun button(textRes: Int, action: String) = Button(app, null, android.R.attr.borderlessButtonStyle).apply {
                setText(textRes)
                setTextColor(Color.parseColor("#8AB4F8"))
                setOnClickListener { send(action) }
            }
            buttons.addView(button(R.string.overlay_snooze, AlarmService.ACTION_SNOOZE))
            buttons.addView(button(R.string.overlay_dismiss, AlarmService.ACTION_DISMISS))
            card.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            val statusBar = app.resources.getIdentifier("status_bar_height", "dimen", "android")
                .takeIf { it > 0 }?.let { app.resources.getDimensionPixelSize(it) } ?: px(24)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP
                x = 0
                y = statusBar + px(8)
                horizontalMargin = 0.03f
            }
            wm.addView(card, lp)
            manager = wm
            view = card
        }
    }

    private fun showCompact(app: Context, wm: WindowManager, alarm: Alarm, send: (String) -> Unit) {
        val dp = app.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val root = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val pill = LinearLayout(app).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(42)
            setPadding(px(14), px(4), px(8), px(4))
            background = GradientDrawable().apply { setColor(Color.parseColor("#E8202124")); cornerRadius = 999f }
            elevation = 10 * dp
            isClickable = true
            setOnClickListener { send(AlarmService.ACTION_DISMISS) }
        }
        pill.addView(android.widget.ImageView(app).apply {
            setImageResource(R.drawable.ic_stat_alarm)
            setColorFilter(Color.WHITE)
        }, LinearLayout.LayoutParams(px(18), px(18)).apply { rightMargin = px(8) })
        alarm.label.takeIf { it.isNotBlank() }?.let { label ->
            pill.addView(TextView(app).apply {
                text = label
                setTextColor(Color.parseColor("#DDFFFFFF"))
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                maxWidth = px(160)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = px(8) })
        }
        pill.addView(TextView(app).apply {
            text = Format.time(alarm.hour, alarm.minute)
            setTextColor(Color.WHITE)
            textSize = 16f
        })
        val buttons = LinearLayout(app).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(px(8), px(2), px(8), px(2))
            background = GradientDrawable().apply { setColor(Color.parseColor("#E8202124")); cornerRadius = 999f }
        }
        fun small(textRes: Int, action: String) = Button(app, null, android.R.attr.borderlessButtonStyle).apply {
            setText(textRes)
            textSize = 13f
            minHeight = px(36)
            minimumHeight = px(36)
            setTextColor(Color.parseColor("#8AB4F8"))
            setOnClickListener { send(action) }
        }
        buttons.addView(small(R.string.overlay_snooze, AlarmService.ACTION_SNOOZE))
        buttons.addView(small(R.string.overlay_dismiss, AlarmService.ACTION_DISMISS))
        val chevron = TextView(app).apply {
            text = "⌄"
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(px(10), 0, px(10), 0)
            setOnClickListener { buttons.visibility = if (buttons.visibility == View.GONE) View.VISIBLE else View.GONE }
        }
        pill.addView(chevron)
        root.addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(4) })
        val statusBar = app.resources.getIdentifier("status_bar_height", "dimen", "android")
            .takeIf { it > 0 }?.let { app.resources.getDimensionPixelSize(it) } ?: px(24)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = statusBar + px(6)
        }
        wm.addView(root, lp)
        manager = wm
        view = root
    }

    fun dismiss() {
        val v = view ?: return
        view = null
        runCatching { manager?.removeViewImmediate(v) }
        manager = null
    }
}
