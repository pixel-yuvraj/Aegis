package com.aegis.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            // The one graph for the process lives on the Application; this is where it reaches
            // composition.
            App((application as AegisApplication).graph)
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}