package org.koitharu.kotatsu.legado

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.koitharu.kotatsu.R
import kotlin.math.roundToInt

/** A single already validated bitmap; no network request, new decode or disk write. */
@Composable
internal fun OnlineIllustrationViewer(image: Bitmap, onDismiss: () -> Unit) {
    val rendered = remember(image) { image.asImageBitmap() }
    var viewport by remember(image) { mutableStateOf(IntSize.Zero) }
    var transform by remember(image) { mutableStateOf(IllustrationViewport.Transform()) }

    fun zoomTo(scale: Float, anchorX: Float = 0f, anchorY: Float = 0f, panX: Float = 0f, panY: Float = 0f) {
        transform = IllustrationViewport.update(transform, image.width, image.height,
            viewport.width, viewport.height, scale, anchorX, anchorY, panX, panY)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.tsubaki_legado_back)) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = transform.scale > IllustrationViewport.MIN_SCALE,
                        onClick = { zoomTo(transform.scale / 1.5f) }) {
                        Text(stringResource(R.string.rc29_image_zoom_out))
                    }
                    Text(stringResource(R.string.rc29_image_zoom_percent, (transform.scale * 100).roundToInt()),
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                    TextButton(enabled = transform.scale < IllustrationViewport.MAX_SCALE,
                        onClick = { zoomTo(transform.scale * 1.5f) }) {
                        Text(stringResource(R.string.rc29_image_zoom_in))
                    }
                }
                TextButton(onClick = { transform = IllustrationViewport.Transform() }) {
                    Text(stringResource(R.string.tsubaki_online_reset_zoom))
                }
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()
                    .onSizeChanged { next ->
                        viewport = next
                        zoomTo(transform.scale)
                    }
                    .pointerInput(image, viewport) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            zoomTo(transform.scale * zoom, centroid.x - size.width / 2f,
                                centroid.y - size.height / 2f, pan.x, pan.y)
                        }
                    }
                    .pointerInput(image, viewport) {
                        detectTapGestures(onDoubleTap = { point ->
                            if (transform.scale > 1f) transform = IllustrationViewport.Transform()
                            else zoomTo(2f, point.x - size.width / 2f, point.y - size.height / 2f)
                        })
                    }) {
                    Image(rendered, contentDescription = stringResource(R.string.tsubaki_online_illustration),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = transform.scale
                            scaleY = transform.scale
                            translationX = transform.x
                            translationY = transform.y
                        })
                }
            }
        }
    }
}
