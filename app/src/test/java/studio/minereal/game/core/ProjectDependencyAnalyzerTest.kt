package studio.minereal.game.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectDependencyAnalyzerTest {
    @Test fun resolvesKotlinAndJavaImportsBetweenProjectFiles() {
        val report = analyzeProjectDependencies(
            mapOf(
                "src/main/Foo.kt" to "package sample.core\nclass Foo",
                "src/main/Bar.kt" to "package sample.ui\nimport sample.core.Foo\nclass Bar"
            )
        )
        assertEquals(1, report.edges.size)
        assertEquals("src/main/Foo.kt", report.edges.single().to)
    }

    @Test fun findsGradleModuleDependenciesAndSettings() {
        val report = analyzeProjectDependencies(
            mapOf(
                "settings.gradle.kts" to "include(\":app\", \":engine\")",
                "app/build.gradle.kts" to "implementation(project(\":engine\"))",
                "engine/build.gradle.kts" to "plugins { }"
            )
        )
        assertEquals(listOf(":app", ":engine"), report.modules)
        assertTrue(report.edges.any { it.kind == "Gradle project dependency" && it.to == "Gradle module :engine" })
    }

    @Test fun emptyOrExternalImportsDoNotCreateFalseEdges() {
        val report = analyzeProjectDependencies(
            mapOf("src/Main.kt" to "package sample\nimport kotlin.String\nclass Main")
        )
        assertTrue(report.edges.isEmpty())
        assertTrue(report.unresolvedProjectImports.isEmpty())
    }
}
