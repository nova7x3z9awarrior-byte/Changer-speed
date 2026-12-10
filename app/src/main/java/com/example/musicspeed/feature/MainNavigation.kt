package com.example.musicspeed.feature

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.musicspeed.feature.library.LibraryScreen
import com.example.musicspeed.feature.player.PlayerScreen
import com.example.musicspeed.feature.settings.SettingsScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable object RouteLibrary
@Serializable object RouteSettings

@Composable
fun MusicSpeedAppShell(
    viewModel: MainViewModel
) {
    val navController = rememberNavController()
    val statusMsg by viewModel.statusMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val animationsEnabled = com.example.ui.theme.LocalStudioThemeExtras.current.uiAnimationsEnabled

    var isPlayerVisible by rememberSaveable { mutableStateOf(false) }
    var containerHeightPx by remember { mutableFloatStateOf(1800f) }
    val playerExpandProgress = remember {
        Animatable(if (isPlayerVisible) 1f else 0f)
    }
    var playerDragFraction by remember { mutableFloatStateOf(Float.NaN) }

    fun currentPlayerProgress(): Float {
        val override = playerDragFraction
        return if (override.isNaN()) playerExpandProgress.value else override
    }

    fun openPlayerSmoothly(velocityY: Float = 0f) {
        val current = currentPlayerProgress().coerceIn(0f, 1f)
        playerDragFraction = Float.NaN
        isPlayerVisible = true
        scope.launch {
            if (!animationsEnabled) {
                playerExpandProgress.snapTo(1f)
                return@launch
            }
            if (kotlin.math.abs(playerExpandProgress.value - current) > 0.0005f) {
                playerExpandProgress.snapTo(current)
            }
            val initVel = (-velocityY / containerHeightPx.coerceAtLeast(600f)).coerceIn(-4f, 4f)
            playerExpandProgress.animateTo(
                targetValue = 1f,
                initialVelocity = initVel,
                animationSpec = spring(
                    dampingRatio = 0.88f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    fun closePlayerSmoothly(velocityY: Float = 0f) {
        val current = currentPlayerProgress().coerceIn(0f, 1f)
        playerDragFraction = Float.NaN
        scope.launch {
            if (!animationsEnabled) {
                playerExpandProgress.snapTo(0f)
                isPlayerVisible = false
                return@launch
            }
            if (kotlin.math.abs(playerExpandProgress.value - current) > 0.0005f) {
                playerExpandProgress.snapTo(current)
            }
            val initVel = (-velocityY / containerHeightPx.coerceAtLeast(600f)).coerceIn(-4f, 4f)
            playerExpandProgress.animateTo(
                targetValue = 0f,
                initialVelocity = initVel,
                animationSpec = spring(
                    dampingRatio = 0.92f,
                    stiffness = Spring.StiffnessMedium
                )
            )
            isPlayerVisible = false
        }
    }

    LaunchedEffect(statusMsg) {
        statusMsg?.let { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            viewModel.clearStatusMessage()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { sz ->
                if (sz.height > 0) containerHeightPx = sz.height.toFloat()
            }
    ) {
        NavHost(
            navController = navController,
            startDestination = RouteLibrary,
            modifier = Modifier.fillMaxSize()
        ) {
            composable<RouteLibrary> {
                LibraryScreen(
                    viewModel = viewModel,
                    onOpenPlayer = { openPlayerSmoothly(0f) },
                    onOpenSettings = {
                        playerDragFraction = Float.NaN
                        isPlayerVisible = false
                        scope.launch { playerExpandProgress.snapTo(0f) }
                        navController.navigate(RouteSettings) {
                            launchSingleTop = true
                        }
                    },
                    onDragPlayerOpenDelta = { deltaUpY ->
                        if (containerHeightPx > 0f) {
                            isPlayerVisible = true
                            playerDragFraction = ((-deltaUpY) / containerHeightPx).coerceIn(0f, 1f)
                        }
                    },
                    onDragPlayerOpenEnd = { shouldOpen, velY ->
                        if (shouldOpen || currentPlayerProgress() > 0.16f) {
                            openPlayerSmoothly(velY)
                        } else {
                            closePlayerSmoothly(velY)
                        }
                    }
                )
            }

            composable<RouteSettings>(
                enterTransition = {
                    if (!animationsEnabled) {
                        androidx.compose.animation.EnterTransition.None
                    } else {
                        slideInHorizontally(
                            animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                            initialOffsetX = { it / 3 }
                        ) + fadeIn(tween(220))
                    }
                },
                exitTransition = {
                    if (!animationsEnabled) {
                        androidx.compose.animation.ExitTransition.None
                    } else {
                        slideOutHorizontally(
                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                            targetOffsetX = { it / 3 }
                        ) + fadeOut(tween(180))
                    }
                },
                popEnterTransition = {
                    if (!animationsEnabled) {
                        androidx.compose.animation.EnterTransition.None
                    } else {
                        slideInHorizontally(
                            animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                            initialOffsetX = { -it / 4 }
                        ) + fadeIn(tween(200))
                    }
                },
                popExitTransition = {
                    if (!animationsEnabled) {
                        androidx.compose.animation.ExitTransition.None
                    } else {
                        slideOutHorizontally(
                            animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                            targetOffsetX = { it }
                        ) + fadeOut(tween(200))
                    }
                }
            ) {
                SettingsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        if (isPlayerVisible) {
            BackHandler {
                closePlayerSmoothly(0f)
            }
            PlayerScreen(
                viewModel = viewModel,
                onMinimizeToLibrary = { closePlayerSmoothly(0f) },
                onDragMinimizeDelta = { deltaDownY ->
                    if (containerHeightPx > 0f) {
                        playerDragFraction = (1f - (deltaDownY / containerHeightPx)).coerceIn(0f, 1f)
                    }
                },
                onDragMinimizeEnd = { shouldMinimize, velY ->
                    if (shouldMinimize || currentPlayerProgress() < 0.84f) {
                        closePlayerSmoothly(velY)
                    } else {
                        openPlayerSmoothly(velY)
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = currentPlayerProgress()
                        translationY = (1f - p) * size.height
                    }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}
