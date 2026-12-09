package com.afrajul.loopwidget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.afrajul.loopwidget.data.CropTransform
import com.afrajul.loopwidget.data.FrameAspectPreset
import com.afrajul.loopwidget.data.ImageStorageManager
import com.afrajul.loopwidget.data.WidgetScaleMode
import com.afrajul.loopwidget.ui.editor.InteractiveCropPreview
import com.afrajul.loopwidget.ui.theme.LoopWidgetTheme
import com.afrajul.loopwidget.widget.LoopWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var launchedWidgetIdState = mutableIntStateOf(AppWidgetManager.INVALID_APPWIDGET_ID)
    private var isConfigureFlowState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Default to CANCELED until a valid configuration widget ID is verified
        setResult(Activity.RESULT_CANCELED)
        handleIncomingIntent(intent)

        setContent {
            LoopWidgetTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    PictureEditorScreen(
                        initialWidgetId = launchedWidgetIdState.intValue,
                        isConfigureFlow = isConfigureFlowState.value,
                        onFinishConfiguration = { configuredWidgetId ->
                            if (configuredWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                                val resultIntent = Intent().putExtra(
                                    AppWidgetManager.EXTRA_APPWIDGET_ID,
                                    configuredWidgetId
                                )
                                setResult(Activity.RESULT_OK, resultIntent)
                            }
                            finish()
                        },
                        modifier = Modifier.padding(innerPadding)
                    )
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

        // Read the target widget ID from EXTRA_APPWIDGET_ID (used by both Android's
        // AppWidget configuration host and Glance's LoopWidget.KEY_APP_WIDGET_ID).
        val incomingId = incomingIntent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        launchedWidgetIdState.intValue = incomingId
        isConfigureFlowState.value =
            isConfigureAction && incomingId != AppWidgetManager.INVALID_APPWIDGET_ID

        // During widget configuration, register RESULT_OK for a valid ID so backing out
        // keeps the newly placed widget with its default sample picture rather than discarding it.
        if (isConfigureAction && incomingId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val resultIntent = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, incomingId)
            setResult(Activity.RESULT_OK, resultIntent)
        }
    }
}

@Composable
fun PictureEditorScreen(
    initialWidgetId: Int,
    isConfigureFlow: Boolean,
    onFinishConfiguration: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeWidgetIds by remember { mutableStateOf<List<Int>>(emptyList()) }
    var selectedWidgetId by remember { mutableIntStateOf(AppWidgetManager.INVALID_APPWIDGET_ID) }

    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var transform by remember { mutableStateOf(CropTransform()) }
    var hasUnsavedCropChanges by remember { mutableStateOf(false) }
    var isLoadingWidgetState by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }

    // Resolve the list of active widgets and determine which widget ID to edit
    LaunchedEffect(initialWidgetId) {
        withContext(Dispatchers.IO) {
            ImageStorageManager.migrateLegacyDataIfNeeded(context)
        }

        val systemIds = ImageStorageManager.getActiveWidgetIds(context)
        val resolvedIds = if (
            initialWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID &&
            !systemIds.contains(initialWidgetId)
        ) {
            (systemIds + initialWidgetId).sorted()
        } else {
            systemIds
        }

        activeWidgetIds = resolvedIds
        selectedWidgetId = when {
            initialWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID -> initialWidgetId
            resolvedIds.contains(selectedWidgetId) -> selectedWidgetId
            resolvedIds.isNotEmpty() -> resolvedIds.first()
            else -> AppWidgetManager.INVALID_APPWIDGET_ID
        }
    }

    // Reload isolated source image and crop transform whenever selectedWidgetId changes
    LaunchedEffect(selectedWidgetId) {
        val targetId = selectedWidgetId

        // Clear previous widget's editor state immediately so stale data never bleeds across widgets
        sourceBitmap = null
        transform = CropTransform()
        hasUnsavedCropChanges = false

        if (targetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            isLoadingWidgetState = false
            return@LaunchedEffect
        }

        isLoadingWidgetState = true
        val loadedSource = withContext(Dispatchers.IO) {
            ImageStorageManager.loadSourceBitmap(context, targetId)
        }
        val loadedTransform = withContext(Dispatchers.IO) {
            ImageStorageManager.loadCropTransform(context, targetId)
        }

        // Guard against race conditions if the user switched widgets while loading
        if (selectedWidgetId == targetId) {
            sourceBitmap = loadedSource
            transform = loadedTransform
            hasUnsavedCropChanges = false
            isLoadingWidgetState = false
        }
    }

    // System Android Photo Picker scoped to the widget ID captured at launch time
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val targetId = selectedWidgetId
        if (uri == null || targetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            return@rememberLauncherForActivityResult
        }

        val initialPreset = transform.aspectPreset
        scope.launch {
            isProcessing = true
            val defaultTransform = CropTransform(
                scaleMode = WidgetScaleMode.FILL,
                aspectPreset = initialPreset,
                zoom = 1f,
                offsetXFraction = 0f,
                offsetYFraction = 0f
            )

            val imported = ImageStorageManager.importAndRenderImage(
                context = context,
                appWidgetId = targetId,
                uri = uri,
                initialTransform = defaultTransform
            )

            if (imported) {
                if (selectedWidgetId == targetId) {
                    sourceBitmap = withContext(Dispatchers.IO) {
                        ImageStorageManager.loadSourceBitmap(context, targetId)
                    }
                    transform = defaultTransform
                    hasUnsavedCropChanges = false
                }
                LoopWidget.refreshWidget(context, targetId)
                Toast.makeText(
                    context,
                    "Updated Widget (ID $targetId)",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    context,
                    "Could not read that picture. Please try another.",
                    Toast.LENGTH_LONG
                ).show()
            }
            isProcessing = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "LoopWidget",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )

        if (activeWidgetIds.isEmpty() || selectedWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "No LoopWidget placed on your home screen yet.\n\n1. Go to your Home Screen and pinch inward.\n2. Tap Widgets → LoopWidget.\n3. Add one or more widgets—each widget stores its own independent picture and framing.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(20.dp)
                )
            }
            return@Column
        }

        val currentIndex = activeWidgetIds.indexOf(selectedWidgetId).coerceAtLeast(0)
        Text(
            text = if (isConfigureFlow) {
                "Configure New Widget #${currentIndex + 1} (ID $selectedWidgetId)"
            } else {
                "Editing Widget #${currentIndex + 1} (ID $selectedWidgetId)"
            },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.secondary
        )

        // Allow switching between placed widget instances when not locked to a single-widget configure launch
        if (!isConfigureFlow && activeWidgetIds.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                activeWidgetIds.forEachIndexed { index, id ->
                    FilterChip(
                        selected = id == selectedWidgetId,
                        onClick = {
                            if (!isProcessing && id != selectedWidgetId) {
                                selectedWidgetId = id
                            }
                        },
                        label = { Text("Widget #${index + 1} (ID $id)") }
                    )
                }
            }
        }

        if (isLoadingWidgetState) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Column
        }

        val currentSource = sourceBitmap
        if (currentSource != null) {
            Text(
                text = "Pinch or drag the photo below to adjust framing",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            Box(contentAlignment = Alignment.Center) {
                InteractiveCropPreview(
                    sourceBitmap = currentSource,
                    transform = transform,
                    onTransformChange = { updated ->
                        transform = updated
                        hasUnsavedCropChanges = true
                    }
                )
                if (isProcessing) {
                    CircularProgressIndicator(color = Color.White)
                }
            }

            // Fill vs Fit mode chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                WidgetScaleMode.entries.forEach { mode ->
                    FilterChip(
                        selected = transform.scaleMode == mode,
                        onClick = {
                            transform = transform.copy(
                                scaleMode = mode,
                                offsetXFraction = 0f,
                                offsetYFraction = 0f
                            )
                            hasUnsavedCropChanges = true
                        },
                        label = { Text(mode.label) }
                    )
                }
            }

            // Aspect ratio presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                FrameAspectPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = transform.aspectPreset == preset,
                        onClick = {
                            transform = transform.copy(
                                aspectPreset = preset,
                                offsetXFraction = 0f,
                                offsetYFraction = 0f
                            )
                            hasUnsavedCropChanges = true
                        },
                        label = { Text(preset.label) }
                    )
                }
            }

            // Zoom slider + Reset position
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Zoom: ${"%.1f".format(transform.zoom)}x",
                    style = MaterialTheme.typography.labelLarge
                )
                TextButton(
                    onClick = {
                        transform = transform.copy(
                            zoom = 1f,
                            offsetXFraction = 0f,
                            offsetYFraction = 0f
                        )
                        hasUnsavedCropChanges = true
                    }
                ) {
                    Text("Reset Position")
                }
            }

            Slider(
                value = transform.zoom,
                onValueChange = { newZoom ->
                    transform = transform.copy(zoom = newZoom)
                    hasUnsavedCropChanges = true
                },
                valueRange = 1f..4f,
                modifier = Modifier.fillMaxWidth()
            )

            // Apply Framing button targeted strictly to selectedWidgetId
            Button(
                onClick = {
                    val targetId = selectedWidgetId
                    val snapshotTransform = transform
                    if (targetId == AppWidgetManager.INVALID_APPWIDGET_ID) return@Button

                    scope.launch {
                        isProcessing = true
                        val ok = ImageStorageManager.applyCropTransform(
                            context = context,
                            appWidgetId = targetId,
                            transform = snapshotTransform
                        )
                        if (ok) {
                            if (selectedWidgetId == targetId) {
                                hasUnsavedCropChanges = false
                            }
                            LoopWidget.refreshWidget(context, targetId)
                            Toast.makeText(
                                context,
                                "Framing applied to Widget (ID $targetId)",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            Toast.makeText(
                                context,
                                "Failed to update Widget (ID $targetId)",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        isProcessing = false
                    }
                },
                enabled = !isProcessing && hasUnsavedCropChanges,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(
                    text = if (hasUnsavedCropChanges) "Apply Framing to Widget" else "Widget Up to Date",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            // Replace Picture button
            OutlinedButton(
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                enabled = !isProcessing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Replace Picture")
            }

            // Finish Configuration button when opened from initial home-screen widget placement
            if (isConfigureFlow) {
                Button(
                    onClick = { onFinishConfiguration(selectedWidgetId) },
                    enabled = !isProcessing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Done & Return to Home Screen")
                }
            }

            // Remove & Restore Default Picture for this widget only
            TextButton(
                onClick = {
                    val targetId = selectedWidgetId
                    if (targetId == AppWidgetManager.INVALID_APPWIDGET_ID) return@TextButton

                    scope.launch {
                        isProcessing = true
                        ImageStorageManager.clearWidgetImage(context, targetId)
                        if (selectedWidgetId == targetId) {
                            sourceBitmap = null
                            transform = CropTransform()
                            hasUnsavedCropChanges = false
                        }
                        LoopWidget.refreshWidget(context, targetId)
                        Toast.makeText(
                            context,
                            "Restored default picture for Widget (ID $targetId)",
                            Toast.LENGTH_SHORT
                        ).show()
                        isProcessing = false
                    }
                },
                enabled = !isProcessing
            ) {
                Text("Remove & Restore Default Picture")
            }
        } else {
            Text(
                text = "Widget #${currentIndex + 1} (ID $selectedWidgetId) is using the default sample picture",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.35f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF142834))
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.sample_widget_image),
                    contentDescription = "Default sample widget picture",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                enabled = !isProcessing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = "Select Picture for Widget #${currentIndex + 1}",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (isConfigureFlow) {
                OutlinedButton(
                    onClick = { onFinishConfiguration(selectedWidgetId) },
                    enabled = !isProcessing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Use Default Picture & Finish")
                }
            }
        }
    }
}
