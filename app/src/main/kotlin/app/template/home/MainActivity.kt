package app.template.home

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.hardware.HardwareBuffer.USAGE_CPU_READ_OFTEN
import android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
import android.media.ImageReader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                ProPhotoEditorScreen()
            }
        }
    }
}

private const val PRO_COLOR_SHADER = """
    uniform shader inputImage;
    uniform float2 resolution;
    uniform float exposure;
    uniform float contrast;
    uniform float highlights;
    uniform float shadows;
    uniform float saturation;
    uniform float warmth;
    uniform float tint;
    uniform float vignette;

    half4 main(float2 coord) {
        half4 pixel = inputImage.eval(coord);
        float3 rgb = pixel.rgb * pow(2.0, exposure);
        rgb.r += warmth * 0.12;
        rgb.b -= warmth * 0.12;
        rgb.g += tint * 0.12;
        float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
        rgb += rgb * shadows * (1.0 - smoothstep(0.0, 0.5, luma)) * 0.5;
        rgb += rgb * highlights * smoothstep(0.5, 1.0, luma) * 0.5;
        rgb = (rgb - 0.5) * contrast + 0.5;
        rgb = mix(float3(dot(rgb, float3(0.2126, 0.7152, 0.0722))), rgb, saturation);
        if (vignette > 0.0) {
            float dist = length((coord / resolution) - 0.5);
            rgb *= mix(1.0, smoothstep(0.8, 0.25, dist * (1.0 + vignette)), vignette);
        }
        return half4(clamp(rgb, 0.0, 1.0), pixel.a);
    }
"""

data class EditState(
    val exposure: Float = 0f, val contrast: Float = 1f,
    val highlights: Float = 0f, val shadows: Float = 0f,
    val saturation: Float = 1f, val warmth: Float = 0f,
    val tint: Float = 0f, val vignette: Float = 0f
)

data class Preset(val name: String, val state: EditState)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
fun ProPhotoEditorScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var editState by remember { mutableStateOf(EditState()) }
    var showOriginal by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var isSaving by remember { mutableStateOf(false) }

    val presets = remember {
        mutableStateListOf(
            Preset("Оригинал", EditState()),
            Preset("Пленка", EditState(0.15f, 1.15f, 0f, 0.25f, 0.9f, 0.2f, 0f, 0.3f)),
            Preset("ЧБ Драма", EditState(0f, 1.35f, 0.2f, -0.2f, 0f, 0f, 0f, 0.4f)),
            Preset("Лето", EditState(0.2f, 1f, 0f, 0f, 1.25f, 0.35f, 0.1f, 0f)),
            Preset("Кино", EditState(0f, 1.1f, 0f, 0.15f, 1f, -0.3f, -0.15f, 0f))
        )
    }

    val shader = remember { RuntimeShader(PRO_COLOR_SHADER) }
    val pickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            val source = ImageDecoder.createSource(context.contentResolver, it)
            bitmap = ImageDecoder.decodeBitmap(source) { d, _, _ ->
                d.isMutableRequired = true
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            editState = EditState()
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF0E0E0E)).padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            TextButton(onClick = { pickerLauncher.launch("image/*") }) { Text("Открыть", color = Color.White, fontSize = 16.sp) }
            Row {
                TextButton(onClick = { editState = EditState() }) { Text("Сброс", color = Color.Gray) }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        bitmap?.let { bmp ->
                            scope.launch {
                                isSaving = true
                                val ok = saveEditedImage(context, bmp, editState)
                                isSaving = false
                                Toast.makeText(context, if (ok) "Сохранено" else "Ошибка", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = bitmap != null && !isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2B6CB0))
                ) { Text(if (isSaving) "..." else "Экспорт") }
            }
        }

        Box(
            Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp).pointerInput(Unit) {
                detectTapGestures(onPress = { showOriginal = true; tryAwaitRelease(); showOriginal = false })
            },
            contentAlignment = Alignment.Center
        ) {
            bitmap?.let { img ->
                applyUniforms(shader, img.width.toFloat(), img.height.toFloat(), editState)
                val effect = if (!showOriginal) RenderEffect.createRuntimeShaderEffect(shader, "inputImage").asComposeRenderEffect() else null
                Image(img.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer { renderEffect = effect }, contentScale = ContentScale.Fit)
            } ?: Text("Нажми Открыть чтобы выбрать фото", color = Color.Gray)
        }

        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceEvenly) {
            TabItem("Пресеты", selectedTab == 0) { selectedTab = 0 }
            TabItem("Свет", selectedTab == 1) { selectedTab = 1 }
            TabItem("Цвет", selectedTab == 2) { selectedTab = 2 }
        }

        Box(Modifier.fillMaxWidth().height(210.dp).background(Color(0xFF181818), RoundedCornerShape(12.dp)).padding(12.dp)) {
            when (selectedTab) {
                0 -> Column {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Стили", color = Color.LightGray, fontSize = 14.sp)
                        TextButton(onClick = {
                            presets.add(Preset("Свой ${presets.size + 1}", editState))
                            Toast.makeText(context, "Сохранено", Toast.LENGTH_SHORT).show()
                        }) { Text("+ Сохранить", color = Color(0xFF63B3ED)) }
                    }
                    Spacer(Modifier.height(12.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(presets) { p ->
                            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF282828)).clickable { editState = p.state }.padding(16.dp, 24.dp)) {
                                Text(p.name, color = Color.White, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
                1 -> Column {
                    ProSlider("Экспозиция", editState.exposure, -2f..2f) { editState = editState.copy(exposure = it) }
                    ProSlider("Контраст", editState.contrast, 0.5f..1.5f) { editState = editState.copy(contrast = it) }
                    ProSlider("Света", editState.highlights, -1f..1f) { editState = editState.copy(highlights = it) }
                    ProSlider("Тени", editState.shadows, -1f..1f) { editState = editState.copy(shadows = it) }
                }
                2 -> Column {
                    ProSlider("Температура", editState.warmth, -1f..1f) { editState = editState.copy(warmth = it) }
                    ProSlider("Оттенок", editState.tint, -1f..1f) { editState = editState.copy(tint = it) }
                    ProSlider("Насыщенность", editState.saturation, 0f..2f) { editState = editState.copy(saturation = it) }
                    ProSlider("Виньетка", editState.vignette, 0f..1f) { editState = editState.copy(vignette = it) }
                }
            }
        }
    }
}

private fun applyUniforms(shader: RuntimeShader, w: Float, h: Float, s: EditState) {
    shader.setFloatUniform("resolution", w, h)
    shader.setFloatUniform("exposure", s.exposure)
    shader.setFloatUniform("contrast", s.contrast)
    shader.setFloatUniform("highlights", s.highlights)
    shader.setFloatUniform("shadows", s.shadows)
    shader.setFloatUniform("saturation", s.saturation)
    shader.setFloatUniform("warmth", s.warmth)
    shader.setFloatUniform("tint", s.tint)
    shader.setFloatUniform("vignette", s.vignette)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private suspend fun saveEditedImage(context: Context, source: Bitmap, state: EditState): Boolean = withContext(Dispatchers.IO) {
    try {
        val w = source.width
        val h = source.height
        val shader = RuntimeShader(PRO_COLOR_SHADER)
        applyUniforms(shader, w.toFloat(), h.toFloat(), state)
        val node = RenderNode("Export").apply {
            setPosition(0, 0, w, h)
            setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "inputImage"))
        }
        node.beginRecording().apply { drawBitmap(source, 0f, 0f, null) }.also { node.endRecording() }
        val reader = ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 1, USAGE_GPU_COLOR_OUTPUT or USAGE_CPU_READ_OFTEN)
        val renderer = android.graphics.HardwareRenderer().apply { setSurface(reader.surface); setContentRoot(node) }
        renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
        val img = reader.acquireNextImage()
        val buf = img.hardwareBuffer ?: return@withContext false
        val res = Bitmap.wrapHardwareBuffer(buf, null)?.copy(Bitmap.Config.ARGB_8888, false)
        img.close(); buf.close(); renderer.destroy(); reader.close()
        if (res == null) return@withContext false
        val cv = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "PhotoNova_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/PhotoNova")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
        uri?.let { context.contentResolver.openOutputStream(it)?.use { o -> res.compress(Bitmap.CompressFormat.JPEG, 95, o) }; true } ?: false
    } catch (e: Exception) { false }
}

@Composable
private fun TabItem(title: String, selected: Boolean, onClick: () -> Unit) {
    Text(title, color = if (selected) Color.White else Color.Gray, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onClick() }.padding(12.dp, 6.dp))
}

@Composable
private fun ProSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, onValueChange: (Float) -> Unit) {
    Column(Modifier.padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(title, color = Color.White, fontSize = 13.sp)
            Text(String.format("%.2f", value), color = Color.Gray, fontSize = 12.sp)
        }
        Slider(value, onValueChange, valueRange = range, modifier = Modifier.height(28.dp))
    }
}
