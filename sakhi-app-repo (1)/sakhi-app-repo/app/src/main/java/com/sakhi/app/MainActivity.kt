package com.sakhi.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.sakhi.app.ui.SakhiRoot
import com.sakhi.app.ui.SakhiViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: SakhiViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            SakhiRoot(viewModel)
        }
    }

    override fun onResume() {
        super.onResume()
        // Permissions or system notification settings may have changed while paused.
        viewModel.onAppResumed()
    }

    companion object {
        const val EXTRA_OPENED_FROM_NOTIFICATION = "opened_from_notification"
    }
}
