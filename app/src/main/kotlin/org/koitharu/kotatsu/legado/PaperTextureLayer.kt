package org.koitharu.kotatsu.legado

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import org.koitharu.kotatsu.R

/** Cache one 64x64 tile; avoid full-screen allocations and per-frame texture generation. */
internal class PaperTextureRenderer {
    private val paint = Paint()
    private var cachedMode = -1
    private var cachedLight = false

    fun draw(canvas: NativeCanvas, left: Float, top: Float, right: Float, bottom: Float,
        mode: Int, background: Int) {
        val style = PaperTexture.normalize(mode)
        if (style == 0 || right <= left || bottom <= top) return
        val light = ColorUtils.calculateLuminance(background) < 0.5
        if (cachedMode != style || cachedLight != light) {
            val bitmap = Bitmap.createBitmap(PaperTexture.tile(style, light), PaperTexture.SIZE,
                PaperTexture.SIZE, Bitmap.Config.ARGB_8888)
            paint.shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            cachedMode = style
            cachedLight = light
        }
        canvas.drawRect(left, top, right, bottom, paint)
    }
}

@Composable
internal fun PaperTextureLayer(mode: Int, background: Color, modifier: Modifier) {
    if (PaperTexture.normalize(mode) == 0) return
    val renderer = remember { PaperTextureRenderer() }
    Canvas(modifier) {
        drawIntoCanvas { renderer.draw(it.nativeCanvas, 0f, 0f, size.width, size.height, mode, background.toArgb()) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaperTextureChoices(mode: Int, onChange: (Int) -> Unit) {
    val labels = listOf(R.string.rc23_texture_off, R.string.rc23_texture_grain_soft,
        R.string.rc23_texture_grain_strong, R.string.rc23_texture_fiber_soft, R.string.rc23_texture_fiber_strong)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { index, label ->
            FilterChip(selected = mode == index, onClick = { onChange(index) },
                label = { Text(stringResource(label)) })
        }
    }
}
