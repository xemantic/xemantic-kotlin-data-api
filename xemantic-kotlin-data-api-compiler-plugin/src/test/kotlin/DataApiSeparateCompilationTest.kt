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

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.xemantic.kotlin.test.assert
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import java.io.File
import java.net.URLClassLoader
import kotlin.test.Test

/**
 * A class and its builder compiled **apart**, which is what incremental compilation does to the
 * two files of a consumer: each is recompiled when it changes, against the other as it was last
 * compiled.
 *
 * A default value is therefore evaluated by the class, in a constructor the builder calls, and
 * never by a copy of the expression in the builder — which a change to the default would not
 * reach, and which a builder compiled alone could not even make, a class read from binaries
 * having only a stub where the expression was.
 */
class DataApiSeparateCompilationTest {

    private fun server(port: Int) = SourceFile.kotlin(
        "Server.kt",
        $$"""
        package sample
        
        import com.xemantic.kotlin.data.api.DataApi
        
        @DataApi
        class Server(
            val host: String,
            val port: Int = $$port,
            val url: String = "https://$host:$port"
        )
        """.trimIndent()
    )

    private val builder = SourceFile.kotlin(
        "ServerBuilder.kt",
        """
        package sample
        
        import com.xemantic.kotlin.data.api.DataApiBuilder
        import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
        
        @DataApiBuilder
        class ServerBuilder {
            var host: String? = null
            var port: Int? = null
            var url: String? = null
            internal fun build(): Server = generatedByCompilerPlugin()
        }
        
        object Runner {
            @JvmStatic fun url(): String = ServerBuilder().apply { host = "example.com" }.build().url
        }
        """.trimIndent()
    )

    private fun compile(vararg sources: SourceFile, against: JvmCompilationResult? = null) =
        KotlinCompilation().apply {
            this.sources = sources.toList()
            classpaths = listOfNotNull(against?.outputDirectory)
            compilerPluginRegistrars = listOf(DataApiCompilerPluginRegistrar())
            inheritClassPath = true
        }.compile()

    /** Runs `Runner.url()` off the given outputs, an earlier one hiding the classes of a later. */
    private fun url(vararg outputs: File): Any? = URLClassLoader(
        outputs.map { it.toURI().toURL() }.toTypedArray(),
        javaClass.classLoader
    ).loadClass("sample.Runner").getMethod("url").invoke(null)

    @Test
    fun `should build through a class read from binaries`() {
        // given
        val both = compile(server(port = 8080), builder)

        // when
        val builderAlone = compile(builder, against = both)

        // then
        assert(builderAlone.exitCode == KotlinCompilation.ExitCode.OK)
        assert(url(builderAlone.outputDirectory, both.outputDirectory) == "https://example.com:8080")
    }

    @Test
    fun `should evaluate a default changed since the builder was compiled`() {
        // given
        val both = compile(server(port = 8080), builder)

        // when
        val serverAlone = compile(server(port = 9090), against = both)

        // then
        assert(serverAlone.exitCode == KotlinCompilation.ExitCode.OK)
        assert(url(serverAlone.outputDirectory, both.outputDirectory) == "https://example.com:9090")
    }

}
