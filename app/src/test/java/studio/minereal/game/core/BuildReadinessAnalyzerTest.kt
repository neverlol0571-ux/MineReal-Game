package studio.minereal.game.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildReadinessAnalyzerTest {
    @Test fun recognizesAndroidApplicationBuildPrerequisites() {
        val files = listOf(
            WorkspaceEntry("settings.gradle.kts", false, 100),
            WorkspaceEntry("build.gradle.kts", false, 200),
            WorkspaceEntry("gradlew", false, 8000),
            WorkspaceEntry("app/build.gradle.kts", false, 300),
            WorkspaceEntry("app/src/main/AndroidManifest.xml", false, 100),
            WorkspaceEntry("app/src/main/java/Main.kt", false, 100),
            WorkspaceEntry("app/src/test/java/MainTest.kt", false, 100)
        )
        val result = analyzeBuildReadinessEntries(files) {
            if (it.path == "app/build.gradle.kts") {
                "plugins { id(\"com.android.application\") }; android { compileSdk = 36 }"
            } else ""
        }
        assertTrue(result.blockers.isEmpty())
        assertTrue(result.checks.any { it.contains("Android Gradle Plugin") })
        assertTrue(result.checks.any { it.contains("compileSdk") })
        assertTrue(result.checks.any { it.contains("AndroidManifest") })
        assertTrue(result.checks.any { it.contains("Gradle Wrapper") })
    }

    @Test fun reportsMissingSettingsAndBuildFilesAsBlockers() {
        val result = analyzeBuildReadinessEntries(
            listOf(WorkspaceEntry("README.md", false, 50)),
            readText = { null }
        )
        assertTrue(result.blockers.size >= 2)
        assertFalse(result.checks.any { it.contains("достаточны для подготовки") })
    }

    @Test fun reportsTruncatedScanAndDoesNotClaimBuildWasRun() {
        val result = analyzeBuildReadinessEntries(
            listOf(WorkspaceEntry("settings.gradle", false, 10)),
            truncated = true,
            readText = { null }
        )
        assertTrue(result.warnings.any { it.contains("Обход ограничен") })
        assertTrue(result.render().contains("Команды сборки не запускались"))
    }
}
