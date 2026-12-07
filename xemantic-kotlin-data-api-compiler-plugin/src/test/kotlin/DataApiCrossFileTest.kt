/*
 * Copyright 2026 Kazimierz Pogoda / Xemantic
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:OptIn(ExperimentalCompilerApi::class)

package com.xemantic.kotlin.data.api.compiler

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.xemantic.kotlin.test.assert
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import kotlin.test.Test

/**
 * The arrangement a consumer really has: the builder in a **file of its own**, next to the class.
 *
 * Everything the JVM backend can only do within one file — synthesizing the accessor to a private
 * declaration, above all — passes in a single-file snippet and says nothing about this one, so
 * what the builder is allowed to reach is tested here, with the builder written out by hand in
 * the shape the symbol processor emits.
 */
class DataApiCrossFileTest {

    @Test
    fun `should evaluate a default that is a private constant from the builder's file`() {
        // given
        val config = SourceFile.kotlin(
            "Config.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApi
            
            private const val DEFAULT_PORT = 8080
            
            @DataApi
            class Config(val host: String, val port: Int = DEFAULT_PORT)
            """.trimIndent()
        )
        val builder = SourceFile.kotlin(
            "ConfigBuilder.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            @DataApiBuilder
            class ConfigBuilder {
                var host: String? = null
                var port: Int? = null
                internal fun build(): Config = generatedByCompilerPlugin()
            }
            
            object Runner {
                @JvmStatic fun port(): Int = ConfigBuilder().apply { host = "h" }.build().port
            }
            """.trimIndent()
        )

        // when
        val result = KotlinCompilation().apply {
            sources = listOf(config, builder)
            compilerPluginRegistrars = listOf(DataApiCompilerPluginRegistrar())
            inheritClassPath = true
        }.compile()

        // then
        assert(result.exitCode == KotlinCompilation.ExitCode.OK)
        val port = result.classLoader.loadClass("sample.Runner").getMethod("port").invoke(null)
        assert(port == 8080)
    }

    @Test
    fun `should evaluate a default declaring a private member from the builder's file`() {
        // given: the member belongs to an anonymous object the default declares itself, which
        // is copied into `build()` whole — nothing of it stays behind in the file of the class
        val config = SourceFile.kotlin(
            "Sorting.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApi
            
            @DataApi
            class Sorting(
                val order: Comparator<String> = object : Comparator<String> {
                    private val lengths = HashMap<String, Int>()
                    private fun length(text: String) = lengths.getOrPut(text) { text.length }
                    override fun compare(a: String, b: String) = length(a) - length(b)
                }
            )
            """.trimIndent()
        )
        val builder = SourceFile.kotlin(
            "SortingBuilder.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            @DataApiBuilder
            class SortingBuilder {
                var order: Comparator<String>? = null
                internal fun build(): Sorting = generatedByCompilerPlugin()
            }
            
            object Runner {
                @JvmStatic fun compared(): Int = SortingBuilder().build().order.compare("abc", "a")
            }
            """.trimIndent()
        )

        // when
        val result = KotlinCompilation().apply {
            sources = listOf(config, builder)
            compilerPluginRegistrars = listOf(DataApiCompilerPluginRegistrar())
            inheritClassPath = true
        }.compile()

        // then
        assert(result.exitCode == KotlinCompilation.ExitCode.OK)
        val compared = result.classLoader.loadClass("sample.Runner").getMethod("compared").invoke(null)
        assert(compared == 2)
    }

}
