package studio.minereal.vision

import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPhotoAnswererTest {
    @Test fun textQuestionReturnsRecognizedText() {
        val result = LocalPhotoAnswerer.answer(
            "Что написано?",
            PhotoAnalysis(emptyList(), "HELLO WORLD")
        )
        assertTrue(result.contains("HELLO WORLD"))
    }

    @Test fun emptyAnalysisDoesNotInventScene() {
        val result = LocalPhotoAnswerer.answer(
            "Что изображено?",
            PhotoAnalysis(emptyList(), "")
        )
        assertTrue(result.lowercase().contains("не удалось"))
    }

    @Test fun generalAnswerUsesOnlyDetectedLabels() {
        val result = LocalPhotoAnswerer.answer(
            "Что это?",
            PhotoAnalysis(listOf(DetectedLabel("cat", 0.91f)), "")
        )
        assertTrue(result.contains("cat"))
        assertTrue(result.contains("91%"))
    }
}
