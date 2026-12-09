package com.afrajul.loopwidget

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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LoopWidgetTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    PictureEditorScreen(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@Composable
fun PictureEditorScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var transform by remember { mutableStateOf(CropTransform()) }
    var hasUnsavedCropChanges by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val loadedSource = withContext(Dispatchers.IO) {
            ImageStorageManager.loadSourceBitmap(context)
        }
        val savedTransform = ImageStorageManager.loadCropTransform(context)
        sourceBitmap = loadedSource
        transform = savedTransform
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isProcessing = true
                val defaultTransform = CropTransform(
                    scaleMode = WidgetScaleMode.FILL,
                    aspectPreset = transform.aspectPreset,
                    zoom = 1f,
                    offsetXFraction = 0f,
                    offsetYFraction = 0f
                )
                val ok = ImageStorageManager.importAndRenderImage(context, uri, defaultTransform)
                if (ok) {
                    sourceBitmap = withContext(Dispatchers.IO) {
                        ImageStorageManager.loadSourceBitmap(context)
                    }
                    transform = defaultTransform
                    hasUnsavedCropChanges = false
                    LoopWidget.refreshAll(context)
                    Toast.makeText(context, "Widget picture updated", Toast.LENGTH_SHORT).show()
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

            // Fill vs Fit toggle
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

            // Frame shape presets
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

            // Zoom slider + Reset framing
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

            // Apply Framing button
            Button(
                onClick = {
                    scope.launch {
                        isProcessing = true
                        val ok = ImageStorageManager.applyCropTransform(context, transform)
                        if (ok) {
                            hasUnsavedCropChanges = false
                            LoopWidget.refreshAll(context)
                            Toast.makeText(context, "Framing applied to widget", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Failed to update widget", Toast.LENGTH_SHORT).show()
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

            // Remove & Restore Default
            TextButton(
                onClick = {
                    scope.launch {
                        isProcessing = true
                        ImageStorageManager.clearCustomImage(context)
                        sourceBitmap = null
                        transform = CropTransform()
                        hasUnsavedCropChanges = false
                        LoopWidget.refreshAll(context)
                        Toast.makeText(context, "Restored default sample picture", Toast.LENGTH_SHORT).show()
                        isProcessing = false
                    }
                },
                enabled = !isProcessing
            ) {
                Text("Remove & Restore Default Picture")
            }
        } else {
            // Default state when no custom picture is selected yet
            Text(
                text = "Showing the default sample picture on your home screen",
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
                    text = "Select Picture from Gallery",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }
}
