package com.pinyinkeys.ime

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout

/** Debug builds only: one focused text box for the on-device tests to type into. */
class TestFieldActivity : Activity() {
    lateinit var field: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        field = EditText(this).apply {
            // Plain text without automatic capitals, so typed words come out as typed.
            // Tests can ask for another kind of field with the "type" extra.
            inputType = when (intent.getStringExtra("type")) {
                "caps" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                "number" -> InputType.TYPE_CLASS_NUMBER
                "password" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            }
            contentDescription = "test field"
        }
        setContentView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(field) })
        field.requestFocus()
    }
}
