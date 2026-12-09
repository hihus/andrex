package com.hrex.rexnative

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.hrex.rexnative.state.AppViewModel
import com.hrex.rexnative.state.HostStore
import com.hrex.rexnative.ui.RexApp
import com.hrex.rexnative.ui.RexTheme

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(
            LocaleHelper.wrap(newBase, HostStore(newBase).language),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The activity launches with the splash theme, then switches to the
        // regular dark theme before the first Compose frame.
        setTheme(R.style.Theme_RexNative)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        requestedOrientation = OrientationHelper.requestedOrientation(
            HostStore(this).orientation,
        )
        setContent {
            RexTheme {
                RexApp(viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onForeground()
    }

    override fun onStop() {
        super.onStop()
        viewModel.onBackground()
    }
}
