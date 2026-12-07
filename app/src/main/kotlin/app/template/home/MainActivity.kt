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
        float3 rgb = pixel.rgb;

        rgb *= pow(2.0, exposure);

        rgb.r += warmth * 0.12;
        rgb.b -= warmth * 0.12;
        rgb.g += tint * 0.12;

        float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
        float shadowMask = 1.0 - smoothstep(0.0, 0.5, luma);
        float highlightMask = smoothstep(0.5, 1.0, luma);
        
        rgb += rgb * shadows * shadowMask * 0.5;
        rgb += rgb * highlights * highlightMask * 0.5;

        rgb = (rgb - 0.5) * contrast + 0.5;

        float finalLuma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
        rgb = mix(float3(finalLuma), rgb, saturation);

        if (vignette > 0.0) {
            float2 uv = coord / resolution;
            float2 center = uv - 0.5;
            float dist = length(center);
            float vig = smoothstep(0.8, 0.25, dist * (1.0 + vignette));
            rgb *= mix(1.0, vig, vignette);
        }

        return half4(clamp(rgb, 0.0, 1.0), pixel.a);
    }
"""

data class EditState(
    val exposure: Float = 0f,
    val contrast: Float = 1f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val saturation: Float = 1f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val vignette: Float = 0f
)

data class Preset(
    val name: String,
    val state: EditState
)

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
            Preset("Пленка", EditState(exposure = 0.15f, contrast = 1.15f, shadows = 0.25f, warmth = 0.2f, saturation = 0.9f, vignette = 0.3f)),
            Preset("ЧБ Драма", EditState(contrast = 1.35f, highlights = 0.2f, shadows = -0.2f, saturation = 0f, vignette = 0.4f)),
            Preset("Теплое лето", EditState(exposure = 0.2f, warmth = 0.35f, tint = 0.1f, saturation = 1.25f)),
            Preset("Холодный кино", EditState(contrast = 1.1f, warmth = -0.3f, tint = -0.15f, shadows = 0.15f))
        )
    }

    val shader = remember { RuntimeShader(PRO_COLOR_SHADER) }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            val source = ImageDecoder.createSource(context.contentResolver, it)
            bitmap = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.isMutableRequired = true
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            editState = EditState()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E0E0E))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { pickerLauncher.launch("image/*") }) {
                Text("Открыть", color = Color.White, fontSize = 16.sp)
            }
            
            Row {
                TextButton(onClick = { editState = EditState() }) {
                    Text("Сброс", color = Color.Gray)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        bitmap?.let { bmp ->
                            scope.launch {
                                isSaving = true
                                val success = saveEditedImage(context, bmp, editState)
                                isSaving = false
                                val msg = if (success) "Сохранено в галерею" else "Ошибка сохранения"
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = bitmap != null && !isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2B6CB0))
                ) {
                    Text(if (isSaving) "Сохранение..." else "Экспорт")
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            showOriginal = true
                            tryAwaitRelease()
                            showOriginal = false
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            bitmap?.let { img ->
                applyUniforms(shader, img.width.toFloat(), img.height.toFloat(), editState)

                val effect = if (!showOriginal) {
                    RenderEffect.createRuntimeShaderEffect(shader, "inputImage")
                        .asComposeRenderEffect()
                } else null

                Image(
                    bitmap = img.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { renderEffect = effect }
                )
            } ?: Text("Нажми Открыть чтобы выбрать снимок", color = Color.Gray)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            TabItem("Пресеты", selectedTab == 0) { selectedTab = 0 }
            TabItem("Свет", selectedTab == 1) { selectedTab = 1 }
            TabItem("Цвет и Эффекты", selectedTab == 2) { selectedTab = 2 }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .background(Color(0xFF181818), RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            when (selectedTab) {
                0 -> {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Готовые стили", color = Color.LightGray, fontSize = 14.sp)
                            TextButton(onClick = {
                                val newNumber = presets.size + 1
                                presets.add(Preset("Мой стиль $newNumber", editState))
                                Toast.makeText(context, "Пресет сохранен", Toast.LENGTH_SHORT).show()
                            }) {
