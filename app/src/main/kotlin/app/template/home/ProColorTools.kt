package app.template.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class HslChannel(val hue: Float = 0f, val sat: Float = 0f, val lum: Float = 0f)

data class ProColorState(
    val channels: List<HslChannel> = List(8) { HslChannel() },
    val curvePoints: List<Float> = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
)

val hslColors = listOf(
    Color(0xFFE53E3E), Color(0xFFDD6B20), Color(0xFFD69E2E), Color(0xFF38A169),
    Color(0xFF319795), Color(0xFF3182CE), Color(0xFF805AD5), Color(0xFFD53F8C)
)

@Composable
fun HslMixerPanel(state: ProColorState, onUpdate: (ProColorState) -> Unit) {
    var selectedIdx by remember { mutableIntStateOf(0) }
    val current = state.channels[selectedIdx]

    Column(Modifier.fillMaxWidth()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            itemsIndexed(hslColors) { idx, color ->
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(if (selectedIdx == idx) 2.dp else 0.dp, Color.White, CircleShape)
                        .clickable { selectedIdx = idx }
                )
            }
        }
        ProSlider("Оттенок (Hue)", current.hue, -1f..1f) { v ->
            val list = state.channels.toMutableList().apply { this[selectedIdx] = current.copy(hue = v) }
            onUpdate(state.copy(channels = list))
        }
        ProSlider("Насыщенность", current.sat, -1f..1f) { v ->
            val list = state.channels.toMutableList().apply { this[selectedIdx] = current.copy(sat = v) }
            onUpdate(state.copy(channels = list))
        }
        ProSlider("Яркость", current.lum, -1f..1f) { v ->
            val list = state.channels.toMutableList().apply { this[selectedIdx] = current.copy(lum = v) }
            onUpdate(state.copy(channels = list))
        }
    }
}

@Composable
fun ToneCurvePanel(state: ProColorState, onUpdate: (ProColorState) -> Unit) {
    var activePoint by remember { mutableIntStateOf(2) }
    val pts = state.curvePoints

    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Canvas(
            modifier = Modifier
                .size(160.dp)
                .background(Color(0xFF101010), RoundedCornerShape(8.dp))
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val step = size.width / 4f
                            activePoint = (offset.x / step).toInt().coerceIn(0, 4)
                        },
                        onDrag = { change, _ ->
                            val newY = (1f - (change.position.y / size.height)).coerceIn(0f, 1f)
                            val newList = pts.toMutableList().apply { this[activePoint] = newY }
                            onUpdate(state.copy(curvePoints = newList))
                        }
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            // Сетка
            for (i in 1..3) {
                drawLine(Color(0xFF2A2A2A), Offset(w * i / 4f, 0f), Offset(w * i / 4f, h), 1f)
                drawLine(Color(0xFF2A2A2A), Offset(0f, h * i / 4f), Offset(w, h * i / 4f), 1f)
            }
            // Линия кривой
            val path = Path()
            pts.forEachIndexed { i, yVal ->
                val px = w * (i / 4f)
                val py = h * (1f - yVal)
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(path, Color.White, style = Stroke(width = 3f))
            // Точки управления
            pts.forEachIndexed { i, yVal ->
                val px = w * (i / 4f)
                val py = h * (1f - yVal)
                drawCircle(if (i == activePoint) Color(0xFF63B3ED) else Color.White, 6f, Offset(px, py))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text("Тоновая кривая", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            Text("Тяни точки вверх или вниз для настройки теней и светов", color = Color.Gray, fontSize = 12.sp)
        }
    }
}
