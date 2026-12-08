package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ai.configureAppCheck
import com.example.ui.GramToonStudioApp
import com.example.ui.theme.GramToonStudioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModel
        configureAppCheck(this, intent)

        // STEP 2: Enable edge-to-edge and render GramToon Studio
        enableEdgeToEdge()
        setContent {
            GramToonStudioTheme {
                GramToonStudioApp()
            }
        }
    }
}
