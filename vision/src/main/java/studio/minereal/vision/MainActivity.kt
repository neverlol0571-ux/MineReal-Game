package studio.minereal.vision

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VisionApp() }
    }
}

@Composable
private fun VisionApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember { PhotoAnalysisEngine(context) }
    DisposableEffect(engine) { onDispose { engine.close() } }
    var selected by remember { mutableStateOf<Uri?>(null) }
    var question by remember { mutableStateOf("Что изображено на фотографии?") }
    var analysis by remember { mutableStateOf<PhotoAnalysis?>(null) }
    var answer by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        selected = uri
        analysis = null
        answer = ""
        error = null
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFB58CFF),
        secondary = Color(0xFFFF9A58),
        background = Color(0xFF0B0912),
        surface = Color(0xFF171321)
    )) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFF302044)) {
                        androidx.compose.material3.Icon(Icons.Default.Visibility, null, Modifier.padding(12.dp).size(28.dp), tint = Color(0xFFD8BCFF))
                    }
                    Column {
                        Text("MineReal Vision", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Локальный анализ фотографий", color = Color(0xFFB7AFC5))
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1C1728))) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                            Text("  Приватность прежде всего", fontWeight = FontWeight.SemiBold)
                        }
                        Text("Фото обрабатывается на устройстве. В этой версии используются локальные модели распознавания объектов, русского и латинского текста; интернет-разрешение приложению не требуется.", color = Color(0xFFC9C2D3))
                    }
                }

                Button(onClick = { picker.launch("image/*") }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                    androidx.compose.material3.Icon(Icons.Default.PhotoLibrary, null)
                    Text(if (selected == null) "  Выбрать фотографию" else "  Выбрать другое фото")
                }
                selected?.let { photoUri ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF211B30))) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AsyncImage(
                                model = photoUri,
                                contentDescription = "Выбранная фотография",
                                modifier = Modifier.fillMaxWidth().height(220.dp),
                                contentScale = ContentScale.Crop
                            )
                            Text("Фотография готова к анализу", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    label = { Text("Вопрос о фотографии") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
                Button(
                    onClick = {
                        val uri = selected ?: return@Button
                        busy = true
                        error = null
                        analysis = null
                        answer = ""
                        scope.launch {
                            try {
                                val result = engine.analyze(uri)
                                analysis = result
                                answer = LocalPhotoAnswerer.answer(question, result)
                            } catch (e: Exception) {
                                error = e.localizedMessage ?: "Не удалось обработать фотографию"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = selected != null && !busy
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else androidx.compose.material3.Icon(Icons.Default.ImageSearch, null)
                    Text(if (busy) "  Анализирую..." else "  Проанализировать фото")
                }

                error?.let { Text(it, color = Color(0xFFFF8B8B)) }
                if (answer.isNotBlank()) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF211B30))) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Ответ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(answer)
                        }
                    }
                }
                analysis?.let { result ->
                    if (result.labels.isNotEmpty()) {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171F26))) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Распознанные объекты", fontWeight = FontWeight.Bold)
                                result.labels.forEach { label ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(label.name)
                                        Text("${(label.confidence * 100).toInt()}%", color = Color(0xFFB7AFC5))
                                    }
                                }
                            }
                        }
                    }
                    if (result.recognizedText.isNotBlank()) {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171F26))) {
                            Column(Modifier.padding(16.dp)) {
                                Text("Текст на фото (OCR)", fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(6.dp))
                                Text(result.recognizedText)
                            }
                        }
                    }
                }
                Text(
                    "Этап 1: отдельное приложение и базовое локальное зрение. Глубокое понимание сцены и свободные ответы мультимодальной LLM будут следующим уровнем.",
                    color = Color(0xFF9B93A8),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
