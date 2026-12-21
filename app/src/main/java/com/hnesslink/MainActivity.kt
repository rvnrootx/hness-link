package com.hnesslink

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hnesslink.ui.HnessLinkRoot
import com.hnesslink.ui.HnessViewModel
import com.hnesslink.ui.theme.HnessLinkTheme

class MainActivity : ComponentActivity() {

    private val viewModel: HnessViewModel by viewModels {
        HnessViewModel.factory(application as HnessLinkApp)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            val state by viewModel.settingsState.collectAsStateWithLifecycle()
            HnessLinkTheme(fontSize = state.settings.fontSize) {
                HnessLinkRoot(viewModel)
            }
        }
    }
}
