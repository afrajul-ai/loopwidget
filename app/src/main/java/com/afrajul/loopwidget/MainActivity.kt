package com.afrajul.loopwidget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.afrajul.loopwidget.data.ImageStorageManager
import com.afrajul.loopwidget.ui.dashboard.WidgetsDashboardScreen
import com.afrajul.loopwidget.ui.editor.WidgetStudioScreen
import com.afrajul.loopwidget.ui.theme.LoopWidgetTheme

private sealed interface LoopRoute {
    data object Dashboard : LoopRoute
    data class Studio(val appWidgetId: Int) : LoopRoute
}

class MainActivity : ComponentActivity() {

    private var launchedWidgetIdState = mutableIntStateOf(AppWidgetManager.INVALID_APPWIDGET_ID)
    private var isConfigureFlowState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        setResult(Activity.RESULT_CANCELED)
        handleIncomingIntent(intent)

        setContent {
            LoopWidgetTheme {
                val incomingId = launchedWidgetIdState.intValue
                val isConfigure = isConfigureFlowState.value

                var currentRoute by remember(incomingId) {
                    mutableStateOf<LoopRoute>(
                        if (incomingId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                            LoopRoute.Studio(incomingId)
                        } else {
                            LoopRoute.Dashboard
                        }
                    )
                }

                var activeIds by remember { mutableStateOf<List<Int>>(emptyList()) }

                LaunchedEffect(currentRoute, incomingId) {
                    val ids = ImageStorageManager.getActiveWidgetIds(this@MainActivity)
                    activeIds = if (
                        incomingId != AppWidgetManager.INVALID_APPWIDGET_ID &&
                        !ids.contains(incomingId)
                    ) {
                        (ids + incomingId).sorted()
                    } else {
                        ids
                    }
                }

                // Back from Studio returns to Dashboard unless in initial home-screen configuration
                BackHandler(enabled = currentRoute is LoopRoute.Studio && !isConfigure) {
                    currentRoute = LoopRoute.Dashboard
                }

                AnimatedContent(
                    targetState = currentRoute,
                    transitionSpec = {
                        if (targetState is LoopRoute.Studio) {
                            (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 4 } +
                                fadeIn(tween(220))) togetherWith
                                (slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 6 } +
                                    fadeOut(tween(180)))
                        } else {
                            (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 4 } +
                                fadeIn(tween(220))) togetherWith
                                (slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 6 } +
                                    fadeOut(tween(180)))
                        }
                    },
                    label = "loopWidgetNavTransition"
                ) { route ->
                    when (route) {
                        is LoopRoute.Dashboard -> {
                            WidgetsDashboardScreen(
                                onOpenWidgetStudio = { selectedId ->
                                    currentRoute = LoopRoute.Studio(selectedId)
                                }
                            )
                        }
                        is LoopRoute.Studio -> {
                            val idx = activeIds.indexOf(route.appWidgetId).coerceAtLeast(0)
                            WidgetStudioScreen(
                                appWidgetId = route.appWidgetId,
                                widgetDisplayNumber = idx + 1,
                                isConfigureFlow = isConfigure,
                                onNavigateBack = {
                                    currentRoute = LoopRoute.Dashboard
                                },
                                onFinishConfiguration = { configuredWidgetId ->
                                    if (configuredWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                                        val resultIntent = Intent().putExtra(
                                            AppWidgetManager.EXTRA_APPWIDGET_ID,
                                            configuredWidgetId
                                        )
                                        setResult(Activity.RESULT_OK, resultIntent)
                                    }
                                    finish()
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incomingIntent: Intent?) {
        val isConfigureAction =
            incomingIntent?.action == AppWidgetManager.ACTION_APPWIDGET_CONFIGURE

        val incomingId = incomingIntent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        launchedWidgetIdState.intValue = incomingId
        isConfigureFlowState.value =
            isConfigureAction && incomingId != AppWidgetManager.INVALID_APPWIDGET_ID

        if (isConfigureAction && incomingId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val resultIntent = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, incomingId)
            setResult(Activity.RESULT_OK, resultIntent)
        }
    }
}
