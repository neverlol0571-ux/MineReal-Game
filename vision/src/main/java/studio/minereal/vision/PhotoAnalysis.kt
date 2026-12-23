package studio.minereal.vision

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabel
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.cyrillic.CyrillicTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

data class PhotoAnalysis(
    val labels: List<DetectedLabel>,
    val recognizedText: String
)

data class DetectedLabel(val name: String, val confidence: Float)

class PhotoAnalysisEngine(context: Context) {
    private val appContext = context.applicationContext
    private val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)
    private val latinRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val cyrillicRecognizer = TextRecognition.getClient(CyrillicTextRecognizerOptions.Builder().build())

    suspend fun analyze(uri: Uri): PhotoAnalysis = coroutineScope {
        val image = InputImage.fromFilePath(appContext, uri)
        val labelsTask = async { labeler.process(image).await() }
        val latinTask = async { latinRecognizer.process(image).await().text.trim() }
        val cyrillicTask = async { cyrillicRecognizer.process(image).await().text.trim() }

        val labels = labelsTask.await()
            .sortedByDescending(ImageLabel::getConfidence)
            .take(12)
            .map { DetectedLabel(it.text, it.confidence) }

        // Keep both script recognizers: one may read a mixed-language photo better.
        val text = listOf(latinTask.await(), cyrillicTask.await())
            .filter(String::isNotBlank)
            .distinctBy { it.lowercase().replace(Regex("\\s+"), " ") }
            .joinToString("\n")
            .take(12_000)

        PhotoAnalysis(labels, text)
    }

    fun close() {
        labeler.close()
        latinRecognizer.close()
        cyrillicRecognizer.close()
    }
}

/**
 * Conservative, fully local question answering over the visual labels and OCR.
 * It never claims to see details that the local classifiers did not return.
 */
object LocalPhotoAnswerer {
    fun answer(question: String, analysis: PhotoAnalysis): String {
        val q = question.trim().lowercase()
        val labels = analysis.labels
        val text = analysis.recognizedText

        if (labels.isEmpty() && text.isBlank()) {
            return "Не удалось уверенно распознать объекты или текст. Попробуй более чёткое фото с хорошим освещением."
        }

        val isTextQuestion = listOf("текст", "напис", "прочита", "слова", "букв", "надпис").any(q::contains)
        if (isTextQuestion) {
            return if (text.isBlank()) {
                "На этом фото локальный OCR не обнаружил читаемого текста."
            } else {
                "Распознанный текст:\n$text"
            }
        }

        val summary = if (labels.isEmpty()) {
            "Модель распознавания объектов не вернула уверенных меток."
        } else {
            labels.take(6).joinToString { "${it.name} (${(it.confidence * 100).toInt()}%)" }
                .let { "Наиболее вероятные объекты и категории: $it." }
        }
        val textSummary = if (text.isBlank()) "" else "\nТакже на фото обнаружен текст: ${text.take(900)}"
        val answer = when {
            q.isBlank() || listOf("что на фото", "что изображ", "опиши", "расскажи").any(q::contains) ->
                "$summary$textSummary"
            else ->
                "По доступному локальному анализу могу подтвердить только следующее: $summary$textSummary\nДля точного ответа на этот вопрос нужна более сильная мультимодальная модель, которая анализирует сами пиксели и контекст сцены."
        }
        return answer
    }
}
