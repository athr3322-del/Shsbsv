package com.cliche.keyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private val edits = mutableListOf<EditText>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        fun tv(t: String, size: Float): TextView = TextView(this).apply {
            text = t
            textSize = size
            setPadding(0, pad / 2, 0, pad / 2)
        }

        root.addView(tv("كيبورد الكلايش", 22f))
        root.addView(tv("أول شي فعّل الكيبورد، بعدين اختاره وقت الكتابة.", 14f))

        root.addView(Button(this).apply {
            text = "1) تفعيل الكيبورد"
            setOnClickListener {
                this@MainActivity.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
        })
        root.addView(Button(this).apply {
            text = "2) اختيار الكيبورد للكتابة"
            setOnClickListener {
                val imm = this@MainActivity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
        })

        root.addView(tv("الكلايش (15) — تكدر تعدلها هنا أو من الكيبورد نفسه", 16f))

        for (i in 0 until ClicheStore.COUNT) {
            val e = EditText(this).apply {
                hint = "كليشة ${i + 1}"
                setText(ClicheStore.get(this@MainActivity, i))
                minLines = 1
                maxLines = 6
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            }
            edits.add(e)
            root.addView(e)
        }

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        edits.forEachIndexed { i, e -> e.setText(ClicheStore.get(this, i)) }
    }

    override fun onPause() {
        super.onPause()
        edits.forEachIndexed { i, e -> ClicheStore.set(this, i, e.text.toString().trim()) }
    }
}
