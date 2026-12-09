package com.afrajul.loopwidget.ui.editor

import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.afrajul.loopwidget.R
import com.afrajul.loopwidget.data.CropTransform
import com.afrajul.loopwidget.data.FrameAspectPreset
import com.afrajul.loopwidget.data.ImageStorageManager
import com.afrajul.loopwidget.data.WidgetScaleMode
import com.afrajul.loopwidget.widget.LoopWidget
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetStudioScreen(
    appWidgetId: Int,
    widgetDisplayNumber: Int,
    isConfigureFlow: Boolean,
    onNavigateBack: () -> Unit,
    onFinishConfiguration: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var sourceBitmap by remember(appWidgetId) { mutableStateOf<Bitmap?>(null) }
    var transform by remember(appWidgetId) { mutableStateOf(CropTransform()) }
    var hasUnsavedChanges by remember(appWidgetId) { mutableStateOf(false) }
    var isLoading by remember(appWidgetId) { mutableStateOf(true) }
    var isProcessing by remember(appWidgetId) { mutableStateOf(false) }
    var isCropGestureActive by remember(appWidgetId) { mutableStateOf(false) }
    var showSavedBadge by remember(appWidgetId) { mutableStateOf(false) }
    var errorMessage by remember(appWidgetId) { mutableStateOf<String?>(null) }
    var showResetConfirmSheet by remember(appWidgetId) { mutableStateOf(false) }

    LaunchedEffect(appWidgetId) {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        val loadedSource = ImageStorageManager.loadSourceBitmap(context, appWidgetId)
        val loadedTransform = ImageStorageManager.loadCropTransform(context, appWidgetId)
        sourceBitmap = loadedSource
        transform = loadedTransform
        hasUnsavedChanges = false
        isLoading = false
    }

    LaunchedEffect(showSavedBadge) {
        if (showSavedBadge) {
            delay(1400L)
            showSavedBadge = false
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val targetId = appWidgetId
        if (uri == null || targetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            return@rememberLauncherForActivityResult
        }

        val initialPreset = transform.aspectPreset
        scope.launch {
            isProcessing = true
            errorMessage = null
            val defaultTransform = CropTransform(
                scaleMode = WidgetScaleMode.FILL,
                aspectPreset = initialPreset,
                zoom = 1f,
                offsetXFraction = 0f,
                offsetYFraction = 0f
            )

            val ok = ImageStorageManager.importAndRenderImage(
                context = context,
                appWidgetId = targetId,
                uri = uri,
                initialTransform = defaultTransform
            )

            if (ok) {
                sourceBitmap = ImageStorageManager.loadSourceBitmap(context, targetId)
                transform = defaultTransform
                hasUnsavedChanges = false
                showSavedBadge = true
                LoopWidget.refreshWidget(context, targetId)
            } else {
                errorMessage = "Could not read that picture. Please choose another image."
            }
            isProcessing = false
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = {
                        if (isConfigureFlow) {
                            onFinishConfiguration(appWidgetId)
                        } else {
                            onNavigateBack()
                        }
                    },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Text(
                        text = if (isConfigureFlow) "Done" else "← Widgets",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Widget #$widgetDisplayNumber",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "ID $appWidgetId",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }

                if (sourceBitmap != null) {
                    TextButton(
                        onClick = { showResetConfirmSheet = true },
                        enabled = !isProcessing,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Text(
                            text = "Reset",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.defaultMinSize(minWidth = 64.dp))
                }
            }
        },
        bottomBar = {
            val currentSource = sourceBitmap
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (currentSource != null) {
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isProcessing,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                        ) {
                            Text(
                                text = "Replace",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        val saveInteraction = remember { MutableInteractionSource() }
                        val isSavePressed by saveInteraction.collectIsPressedAsState()
                        val buttonScale by animateFloatAsState(
                            targetValue = if (isSavePressed) 0.97f else 1f,
                            animationSpec = spring(
                                dampingRatio = 0.8f,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "saveButtonScale"
                        )

                        Button(
                            onClick = {
                                val targetId = appWidgetId
                                val snapshotTransform = transform
                                scope.launch {
                                    isProcessing = true
                                    errorMessage = null
                                    val ok = ImageStorageManager.applyCropTransform(
                                        context = context,
                                        appWidgetId = targetId,
                                        transform = snapshotTransform
                                    )
                                    if (ok) {
                                        hasUnsavedChanges = false
                                        showSavedBadge = true
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        LoopWidget.refreshWidget(context, targetId)
                                    } else {
                                        errorMessage = "Could not apply framing to widget."
                                    }
                                    isProcessing = false
                                }
                            },
                            enabled = !isProcessing && (hasUnsavedChanges || showSavedBadge),
                            interactionSource = saveInteraction,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(50.dp)
                                .graphicsLayer {
                                    scaleX = buttonScale
                                    scaleY = buttonScale
                                }
                        ) {
                            AnimatedContent(
                                targetState = when {
                                    showSavedBadge && !hasUnsavedChanges -> "Saved ✓"
                                    hasUnsavedChanges -> "Save to Widget"
                                    else -> "Up to Date"
                                },
                                transitionSpec = {
                                    fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                                },
                                label = "saveButtonText"
                            ) { labelText ->
                                Text(
                                    text = labelText,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    } else {
                        Button(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isProcessing,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            Text(
                                text = "Choose Photo from Gallery",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(
                    state = rememberScrollState(),
                    enabled = !isCropGestureActive
                )
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (errorMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { errorMessage = null },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Text(
                                text = "Dismiss",
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            val currentSource = sourceBitmap
            if (currentSource != null) {
                Text(
                    text = "Drag to pan • Pinch to zoom",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Box(contentAlignment = Alignment.Center) {
                    CropStageCanvas(
                        sourceBitmap = currentSource,
                        transform = transform,
                        onTransformChange = { updated ->
                            transform = updated
                            hasUnsavedChanges = true
                            showSavedBadge = false
                        },
                        onGestureActiveChange = { active ->
                            isCropGestureActive = active
                        }
                    )
                    if (isProcessing) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }

                // Segmented Fill vs Fit control
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    WidgetScaleMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = transform.scaleMode == mode,
                            onClick = {
                                transform = transform.copy(
                                    scaleMode = mode,
                                    offsetXFraction = 0f,
                                    offsetYFraction = 0f
                                )
                                hasUnsavedChanges = true
                                showSavedBadge = false
                            },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = WidgetScaleMode.entries.size
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                // Segmented Aspect Ratio control
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    FrameAspectPreset.entries.forEachIndexed { index, preset ->
                        SegmentedButton(
                            selected = transform.aspectPreset == preset,
                            onClick = {
                                transform = transform.copy(
                                    aspectPreset = preset,
                                    offsetXFraction = 0f,
                                    offsetYFraction = 0f
                                )
                                hasUnsavedChanges = true
                                showSavedBadge = false
                            },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = FrameAspectPreset.entries.size
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                // Zoom Slider & Reset Position
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Zoom • ${"%.1f".format(transform.zoom)}x",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        TextButton(
                            onClick = {
                                transform = transform.copy(
                                    zoom = 1f,
                                    offsetXFraction = 0f,
                                    offsetYFraction = 0f
                                )
                                hasUnsavedChanges = true
                                showSavedBadge = false
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Text("Center & Reset")
                        }
                    }

                    Slider(
                        value = transform.zoom,
                        onValueChange = { newZoom ->
                            val detents = floatArrayOf(1f, 1.5f, 2f, 3f, 4f)
                            val crossedDetent = detents.any { d ->
                                (transform.zoom < d && newZoom >= d) ||
                                    (transform.zoom > d && newZoom <= d) ||
                                    (abs(newZoom - d) < 0.02f && abs(transform.zoom - d) >= 0.02f)
                            }
                            if (crossedDetent) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            transform = transform.copy(zoom = newZoom)
                            hasUnsavedChanges = true
                            showSavedBadge = false
                        },
                        valueRange = 1f..4f,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Text(
                    text = "This widget is currently displaying the default artwork.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.35f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(24.dp)
                        )
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.sample_widget_image),
                        contentDescription = "Default sample widget picture",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                    )
                }
            }
        }
    }

    if (showResetConfirmSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showResetConfirmSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Remove Custom Picture?",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Widget #$widgetDisplayNumber (ID $appWidgetId) will return to the default sample artwork. Your other home screen widgets will not be affected.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = {
                        val targetId = appWidgetId
                        showResetConfirmSheet = false
                        scope.launch {
                            isProcessing = true
                            ImageStorageManager.clearWidgetImage(context, targetId)
                            sourceBitmap = null
                            transform = CropTransform()
                            hasUnsavedChanges = false
                            showSavedBadge = false
                            LoopWidget.refreshWidget(context, targetId)
                            isProcessing = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text(
                        text = "Remove & Restore Default",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                OutlinedButton(
                    onClick = { showResetConfirmSheet = false },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Cancel")
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}
