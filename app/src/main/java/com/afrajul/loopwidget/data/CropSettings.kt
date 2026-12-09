package com.afrajul.loopwidget.data

enum class WidgetScaleMode(val label: String) {
    FILL("Fill (Crop)"),
    FIT("Fit (Full Photo)")
}

enum class FrameAspectPreset(val label: String, val ratio: Float) {
    SQUARE("1:1", 1f),
    LANDSCAPE("4:3", 4f / 3f),
    WIDE("2:1", 2f),
    PORTRAIT("3:4", 3f / 4f)
}

data class CropTransform(
    val scaleMode: WidgetScaleMode = WidgetScaleMode.FILL,
    val aspectPreset: FrameAspectPreset = FrameAspectPreset.SQUARE,
    val zoom: Float = 1f,
    val offsetXFraction: Float = 0f,
    val offsetYFraction: Float = 0f
)
