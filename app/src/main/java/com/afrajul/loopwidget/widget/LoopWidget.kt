package com.afrajul.loopwidget.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import com.afrajul.loopwidget.MainActivity
import com.afrajul.loopwidget.R
import com.afrajul.loopwidget.data.ImageStorageManager

class LoopWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val customBitmap = ImageStorageManager.loadWidgetBitmap(context)

        provideContent {
            LoopWidgetContent(customBitmap = customBitmap)
        }
    }

    companion object {
        suspend fun refreshAll(context: Context) {
            LoopWidget().updateAll(context)
        }
    }
}

@Composable
private fun LoopWidgetContent(customBitmap: Bitmap?) {
    if (customBitmap != null) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(20.dp)
                .background(Color(0xFF142834))
                .clickable(actionStartActivity<MainActivity>()),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(customBitmap),
                contentDescription = "LoopWidget custom picture",
                contentScale = ContentScale.Crop,
                modifier = GlanceModifier
                    .fillMaxSize()
                    .cornerRadius(20.dp)
            )
        }
    } else {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(20.dp)
                .background(Color(0xFF142834))
                .clickable(actionStartActivity<MainActivity>())
                .padding(6.dp),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(R.drawable.sample_widget_image),
                contentDescription = "LoopWidget sample picture",
                contentScale = ContentScale.Fit,
                modifier = GlanceModifier
                    .fillMaxSize()
                    .cornerRadius(14.dp)
            )
        }
    }
}
