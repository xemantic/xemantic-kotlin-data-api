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
 *
 * A default value is not among the things the builder has to reach: it is evaluated by a
 * constructor of the class, in the class's own file, so it may refer to anything that file can.
 */
class DataApiCrossFileTest {

    @Test
    fun `should evaluate a default read statically from the builder's file`() {
        // given: a constant is inlined, and a `@JvmField` of a companion is a static field of
        // the class, read without the instance a private companion keeps out of reach
        val config = SourceFile.kotlin(
            "Config.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApi
            
            private const val DEFAULT_PORT = 8080
            
            @DataApi
            class Config(
                val host: String,
                val port: Int = DEFAULT_PORT,
                val timeout: Int = DEFAULT_TIMEOUT
            ) {
                private companion object {
                    @JvmField val DEFAULT_TIMEOUT = 30
                }
            }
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
                var timeout: Int? = null
                internal fun build(): Config = generatedByCompilerPlugin()
            }
            
            object Runner {
                @JvmStatic fun sum(): Int = ConfigBuilder().apply { host = "h" }.build().run {
                    port + timeout
                }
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
        val sum = result.classLoader.loadClass("sample.Runner").getMethod("sum").invoke(null)
        assert(sum == 8110)
    }

    @Test
    fun `should evaluate a default naming a class with a private companion from the builder's file`() {
        // given: the class is named only to qualify what it nests, and its companion's
        // instance, which a private companion keeps out of reach, is never read — not by a
        // class literal either, nor by the constructor of a class nested in the companion
        val config = SourceFile.kotlin(
            "Engine.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApi
            
            @DataApi
            class Engine(
                val mode: Engine.Mode = Engine.Mode.FAST,
                val limits: Engine.Limits = Engine.Limits(),
                val retries: Int = Engine.Defaults.retries,
                val kind: String = Companion::class.java.simpleName,
                val spare: Int = Companion.Spare().count
            ) {
                enum class Mode { FAST, SAFE }
                class Limits(val max: Int = 40)
                object Defaults {
                    val retries = 2
                }
                private companion object {
                    const val UNUSED = 1
                    class Spare(val count: Int = 100)
                }
            }
            """.trimIndent()
        )
        val builder = SourceFile.kotlin(
            "EngineBuilder.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            @DataApiBuilder
            class EngineBuilder {
                var mode: Engine.Mode? = null
                var limits: Engine.Limits? = null
                var retries: Int? = null
                var kind: String? = null
                var spare: Int? = null
                internal fun build(): Engine = generatedByCompilerPlugin()
            }
            
            object Runner {
                @JvmStatic fun sum(): Int = EngineBuilder().build().run {
                    mode.ordinal + limits.max + retries + spare + kind.length
                }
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
        val sum = result.classLoader.loadClass("sample.Runner").getMethod("sum").invoke(null)
        assert(sum == 151)
    }

    @Test
    fun `should evaluate a default calling a protected member of the package from the builder's file`() {
        // given: Kotlin's `protected` is the JVM's, which reaches the package, and the
        // builder, no subclass of anything, is a class of that package
        val config = SourceFile.kotlin(
            "Leaf.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApi
            
            open class Base {
                companion object {
                    @JvmStatic protected fun defaultA(): Int = 3
                    @JvmStatic protected fun defaultB(): Int = 4
                }
            }
            
            @DataApi
            class Leaf(
                val a: Int = defaultA(),
                val b: Int = defaultB() + 0
            ) : Base()
            """.trimIndent()
        )
        val builder = SourceFile.kotlin(
            "LeafBuilder.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            @DataApiBuilder
            class LeafBuilder {
                var a: Int? = null
                var b: Int? = null
                internal fun build(): Leaf = generatedByCompilerPlugin()
            }
            
            object Runner {
                @JvmStatic fun sum(): Int = LeafBuilder().build().run { a + b }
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
        val sum = result.classLoader.loadClass("sample.Runner").getMethod("sum").invoke(null)
        assert(sum == 7)
    }

    @Test
    fun `should evaluate a default calling a protected member inherited through a generic class of another package`() {
        // given: the member is declared in the builder's package, and reaches the class through
        // a generic one of another package, which hands it out as a substituted copy of its own
        val config = SourceFile.kotlin(
            "Node.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApi
            
            open class Base<T> {
                protected fun weight(): Int = 5
                protected fun item(): T? = null
            }
            
            @DataApi
            class Node(
                val parent: Node? = null,
                val weight: Int = parent?.weight() ?: 2,
                val item: String = parent?.item() ?: "none"
            ) : other.Middle<String>()
            """.trimIndent()
        )
        val middle = SourceFile.kotlin(
            "Middle.kt",
            """
            package other
            
            open class Middle<T> : sample.Base<T>()
            """.trimIndent()
        )
        val builder = SourceFile.kotlin(
            "NodeBuilder.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            @DataApiBuilder
            class NodeBuilder {
                var parent: Node? = null
                var weight: Int? = null
                var item: String? = null
                internal fun build(): Node = generatedByCompilerPlugin()
            }
            
            object Runner {
                @JvmStatic fun weight(): Int = NodeBuilder().apply {
                    parent = NodeBuilder().build()
                }.build().run { weight + item.length }
            }
            """.trimIndent()
        )

        // when
        val result = KotlinCompilation().apply {
            sources = listOf(config, middle, builder)
            compilerPluginRegistrars = listOf(DataApiCompilerPluginRegistrar())
            inheritClassPath = true
        }.compile()

        // then
        assert(result.exitCode == KotlinCompilation.ExitCode.OK)
        val weight = result.classLoader.loadClass("sample.Runner").getMethod("weight").invoke(null)
        assert(weight == 9)
    }

    @Test
    fun `should call a protected primary constructor from the builder's file`() {
        // given: Kotlin's `protected` is the JVM's, which reaches the package, and the builder
        // is always a class of the package of the one it builds
        val config = SourceFile.kotlin(
            "Token.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApi
            
            @DataApi
            class Token protected constructor(val value: String)
            """.trimIndent()
        )
        val builder = SourceFile.kotlin(
            "TokenBuilder.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            @DataApiBuilder
            class TokenBuilder {
                var value: String? = null
                internal fun build(): Token = generatedByCompilerPlugin()
            }
            
            object Runner {
                @JvmStatic fun value(): String = TokenBuilder().apply {
                    value = "abc"
                }.build().value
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
        val value = result.classLoader.loadClass("sample.Runner").getMethod("value").invoke(null)
        assert(value == "abc")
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

    @Test
    fun `should evaluate a default declaring a subclass of a protected API from the builder's file`() {
        // given: the anonymous object calls a protected constructor as its supertype's, and
        // the protected members it inherits — from a lambda as well, a class of its own — and
        // goes on doing so wherever it is copied to, the package of the supertype being
        // another one
        val task = SourceFile.kotlin(
            "other/Task.kt",
            """
            package other
            
            abstract class Task protected constructor() {
                protected val base: Int = 1
                protected open fun weight(): Int = 7
                abstract fun cost(): Int
            }
            """.trimIndent()
        )
        val config = SourceFile.kotlin(
            "Job.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApi
            import other.Task
            
            @DataApi
            class Job(
                val task: Task = object : Task() {
                    override fun weight(): Int = 2 * super.weight()
                    override fun cost(): Int {
                        val inherited: () -> Int = { super.weight() + base }
                        return listOf(1, 2).sumOf { it * weight() } + inherited()
                    }
                }
            )
            """.trimIndent()
        )
        val builder = SourceFile.kotlin(
            "JobBuilder.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            import other.Task
            
            @DataApiBuilder
            class JobBuilder {
                var task: Task? = null
                internal fun build(): Job = generatedByCompilerPlugin()
            }
            
            object Runner {
                @JvmStatic fun cost(): Int = JobBuilder().build().task.cost()
            }
            """.trimIndent()
        )

        // when
        val result = KotlinCompilation().apply {
            sources = listOf(task, config, builder)
            compilerPluginRegistrars = listOf(DataApiCompilerPluginRegistrar())
            inheritClassPath = true
        }.compile()

        // then
        assert(result.exitCode == KotlinCompilation.ExitCode.OK)
        val cost = result.classLoader.loadClass("sample.Runner").getMethod("cost").invoke(null)
        assert(cost == 50)
    }

    @Test
    fun `should evaluate a default converting a lambda into a private interface from the builder's file`() {
        // given: a private `fun interface` is out of reach by name alone, like a private class
        // whose constructor is not — top-level or nested, the JVM keeps both in the package
        val config = SourceFile.kotlin(
            "Pipeline.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApi
            
            private fun interface Step { fun run(): Int }
            
            private class Fixed(val value: Int) { fun run(): Int = value }
            
            @DataApi
            class Pipeline(
                val first: Any = Step { 1 },
                val second: Any = Nested { 20 },
                val third: Any = Fixed(300)
            ) {
                private fun interface Nested { fun run(): Int }
                fun sum(): Int =
                    (first as Step).run() + (second as Nested).run() + (third as Fixed).run()
            }
            """.trimIndent()
        )
        val builder = SourceFile.kotlin(
            "PipelineBuilder.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            @DataApiBuilder
            class PipelineBuilder {
                var first: Any? = null
                var second: Any? = null
                var third: Any? = null
                internal fun build(): Pipeline = generatedByCompilerPlugin()
            }
            
            object Runner {
                @JvmStatic fun sum(): Int = PipelineBuilder().build().sum()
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
        val sum = result.classLoader.loadClass("sample.Runner").getMethod("sum").invoke(null)
        assert(sum == 321)
    }

    @Test
    fun `should evaluate a default calling a Java member of the package from the builder's file`() {
        // given: Java's `protected` reaches the package, as its lack of a modifier does, and
        // the builder, no subclass of anything, is a class of that package
        val config = SourceFile.kotlin(
            "Limits.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApi
            
            @DataApi
            class Limits(
                val min: Int = JavaDefaults.min(),
                val max: Int = JavaDefaults.max()
            )
            """.trimIndent()
        )
        val defaults = SourceFile.java(
            "JavaDefaults.java",
            """
            package sample;
            
            public class JavaDefaults {
                protected static int min() { return 1; }
                static int max() { return 9; }
            }
            """.trimIndent()
        )
        val builder = SourceFile.kotlin(
            "LimitsBuilder.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            @DataApiBuilder
            class LimitsBuilder {
                var min: Int? = null
                var max: Int? = null
                internal fun build(): Limits = generatedByCompilerPlugin()
            }
            
            object Runner {
                @JvmStatic fun range(): Int = LimitsBuilder().build().run { max - min }
            }
            """.trimIndent()
        )

        // when
        val result = KotlinCompilation().apply {
            sources = listOf(config, defaults, builder)
            compilerPluginRegistrars = listOf(DataApiCompilerPluginRegistrar())
            inheritClassPath = true
        }.compile()

        // then
        assert(result.exitCode == KotlinCompilation.ExitCode.OK)
        val range = result.classLoader.loadClass("sample.Runner").getMethod("range").invoke(null)
        assert(range == 8)
    }

    @Test
    fun `should evaluate a default referring to the private declarations of its file`() {
        // given: a private function, the members of a private companion, one of them referred
        // to rather than called, and a private setter — none of which the builder's file
        // could reach, and all of which the class's own constructor evaluates; and a property
        // named like the last parameter of that constructor
        val ticket = SourceFile.kotlin(
            "Ticket.kt",
            """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApi
            
            private fun prefix() = "T"
            
            var next = 0
                private set
            
            @DataApi
            class Ticket(
                val label: String = prefix(),
                val limit: Int = limit(),
                val size: () -> Int = ::SIZE,
                val id: Int = run { next += 1; next },
                val marker: String? = "m"
            ) {
                private companion object {
                    const val SIZE = 4
                    fun limit() = 7
                }
            }
            """.trimIndent()
        )
        val builder = SourceFile.kotlin(
            "TicketBuilder.kt",
            $$"""
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            @DataApiBuilder
            class TicketBuilder {
                var label: String? = null
                var limit: Int? = null
                var size: (() -> Int)? = null
                var id: Int? = null
                var marker: String? = null
                internal fun build(): Ticket = generatedByCompilerPlugin()
            }
            
            object Runner {
                @JvmStatic fun render(): String = TicketBuilder().build().run {
                    "$label$limit${size()}$id$marker"
                }
            }
            """.trimIndent()
        )

        // when
        val result = KotlinCompilation().apply {
            sources = listOf(ticket, builder)
            compilerPluginRegistrars = listOf(DataApiCompilerPluginRegistrar())
            inheritClassPath = true
        }.compile()

        // then
        assert(result.exitCode == KotlinCompilation.ExitCode.OK)
        val rendered = result.classLoader.loadClass("sample.Runner").getMethod("render").invoke(null)
        assert(rendered == "T741m")
    }

}
