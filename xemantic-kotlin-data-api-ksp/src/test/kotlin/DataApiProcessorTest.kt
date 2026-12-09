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

package com.xemantic.kotlin.data.api.ksp

import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.KSAnnotated
import com.xemantic.kotlin.test.assert
import com.xemantic.kotlin.test.sameAs
import java.io.File
import kotlin.test.Test

class DataApiProcessorTest {

    @Test
    fun `should generate a builder and a factory carrying the documentation of each property`() {
        // when
        val processing = process(
            """
            /**
             * A person.
             *
             * @property name the person's full name.
             */
            @DataApi
            class Person(
                val name: String,
                /** The person's age in years, or `null` when unknown. */
                val age: Int?
            )
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * A person.
             *
             * The properties of a [Person] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            class PersonBuilder internal constructor() {
            
                /**
                 * the person's full name.
                 */
                var name: String? = null
            
                /**
                 * The person's age in years, or `null` when unknown.
                 */
                var age: Int? = null
            
                /**
                 * Creates a [Person] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Person = generatedByCompilerPlugin()
            
            }
            
            /**
             * A person.
             *
             * Builds a [Person] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            fun Person(block: PersonBuilder.() -> Unit): Person =
                PersonBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [Person], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun Person.copy(block: PersonBuilder.() -> Unit): Person =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should mirror the visibility of an internal class onto everything it generates`() {
        // when
        val processing = process(
            """
            @DataApi
            internal class Secret(val token: String)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * The properties of a [Secret] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            internal class SecretBuilder internal constructor() {
            
                var token: String? = null
            
                /**
                 * Creates a [Secret] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Secret = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [Secret] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            internal fun Secret(block: SecretBuilder.() -> Unit): Secret =
                SecretBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [Secret], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            internal fun Secret.copy(block: SecretBuilder.() -> Unit): Secret =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should mirror an internal property at its declared visibility on the builder`() {
        // when
        val processing = process(
            """
            @DataApi
            class Credentials(val user: String, internal val token: String)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * The properties of a [Credentials] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            class CredentialsBuilder internal constructor() {
            
                var user: String? = null
            
                internal var token: String? = null
            
                /**
                 * Creates a [Credentials] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Credentials = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [Credentials] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            fun Credentials(block: CredentialsBuilder.() -> Unit): Credentials =
                CredentialsBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [Credentials], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun Credentials.copy(block: CredentialsBuilder.() -> Unit): Credentials =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should declare nothing but the properties and a build stub on the builder`() {
        // when
        val processing = process(
            """
            @DataApi
            class Server(val host: String, val port: Int = 8080)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        // assignment tracking, validation and the constructor call are the compiler plugin's:
        // none of them is a name a call site resolves, so none of them is source
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * The properties of a [Server] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            class ServerBuilder internal constructor() {
            
                var host: String? = null
            
                var port: Int? = null
            
                /**
                 * Creates a [Server] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Server = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [Server] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            fun Server(block: ServerBuilder.() -> Unit): Server =
                ServerBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [Server], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun Server.copy(block: ServerBuilder.() -> Unit): Server =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should hide a private property on the builder`() {
        // when
        val processing = process(
            """
            @DataApi
            class Credentials(val user: String, private val salt: String = "pepper")
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        // what the author hid stays assignable by nothing at all, the DSL included
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * The properties of a [Credentials] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            class CredentialsBuilder internal constructor() {
            
                var user: String? = null
            
                private var salt: String? = null
            
                /**
                 * Creates a [Credentials] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Credentials = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [Credentials] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            fun Credentials(block: CredentialsBuilder.() -> Unit): Credentials =
                CredentialsBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [Credentials], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun Credentials.copy(block: CredentialsBuilder.() -> Unit): Credentials =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should mirror the type parameters of a generic class including their bounds`() {
        // when
        val processing = process(
            """
            @DataApi
            class Response<T : Comparable<T>, V>(val body: V, val key: T, val status: Int?)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        // the compiler plugin has to reject a *bounded* type parameter, its bound providers
        // running before any bound has a resolved type; a symbol processor just reads it
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * The properties of a [Response] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            class ResponseBuilder<T : Comparable<T>, V> internal constructor() {
            
                var body: V? = null
            
                var key: T? = null
            
                var status: Int? = null
            
                /**
                 * Creates a [Response] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Response<T, V> = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [Response] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            fun <T : Comparable<T>, V> Response(block: ResponseBuilder<T, V>.() -> Unit): Response<T, V> =
                ResponseBuilder<T, V>().apply(block).build()
            
            /**
             * Creates a copy of this [Response], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun <T : Comparable<T>, V> Response<T, V>.copy(block: ResponseBuilder<T, V>.() -> Unit): Response<T, V> =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should import the types of another package and leave default imports implicit`() {
        // when
        val processing = process(
            """
            import kotlin.time.Duration
            import java.util.concurrent.atomic.AtomicReference
            
            @DataApi
            class Job(
                val timeout: Duration,
                val tags: Map<String, List<Int>>,
                val state: AtomicReference<out CharSequence>?,
                val any: List<*>
            )
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            import java.util.concurrent.atomic.AtomicReference
            import kotlin.time.Duration
            
            /**
             * The properties of a [Job] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            class JobBuilder internal constructor() {
            
                var timeout: Duration? = null
            
                var tags: Map<String, List<Int>>? = null
            
                var state: AtomicReference<out CharSequence>? = null
            
                var any: List<*>? = null
            
                /**
                 * Creates a [Job] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Job = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [Job] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            fun Job(block: JobBuilder.() -> Unit): Job =
                JobBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [Job], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun Job.copy(block: JobBuilder.() -> Unit): Job =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should spell a type fully qualified when its simple name is already taken`() {
        // when
        val processing = process(
            """
            class String
            
            @DataApi
            class Clash(
                val mine: String,
                val theirs: kotlin.String,
                val date: java.util.Date,
                val sqlDate: java.sql.Date
            )
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        // a name belongs to the first declaration to claim it
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            import java.util.Date
            
            /**
             * The properties of a [Clash] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            class ClashBuilder internal constructor() {
            
                var mine: String? = null
            
                var theirs: kotlin.String? = null
            
                var date: Date? = null
            
                var sqlDate: java.sql.Date? = null
            
                /**
                 * Creates a [Clash] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Clash = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [Clash] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            fun Clash(block: ClashBuilder.() -> Unit): Clash =
                ClashBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [Clash], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun Clash.copy(block: ClashBuilder.() -> Unit): Clash =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should spell function types and type aliases the way their author did`() {
        // when
        val processing = process(
            """
            typealias Handler<T> = (T) -> Unit
            
            @DataApi
            class Callbacks(
                val onEvent: (String, Int) -> Boolean,
                val onClose: (suspend StringBuilder.() -> Unit)?,
                val handler: Handler<String>
            )
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * The properties of a [Callbacks] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            class CallbacksBuilder internal constructor() {
            
                var onEvent: ((String, Int) -> Boolean)? = null
            
                var onClose: (suspend StringBuilder.() -> Unit)? = null
            
                var handler: Handler<String>? = null
            
                /**
                 * Creates a [Callbacks] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Callbacks = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [Callbacks] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            fun Callbacks(block: CallbacksBuilder.() -> Unit): Callbacks =
                CallbacksBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [Callbacks], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun Callbacks.copy(block: CallbacksBuilder.() -> Unit): Callbacks =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should keep the annotations of a property type`() {
        // given: `@Themed () -> Unit` is another type without its annotation, the way a
        // composable function is; an annotation taking arguments is beyond a symbol processor
        // when
        val processing = process(
            """
            @Target(AnnotationTarget.TYPE)
            annotation class Themed
            
            @Target(AnnotationTarget.TYPE)
            annotation class Sized(val max: Int)
            
            @DataApi
            class Slot(
                val content: @Themed () -> Unit,
                val fallback: (@Themed () -> Unit)?,
                val extension: (@Themed String).() -> Unit,
                val items: List<@Themed String>,
                val title: @Sized(3) String
            )
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        val properties = processing.file.lines().filter { it.trim().startsWith("var ") }
        assert(
            properties == listOf(
                "    var content: (@Themed () -> Unit)? = null",
                "    var fallback: (@Themed () -> Unit)? = null",
                "    var extension: ((@Themed String).() -> Unit)? = null",
                "    var items: List<@Themed String>? = null",
                "    var title: String? = null"
            )
        )
    }

    @Test
    fun `should wait for a property type another processor generates`() {
        // given: a type that does not exist before the first round completes
        val item = SymbolProcessorProvider { environment ->
            object : SymbolProcessor {
                private var generated = false
                override fun process(resolver: Resolver): List<KSAnnotated> {
                    if (!generated) {
                        generated = true
                        environment.codeGenerator
                            .createNewFile(Dependencies(aggregating = false), "sample", "Item")
                            .writer()
                            .use { it.write("package sample\n\nclass Item\n") }
                    }
                    return emptyList()
                }
            }
        }

        // when
        val processing = process(
            """
            @DataApi
            class Order(val item: Item, val alternatives: List<Item>)
            """.trimIndent(),
            others = listOf(item)
        )

        // then
        assert(processing.succeeded)
        val properties = processing.generated.getValue("OrderBuilder.kt").lines()
            .filter { it.trim().startsWith("var ") }
        assert(
            properties == listOf(
                "    var item: Item? = null",
                "    var alternatives: List<Item>? = null"
            )
        )
    }

    @Test
    fun `should escape only the names that cannot do without it`() {
        // when
        val processing = process(
            """
            @DataApi
            class Range(val data: ByteArray, val value: Int, val `in`: Int)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        // soft keywords are ordinary identifiers wherever a name is expected, a hard keyword is not
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * The properties of a [Range] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            class RangeBuilder internal constructor() {
            
                var data: ByteArray? = null
            
                var value: Int? = null
            
                var `in`: Int? = null
            
                /**
                 * Creates a [Range] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Range = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [Range] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            fun Range(block: RangeBuilder.() -> Unit): Range =
                RangeBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [Range], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun Range.copy(block: RangeBuilder.() -> Unit): Range =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should move the bounds of a type parameter declaring several into a where clause`() {
        // when
        val processing = process(
            """
            @DataApi
            class Sorted<T>(val items: List<T>) where T : Comparable<T>, T : CharSequence
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * The properties of a [Sorted] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            class SortedBuilder<T> internal constructor() where T : Comparable<T>, T : CharSequence {
            
                var items: List<T>? = null
            
                /**
                 * Creates a [Sorted] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Sorted<T> = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [Sorted] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            fun <T> Sorted(block: SortedBuilder<T>.() -> Unit): Sorted<T> where T : Comparable<T>, T : CharSequence =
                SortedBuilder<T>().apply(block).build()
            
            /**
             * Creates a copy of this [Sorted], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun <T> Sorted<T>.copy(block: SortedBuilder<T>.() -> Unit): Sorted<T> where T : Comparable<T>, T : CharSequence =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should spell out public for a module in explicit API mode`() {
        // when
        val processing = process(
            """
            @DataApi
            class Credentials(val user: String, internal val token: String)
            """.trimIndent(),
            explicitApi = true
        )

        // then
        assert(processing.succeeded)
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * The properties of a [Credentials] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            public class CredentialsBuilder internal constructor() {
            
                public var user: String? = null
            
                internal var token: String? = null
            
                /**
                 * Creates a [Credentials] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Credentials = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [Credentials] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            public fun Credentials(block: CredentialsBuilder.() -> Unit): Credentials =
                CredentialsBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [Credentials], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            public fun Credentials.copy(block: CredentialsBuilder.() -> Unit): Credentials =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should document a builder property from a param tag unless it has a KDoc of its own`() {
        // when
        val processing = process(
            """
            /**
             * An account.
             *
             * @param id opaque identifier assigned by the server.
             * @param email overridden by the KDoc on the parameter.
             */
            @DataApi
            class Account(
                val id: String,
                /** Primary contact address. */
                val email: String,
                val note: String?
            )
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        // the inline KDoc is the more specific of the two,
        // and a property nobody documented gets no comment at all
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * An account.
             *
             * The properties of a [Account] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @DataApiBuilder
            @DataApiDsl
            class AccountBuilder internal constructor() {
            
                /**
                 * opaque identifier assigned by the server.
                 */
                var id: String? = null
            
                /**
                 * Primary contact address.
                 */
                var email: String? = null
            
                var note: String? = null
            
                /**
                 * Creates a [Account] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): Account = generatedByCompilerPlugin()
            
            }
            
            /**
             * An account.
             *
             * Builds a [Account] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            fun Account(block: AccountBuilder.() -> Unit): Account =
                AccountBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [Account], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun Account.copy(block: AccountBuilder.() -> Unit): Account =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should carry the opt-ins of the class onto everything it generates`() {
        // given: a property type behind an opt-in marker, which the generated file — one its
        // author cannot edit — refers to just as the class does
        // when
        val processing = process(
            """
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            annotation class ExperimentalId
            
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            annotation class ExperimentalUser
            
            @ExperimentalId
            class UserId(val value: String)
            
            @OptIn(ExperimentalId::class)
            @ExperimentalUser
            @DataApi
            class User(val id: UserId)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        processing.file sameAs /* language=kotlin */ """
            package sample
            
            import com.xemantic.kotlin.data.api.DataApiBuilder
            import com.xemantic.kotlin.data.api.DataApiDsl
            import com.xemantic.kotlin.data.api.generatedByCompilerPlugin
            
            /**
             * The properties of a [User] under construction. Every property is optional here; the required ones left unassigned are reported once the block completes.
             */
            @OptIn(ExperimentalId::class)
            @ExperimentalUser
            @DataApiBuilder
            @DataApiDsl
            class UserBuilder internal constructor() {
            
                var id: UserId? = null
            
                /**
                 * Creates a [User] from the assigned properties. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
                 */
                internal fun build(): User = generatedByCompilerPlugin()
            
            }
            
            /**
             * Builds a [User] from the properties assigned in [block]. A property left unassigned takes its declared default value, while one assigned `null` stays `null`.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @OptIn(ExperimentalId::class)
            @ExperimentalUser
            fun User(block: UserBuilder.() -> Unit): User =
                UserBuilder().apply(block).build()
            
            /**
             * Creates a copy of this [User], with everything [block] does not change carried over.
             *
             * Unlike a `data` class `copy`, this signature does not mention the properties, so it does not change when they do.
             *
             * @throws IllegalArgumentException when a required property was left unassigned.
             */
            @OptIn(ExperimentalId::class)
            @ExperimentalUser
            @Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
            fun User.copy(block: UserBuilder.() -> Unit): User =
                generatedByCompilerPlugin()
            
        """.trimIndent()
    }

    @Test
    fun `should generate a file that compiles from a KDoc containing a block comment`() {
        // given: block comments nest, so the pair is balanced in the author's source and has to
        // stay balanced in the copy
        // when
        val processing = process(
            """
            /**
             * A person.
             *
             * ```
             * Person { name = "x" } /* a note */
             * ```
             */
            @DataApi
            class Person(val name: String)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        assert("Person { name = \"x\" } /* a note */" in processing.file)
    }

    @Test
    fun `should carry an opt-in of the annotated file onto everything it generates`() {
        // when
        val processing = process(
            fileAnnotations = "@file:OptIn(ExperimentalId::class)\n\n",
            code = """
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            annotation class ExperimentalId
            
            @ExperimentalId
            class UserId(val value: String)
            
            @DataApi
            class User(val id: UserId)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        assert(
            processing.file.lines().count { it == "@OptIn(ExperimentalId::class)" } == 3
        )
    }

    @Test
    fun `should carry an opt-in written under another name onto everything it generates`() {
        // given: an import alias makes the name an annotation is written with one that says
        // nothing about what it is
        // when
        val processing = process(
            """
            import kotlin.OptIn as Allowing
            import kotlin.RequiresOptIn as Experimental
            
            @Experimental
            annotation class ExperimentalId
            
            @ExperimentalId
            class UserId(val value: String)
            
            @Allowing(ExperimentalId::class)
            @DataApi
            class User(val id: UserId)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        assert(
            processing.file.lines().count { it == "@OptIn(ExperimentalId::class)" } == 3
        )
    }

    @Test
    fun `should opt in where the package declares an OptIn of its own`() {
        // given: a class of the generated file's package beats a default import, and would
        // be what the opt-ins of the generated file resolve to
        // when
        val processing = process(
            fileAnnotations = "@file:kotlin.OptIn(ExperimentalId::class)\n\n",
            code = """
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            annotation class ExperimentalId
            
            @ExperimentalId
            class UserId(val value: String)
            
            class OptIn(val newsletter: Boolean)
            
            @DataApi
            class User(val id: UserId, val optIn: OptIn)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        assert("import kotlin.OptIn" in processing.file)
        assert("var optIn: sample.OptIn? = null" in processing.file)
    }

    @Test
    fun `should leave out an opt-in to a marker the generated file cannot name`() {
        // given: a file opting into a marker private to it, for the sake of something other
        // than the annotated class
        // when
        val processing = process(
            fileAnnotations = "@file:OptIn(Unstable::class)\n\n",
            code = """
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            private annotation class Unstable
            
            @Unstable
            private fun probe() = 1
            
            private val probed = probe()
            
            @DataApi
            class Person(val name: String)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        assert("Unstable" !in processing.file)
    }

    @Test
    fun `should carry a marker of the primary constructor onto everything it generates`() {
        // given: constructing the class needs the opt-in, which is all a builder is for
        // when
        val processing = process(
            """
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            annotation class Experimental
            
            @Experimental
            class Id(val value: String)
            
            @DataApi
            class Person @Experimental constructor(val id: Id)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        assert(processing.file.lines().count { it == "@Experimental" } == 3)
    }

    @Test
    fun `should opt into a marker of the class where the marker itself cannot be repeated`() {
        // given: a marker applicable to a class alone, which the factory and `copy` — functions
        // — cannot be annotated with
        // when
        val processing = process(
            """
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            @Target(AnnotationTarget.CLASS)
            annotation class ExperimentalUser
            
            @ExperimentalUser
            @DataApi
            class User(val id: String)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        val annotations = processing.file.lines().filter { "ExperimentalUser" in it }
        assert(
            annotations == listOf(
                "@ExperimentalUser",
                "@OptIn(ExperimentalUser::class)",
                "@OptIn(ExperimentalUser::class)"
            )
        )
    }

    @Test
    fun `should opt into a marker of the class that takes arguments`() {
        // given: the arguments are the author's to supply, and are not repeated
        // when
        val processing = process(
            """
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            annotation class Experimental(val since: String)
            
            @Experimental(since = "1.0")
            @DataApi
            class User(val id: String)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        assert(
            processing.file.lines().count { it == "@OptIn(Experimental::class)" } == 3
        )
    }

    @Test
    fun `should carry the opt-ins around the class onto everything it generates`() {
        // given: what lets the class name a property type is not always written on the class
        // when
        val processing = process(
            """
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            annotation class ExperimentalId
            
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            annotation class ExperimentalName
            
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            annotation class ExperimentalAge
            
            @ExperimentalId
            class UserId(val value: String)
            
            @ExperimentalName
            class UserName(val value: String)
            
            @ExperimentalAge
            class UserAge(val value: Int)
            
            @OptIn(ExperimentalId::class)
            class Users {
                @DataApi
                class User @OptIn(ExperimentalName::class) constructor(
                    val id: UserId,
                    val name: UserName,
                    @property:OptIn(ExperimentalAge::class) @param:OptIn(ExperimentalAge::class)
                    val age: UserAge
                )
                companion object
            }
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        assert(
            processing.file.lines().count {
                it == "@OptIn(ExperimentalId::class, ExperimentalName::class, ExperimentalAge::class)"
            } == 3
        )
    }

    @Test
    fun `should generate only for the classes of the common source set it is told about`() {
        // given
        val code = """
            @DataApi
            class Person(val name: String)
        """.trimIndent()

        // when
        val inCommonMain = process(code) { sources -> listOf(File("/else where"), sources) }
        // neither a directory merely starting like the one of the snippet, nor one inside it,
        // nor one of its name somewhere else
        val outsideCommonMain = process(code) { sources ->
            listOf(File("${sources.path}-jvm"), sources.resolve("jvm"), File("/sources"))
        }

        // then
        assert(inCommonMain.generated.keys == setOf("PersonBuilder.kt"))
        assert(outsideCommonMain.generated.isEmpty())
        assert(outsideCommonMain.errors.isEmpty())
    }

    @Test
    fun `should make the factory of a nested class as internal as the companion it extends`() {
        // given: a public extension of an internal companion object does not compile
        // when
        val processing = process(
            """
            class Outer {
                @DataApi
                class Inner(val value: String)
            
                internal companion object
            }
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        val declarations = processing.file.lines().filter {
            it.startsWith("class ") || " fun " in " $it" && !it.startsWith(" ")
        }
        assert(
            declarations == listOf(
                "class OuterInnerBuilder internal constructor() {",
                "internal fun Outer.Companion.Inner(block: OuterInnerBuilder.() -> Unit): Outer.Inner =",
                "fun Outer.Inner.copy(block: OuterInnerBuilder.() -> Unit): Outer.Inner ="
            )
        )
    }

    @Test
    fun `should default the block of a factory only where no property is required`() {
        // given: `Retry()` for `Retry { }`, which with a required property could only throw
        // when
        val processing = process(
            """
            typealias Label = String?
            
            @DataApi
            class Empty
            
            @DataApi
            class Retry(val attempts: Int = 3, val delay: Long?, val label: Label)
            
            @DataApi
            class Named(val name: String, val attempts: Int = 3)
            
            @DataApi
            class Box<T>(val value: T)
            
            @DataApi
            class NullableBox<T>(val value: T?)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        val factories = processing.generated.values
            .flatMap { it.lines() }
            .filter { it.startsWith("fun ") && ".copy(" !in it }
            .sorted()
        assert(
            factories == listOf(
                // a type parameter may be instantiated nullable, but holds no null unassigned
                "fun <T> Box(block: BoxBuilder<T>.() -> Unit): Box<T> =",
                "fun <T> NullableBox(block: NullableBoxBuilder<T>.() -> Unit = {}): NullableBox<T> =",
                "fun Empty(block: EmptyBuilder.() -> Unit = {}): Empty =",
                "fun Named(block: NamedBuilder.() -> Unit): Named =",
                "fun Retry(block: RetryBuilder.() -> Unit = {}): Retry ="
            )
        )
    }

    @Test
    fun `should not default the block of a factory where a call with no arguments is taken`() {
        // given: classes with no required property, whose `Name()` already means something the
        // factory would be ambiguous with, or would silently be called instead of
        // when
        val processing = process(
            """
            @DataApi
            class Single(val attempts: Int = 3)
            
            @DataApi
            class Pair(val attempts: Int = 3, val delay: Long = 100)
            
            class Outer {
            
                @DataApi
                class Single(val attempts: Int = 3)
            
                @DataApi
                class Secondary(val attempts: Int = 3, val delay: Long = 100) {
                    constructor(vararg delays: Long) : this(delays.size, delays.sum())
                }
            
                companion object
            
            }
            
            @DataApi
            class Secondary(val attempts: Int = 3, val delay: Long = 100) {
                constructor(name: String = "default") : this(name.length, 100)
            }
            
            @DataApi
            class Tuned(val attempts: Int = 3, val delay: Long = 100)
            
            fun Tuned(delaySeconds: Int = 2, attempts: Int = 5): Tuned = Tuned {
                this.attempts = attempts
                delay = delaySeconds * 1000L
            }
            
            @DataApi
            class Parsed(val attempts: Int = 3, val delay: Long = 100)
            
            fun Parsed(text: String): Parsed = Parsed { attempts = text.toInt() }
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        val factories = processing.generated.values
            .flatMap { it.lines() }
            .filter { it.startsWith("fun ") && ".copy(" !in it }
            .sorted()
        assert(
            factories == listOf(
                // a secondary constructor answering the call, which builds something else
                "fun Outer.Companion.Secondary(block: OuterSecondaryBuilder.() -> Unit): Outer.Secondary =",
                // the factory of a nested class is never ambiguous with the constructor
                "fun Outer.Companion.Single(block: OuterSingleBuilder.() -> Unit = {}): Outer.Single =",
                "fun Pair(block: PairBuilder.() -> Unit = {}): Pair =",
                // an overload that takes an argument is no rival
                "fun Parsed(block: ParsedBuilder.() -> Unit = {}): Parsed =",
                "fun Secondary(block: SecondaryBuilder.() -> Unit): Secondary =",
                // the constructor leaves one default value unsaid, exactly as the factory would
                "fun Single(block: SingleBuilder.() -> Unit): Single =",
                // a hand-written overload answering the call
                "fun Tuned(block: TunedBuilder.() -> Unit): Tuned ="
            )
        )
    }

    @Test
    fun `should carry an opt-in marker of a property onto the builder property mirroring it`() {
        // given: a property that takes an opt-in to read, and so has to take one to assign
        // when
        val processing = process(
            """
            @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
            annotation class ExperimentalAge
            
            @DataApi
            class User(
                val id: String,
                @property:ExperimentalAge val age: Int? = null
            )
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        assert(
            "    var id: String? = null\n\n    @ExperimentalAge\n    var age: Int? = null\n"
                in processing.file
        )
    }

    @Test
    fun `should carry the deprecation of a class and of a property onto what it generates`() {
        // given: an error-level deprecation, which fails a generated file that merely names
        // the class
        // when
        val processing = process(
            """
            @Deprecated("Use \"Account\" for ${'$'}5", ReplaceWith("Account"), DeprecationLevel.ERROR)
            @DataApi
            class Person(
                val name: String,
                @Deprecated("Use name", ReplaceWith("name")) val nick: String? = null
            )
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        val file = processing.file
        assert(file.startsWith("@file:Suppress(\"DEPRECATION\", \"DEPRECATION_ERROR\")\n\npackage sample\n"))
        // on the builder, the factory and `copy`, with no replacement: none of them is the class
        assert(
            file.lines().count {
                it == "@Deprecated(\"Use \\\"Account\\\" for \\${'$'}5\", level = DeprecationLevel.ERROR)"
            } == 3
        )
        assert("    @Deprecated(\"Use name\", ReplaceWith(\"name\"))\n    var nick: String? = null\n" in file)
    }

    @Test
    fun `should suppress the deprecation of a property type in the generated file`() {
        // when
        val processing = process(
            """
            @Deprecated("Use String")
            class LegacyName(val value: String)
            
            @DataApi
            class Person(val names: List<LegacyName>)
            """.trimIndent()
        )

        // then
        assert(processing.succeeded)
        val file = processing.file
        assert(file.startsWith("@file:Suppress(\"DEPRECATION\", \"DEPRECATION_ERROR\")\n"))
        assert("@Deprecated" !in file.substringAfter("\n"))
    }

}
