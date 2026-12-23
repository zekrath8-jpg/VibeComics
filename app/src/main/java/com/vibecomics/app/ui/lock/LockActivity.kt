package com.vibecomics.app.ui.lock

import android.os.Bundle
import android.view.View
import android.widget.GridLayout
import androidx.appcompat.app.AppCompatActivity
import com.vibecomics.app.R
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.Session
import com.vibecomics.app.core.toast
import com.vibecomics.app.databinding.ActivityLockBinding

class LockActivity : AppCompatActivity() {

    private lateinit var b: ActivityLockBinding
    private var pin = ""
    private var creating = false
    private var firstPin = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(if (Prefs.theme == "ios") R.style.Theme_VibeIOS else R.style.Theme_VibeGlass)
        super.onCreate(savedInstanceState)
        b = ActivityLockBinding.inflate(layoutInflater)
        setContentView(b.root)

        creating = intent.getBooleanExtra("create", false)
        b.hint.text = if (creating) "یک رمز ۴ رقمی بسازید" else "رمز عبور را وارد کنید"

        buildKeypad()
        updateDots()
    }

    private fun buildKeypad() {
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "clr", "0", "del")
        b.keypad.removeAllViews()
        b.keypad.rowCount = 4
        b.keypad.columnCount = 3
        for (k in keys) {
            val v = layoutInflater.inflate(R.layout.item_key, b.keypad, false)
            val tv = v.findViewById<android.widget.TextView>(R.id.keyLabel)
            when (k) {
                "clr" -> { tv.text = "پاک کردن"; tv.textSize = 13f }
                "del" -> { tv.text = "⌫"; tv.textSize = 22f }
                else -> tv.text = k
            }
            v.setOnClickListener { onKey(k) }
            val params = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply {
                width = 0
                setMargins(8, 8, 8, 8)
            }
            v.layoutParams = params
            b.keypad.addView(v)
        }
    }

    private fun onKey(k: String) {
        when (k) {
            "clr" -> { pin = ""; updateDots() }
            "del" -> if (pin.isNotEmpty()) { pin = pin.dropLast(1); updateDots() }
            else -> {
                if (pin.length >= 4) return
                pin += k
                updateDots()
                if (pin.length == 4) submit()
            }
        }
    }

    private fun submit() {
        if (creating) {
            if (firstPin.isEmpty()) {
                firstPin = pin
                pin = ""
                updateDots()
                b.hint.text = "دوباره وارد کنید"
            } else if (pin == firstPin) {
                Prefs.pinHash = Prefs.hashPin(pin)
                Prefs.lockEnabled = true
                Session.unlock()
                finish()
            } else {
                toast("رمز‌ها یکسان نیستند")
                firstPin = ""
                pin = ""
                b.hint.text = "یک رمز ۴ رقمی بسازید"
                updateDots()
            }
        } else {
            if (Prefs.verifyPin(pin)) {
                Session.unlock()
                finish()
            } else {
                toast("رمز اشتباه است")
                pin = ""
                updateDots()
            }
        }
    }

    private fun updateDots() {
        val count = 4
        for (i in 0 until b.dots.childCount) {
            val d = b.dots.getChildAt(i)
            d.setBackgroundResource(
                if (i < pin.length) R.drawable.bg_pin_dot else R.drawable.bg_dot
            )
            d.visibility = View.VISIBLE
        }
        // grow dots visually with pin length up to 6
        while (b.dots.childCount < count) {
            val v = View(this).apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(14, 14).apply {
                    marginEnd = 10
                }
                setBackgroundResource(R.drawable.bg_dot)
            }
            b.dots.addView(v)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // exiting the lock screen is only allowed via successful unlock
        if (creating) super.onBackPressed()
    }
}
