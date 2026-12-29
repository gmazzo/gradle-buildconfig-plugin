package com.github.gmazzo.buildconfig

import com.github.gmazzo.buildconfig.generators.BuildConfigGeneratorSpec
import com.github.gmazzo.buildconfig.generators.BuildConfigJavaGenerator
import com.github.gmazzo.buildconfig.generators.BuildConfigKotlinGenerator
import java.io.File
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class BuildConfigLiteralTest {

    @TempDir
    lateinit var outputDir: File

    private val objects = ProjectBuilder.builder().build().objects

    private fun spec(vararg fields: BuildConfigField): BuildConfigGeneratorSpec =
        BuildConfigGeneratorSpec("Config", "example", null, fields.toList(), outputDir)

    @Test
    fun `escape character literals in Java and Kotlin`() {
        val chars = objects.newInstance(BuildConfigField::class.java, "CHARS")
            .type("Char[]").value(charArrayOf('\'', '\\', '\n', '\r', '\u0000', 'a'))
        val spec = spec(chars)
        val expected = """'\'', '\\', '\n', '\r', '\u0000', 'a'"""

        BuildConfigJavaGenerator().execute(spec)
        BuildConfigKotlinGenerator().execute(spec)

        val java = outputDir.resolve("example/Config.java").readText()
        val kotlin = outputDir.resolve("example/Config.kt").readText()
        assertTrue(java.contains("{$expected}"), java)
        assertTrue(kotlin.contains("charArrayOf($expected)"), kotlin)
    }

    @Test
    fun `null tuple components do not get numeric suffixes or character quotes`() {
        val pair = objects.newInstance(BuildConfigField::class.java, "PAIR")
            .type("kotlin.Pair<Long?, Char?>").value(Pair(null, 'x'))
        val triple = objects.newInstance(BuildConfigField::class.java, "TRIPLE")
            .type("kotlin.Triple<Float?, Char?, Long>").value(Triple(null, null, 2L))
        val spec = spec(pair, triple)

        BuildConfigJavaGenerator().execute(spec)
        BuildConfigKotlinGenerator().execute(spec)

        val java = outputDir.resolve("example/Config.java").readText()
        val kotlin = outputDir.resolve("example/Config.kt").readText()
        assertTrue(java.contains("Pair<>(null, 'x')"), java)
        assertTrue(java.contains("Triple<>(null, null, 2L)"), java)
        assertTrue(kotlin.contains("Pair(null, 'x')"), kotlin)
        assertTrue(kotlin.contains("Triple(null, null, 2L)"), kotlin)
    }

}
