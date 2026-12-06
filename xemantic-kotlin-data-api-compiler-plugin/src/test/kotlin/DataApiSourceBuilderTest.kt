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
import com.xemantic.kotlin.data.api.compiler.ir.DataApiIrGenerationExtension
import com.xemantic.kotlin.test.assert
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import java.lang.reflect.InvocationTargetException
import kotlin.test.Test

/**
 * Registers only the IR pass, so that these tests exercise it against a hand-written builder of
 * exactly the shape the symbol processor emits, without the FIR generator also acting on the
 * sample class.
 */
private class IrOnlyRegistrar : CompilerPluginRegistrar() {

    override val pluginId: String = DATA_API_PLUGIN_ID

    override val supportsK2: Boolean = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        IrGenerationExtension.registerExtension(DataApiIrGenerationExtension())
    }

}

/**
 * What the compiler plugin adds to a builder the symbol processor wrote as source: the assignment
 * tracking behind its plain properties, and the body of its `build()`.
 *
 * The sample mirrors every shape a primary constructor default can take, and the builder is
 * written out by hand rather than produced by the processor: what is under test is the *contract*
 * between the two halves — a `@DataApiBuilder` class, a plain `var` per constructor parameter, a
 * `build()` left as a stub — so a test that generated its own input would assert nothing about a
 * consumer whose builder came from the published processor.
 */
class DataApiSourceBuilderTest {

    private val source = SourceFile.kotlin(
        "Sample.kt",
        $$"""
        package sample
        
        import com.xemantic.kotlin.data.api.DataApi
        import com.xemantic.kotlin.data.api.DataApiBuilder
        import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
        
        @DataApi
        class Server(
            val host: String,
            val port: Int = 8080,
            val protocol: String? = "https",
            val url: String = "$protocol://$host:$port",
            private val secret: String = "default"
        ) {
            fun secret(): String = secret
        }
        
        @DataApiBuilder
        class ServerBuilder {
            var host: String? = null
            var port: Int? = null
            var protocol: String? = null
            var url: String? = null
            private var secret: String? = null
            @Suppress("RedundantVisibilityModifier")
            internal fun build(): Server = generatedByCompilerPlugin()
        }
        
        @Suppress("UnusedReceiverParameter")
        fun Server.copy(block: ServerBuilder.() -> Unit): Server = generatedByCompilerPlugin()
        
        class Response<V>(val body: V, val status: Int)
        
        @DataApiBuilder
        class ResponseBuilder<V> {
            var body: V? = null
            var status: Int? = null
            fun build(): Response<V> = generatedByCompilerPlugin()
        }
        
        object Runner {
            @JvmStatic fun render(server: Server): String =
                server.host + "|" + server.port + "|" + server.protocol + "|" + server.url
            @JvmStatic fun allDefaults(): String =
                render(ServerBuilder().apply { host = "example.com" }.build())
            @JvmStatic fun assignedPort(): String =
                render(ServerBuilder().apply { host = "h"; port = 99 }.build())
            @JvmStatic fun assignedNullProtocol(): String =
                render(ServerBuilder().apply { host = "h"; protocol = null }.build())
            @JvmStatic fun everythingAssigned(): String =
                render(
                    ServerBuilder().apply {
                        host = "h"; port = 1; protocol = "ftp"; url = "explicit"
                    }.build()
                )
            @JvmStatic fun copied(): String =
                render(
                    ServerBuilder().apply { host = "h"; protocol = null }.build().copy { port = 1 }
                )
            @JvmStatic fun copiedSecret(): String =
                ServerBuilder().apply { host = "h" }.build().copy { }.secret()
            @JvmStatic fun copiedWithoutHost(): String =
                render(ServerBuilder().apply { host = "h" }.build().copy { host = null })
            @JvmStatic fun nothingAssigned(): String =
                render(ServerBuilder().build())
            @JvmStatic fun assignedNullPort(): String =
                render(ServerBuilder().apply { host = "h"; port = null }.build())
            @JvmStatic fun nullBody(): String =
                ResponseBuilder<String?>().apply { body = null; status = 200 }.build()
                    .let { "" + it.body + "|" + it.status }
            @JvmStatic fun unassignedBody(): String =
                ResponseBuilder<String?>().apply { status = 200 }.build()
                    .let { "" + it.body + "|" + it.status }
        }
        """.trimIndent()
    )

    private val result: JvmCompilationResult = KotlinCompilation().apply {
        sources = listOf(source)
        compilerPluginRegistrars = listOf(IrOnlyRegistrar())
        inheritClassPath = true
    }.compile()

    private fun run(name: String): String {
        assert(result.exitCode == KotlinCompilation.ExitCode.OK)
        return try {
            result.classLoader.loadClass("sample.Runner").getMethod(name).invoke(null) as String
        } catch (e: InvocationTargetException) {
            "THREW ${e.targetException::class.simpleName}: ${e.targetException.message}"
        }
    }

    @Test
    fun `should apply every declared default when nothing was assigned`() {
        // then
        assert(run("allDefaults") == "example.com|8080|https|https://example.com:8080")
    }

    @Test
    fun `should let a default expression see a preceding property that was assigned`() {
        // then
        // `url` defaults to "${'$'}protocol://${'$'}host:${'$'}port", so the assigned port has to reach it —
        // which is why each property resolves into a local before the constructor call
        assert(run("assignedPort") == "h|99|https|https://h:99")
    }

    @Test
    fun `should carry an explicitly assigned null into a default expression`() {
        // then
        // assigning null is not the same as leaving the property alone: the flag says it was
        // assigned, so `protocol` stays null instead of defaulting back to "https"
        assert(run("assignedNullProtocol") == "h|8080|null|null://h:8080")
    }

    @Test
    fun `should prefer an assigned value over every default`() {
        // then
        assert(run("everythingAssigned") == "h|1|ftp|explicit")
    }

    @Test
    fun `should report a required property left unassigned`() {
        // then
        assert(
            run("nothingAssigned") == "THREW IllegalArgumentException: Cannot build Server: " +
                "missing required properties [host]"
        )
    }

    @Test
    fun `should report a defaulted non-nullable property explicitly assigned null`() {
        // then
        // null alone would have selected the default; the flag says the caller asked for it
        assert(
            run("assignedNullPort") == "THREW IllegalArgumentException: Cannot build Server: " +
                "missing required properties [port]"
        )
    }

    @Test
    fun `should accept null assigned to a bare type parameter property`() {
        // then
        assert(run("nullBody") == "null|200")
    }

    @Test
    fun `should report a bare type parameter property that was never assigned`() {
        // then
        assert(
            run("unassignedBody") == "THREW IllegalArgumentException: Cannot build Response: " +
                "missing required properties [body]"
        )
    }

    @Test
    fun `should copy by carrying every value over rather than recomputing it`() {
        // then
        // the null `protocol` is carried, not re-defaulted to "https", and so is the `url` that
        // was derived from the port the original had — a copy holds what the instance held
        assert(run("copied") == "h|1|null|null://h:8080")
    }

    @Test
    fun `should let a non-public property take its default in a copy`() {
        // then
        assert(run("copiedSecret") == "default")
    }

    @Test
    fun `should validate a copy like a fresh instance`() {
        // then
        assert(
            run("copiedWithoutHost") == "THREW IllegalArgumentException: Cannot build Server: " +
                "missing required properties [host]"
        )
    }

}
