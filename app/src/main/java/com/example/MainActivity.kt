package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.musicspeed.feature.MainViewModel
import com.example.musicspeed.feature.MusicSpeedAppShell
import com.example.ui.theme.MusicSpeedTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        splashScreen.setKeepOnScreenCondition { false }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        handleIncomingAudioIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val hasDbEmission by viewModel.hasInitialDbEmission.collectAsStateWithLifecycle()
            var splashDismissed by remember { mutableStateOf(false) }

            LaunchedEffect(hasDbEmission) {
                if (hasDbEmission) {
                    delay(350)
                    splashDismissed = true
                }
            }

            MusicSpeedTheme(
                themeMode = settings.themeMode,
                accentColor = settings.accentColor,
                amoledBlackMode = settings.amoledBlackMode,
                fontSizeScale = settings.fontSizeScale,
                uiAnimationsEnabled = settings.uiAnimationsEnabled,
                sliderBarThicknessDp = settings.sliderBarThicknessDp
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    MusicSpeedAppShell(viewModel = viewModel)

                    AnimatedVisibility(
                        visible = !splashDismissed,
                        exit = fadeOut(animationSpec = tween(durationMillis = 260))
                    ) {
                        AppSplashScreen()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.autoScanIfPermissionGranted()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingAudioIntent(intent)
    }

    private fun handleIncomingAudioIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                viewModel.importAudioFiles(listOf(uri))
            }
        }
    }
}

@Composable
private fun AppSplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050A0E)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.splash_logo),
            contentDescription = "Music Speed Changer",
            modifier = Modifier
                .fillMaxWidth(0.55f)
                .aspectRatio(1f)
        )
    }
}
