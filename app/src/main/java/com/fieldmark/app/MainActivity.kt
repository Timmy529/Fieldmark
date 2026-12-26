package com.fieldmark.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.fieldmark.app.ui.FieldmarkNav
import com.fieldmark.app.ui.theme.FieldmarkTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { FieldmarkTheme { FieldmarkNav() } }
    }

    override fun onStart() {
        super.onStart()
        // Network access may have been allowed or blocked in Android's settings meanwhile.
        (application as FieldmarkApplication).online.refresh()
    }
}
