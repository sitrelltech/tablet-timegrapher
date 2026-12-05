// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sitrelltech.tablettimegrapher.core.Phase
import com.sitrelltech.tablettimegrapher.settings.ThemeChoice
import com.sitrelltech.tablettimegrapher.ui.Android9Layers
import com.sitrelltech.tablettimegrapher.ui.bench.BenchScreen
import com.sitrelltech.tablettimegrapher.ui.theme.TimegrapherTheme

class MainActivity : ComponentActivity() {
    private val vm: BenchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Before anything is composed: Compose settles how it keeps its layers with the first one.
        Android9Layers.allow()
        super.onCreate(savedInstanceState)
        // Off screen the take goes on, and nothing is fetched to be drawn.
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> vm.engine.setVisible(true)
                    Lifecycle.Event.ON_STOP -> vm.engine.setVisible(false)
                    else -> {}
                }
            },
        )
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            val phase by vm.engine.phase.collectAsStateWithLifecycle()
            val dark = when (settings.theme) {
                ThemeChoice.System -> isSystemInDarkTheme()
                ThemeChoice.Dark -> true
                ThemeChoice.Light -> false
            }

            // The system bars take the window's colour, with icons that show on it.
            LaunchedEffect(dark) {
                val bars = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            LaunchedEffect(settings.lockLandscape) {
                requestedOrientation = if (settings.lockLandscape) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
            // A take in progress keeps the tablet awake, and so does one being finished.
            val awake = settings.keepScreenOn &&
                (phase == Phase.Listening || phase == Phase.Starting || phase == Phase.Stopping)
            DisposableEffect(awake) {
                if (awake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }

            // Whether the take being asked for is a Positions Test, across the permission question.
            var test by remember { mutableStateOf(false) }
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) {
                    vm.listen(test)
                } else {
                    vm.engine.report(
                        "The microphone is not allowed. Allow it for this app in Android's Settings, then press Listen.",
                    )
                }
            }
            TimegrapherTheme(dark, settings.textScale) {
                BenchScreen(
                    vm,
                    onListen = { asTest ->
                        test = asTest
                        val allowed = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        if (vm.needsMicrophone && !allowed) ask.launch(Manifest.permission.RECORD_AUDIO) else vm.listen(asTest)
                    },
                )
            }
        }
    }
}
