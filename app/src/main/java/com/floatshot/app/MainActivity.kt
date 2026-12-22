package com.floatshot.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.floatshot.app.ui.MainRoute
import com.floatshot.app.ui.MainViewModel
import com.floatshot.app.ui.theme.FloatShotTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            FloatShotTheme {
                MainRoute(viewModel)
            }
        }
    }
}
