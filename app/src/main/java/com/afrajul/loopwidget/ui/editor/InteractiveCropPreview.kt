package com.afrajul.loopwidget.ui.editor

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.afrajul.loopwidget.data.CropTransform

@Composable
fun InteractiveCropPreview(
    sourceBitmap: Bitmap,
    transform: CropTransform,
    onTransformChange: (CropTransform) -> Unit,
    onGestureActiveChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    CropStageCanvas(
        sourceBitmap = sourceBitmap,
        transform = transform,
        onTransformChange = onTransformChange,
        onGestureActiveChange = onGestureActiveChange,
        modifier = modifier
    )
}
