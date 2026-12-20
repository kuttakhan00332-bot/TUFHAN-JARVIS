package com.tufhan.jarvis

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val message = TextView(this).apply {
            text = "TUFHAN JARVIS\n\nNamaste Dost!"
            textSize = 26f
            gravity = android.view.Gravity.CENTER
        }

        setContentView(message)
    }
}
