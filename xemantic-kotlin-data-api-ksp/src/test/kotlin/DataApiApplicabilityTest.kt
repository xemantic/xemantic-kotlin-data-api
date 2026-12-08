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

import com.xemantic.kotlin.test.assert
import com.xemantic.kotlin.test.have
import com.xemantic.kotlin.test.should
import kotlin.test.Test

/**
 * What the processor refuses to generate for, and what it says about it.
 *
 * Every case asserts the **whole** error list rather than a fragment of it, because reporting
 * exactly one diagnostic is the property most worth testing: a shape that is rejected and still
 * generated for reports its violation buried under whatever the half-generated builder then fails
 * to resolve. Each snippet is a full compiler run, so a case earns its keep or is not written.
 */
class DataApiApplicabilityTest {

    @Test
    fun `should reject a data class`() {
        // when
        val processing = process(
            """
            @DataApi
            data class Money(val cents: Long)
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' is not applicable to a 'data' class — it generates " +
                "'equals', 'hashCode', 'toString' and 'copy' itself; drop the 'data' modifier"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject a value class`() {
        // when
        val processing = process(
            """
            @DataApi
            @JvmInline
            value class Money(val cents: Long)
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' is not applicable to a 'value' class — it generates " +
                "'equals', 'hashCode' and 'toString' itself, which a 'value' class generates too"
        )
    }

    @Test
    fun `should reject an open class`() {
        // when
        val processing = process(
            """
            @DataApi
            open class Money(val cents: Long)
            """.trimIndent()
        )

        // then
        assert(processing.error == "'@DataApi' is not applicable to an open class")
    }

    @Test
    fun `should reject an interface`() {
        // when
        val processing = process(
            """
            @DataApi
            interface Money
            """.trimIndent()
        )

        // then
        assert(
            processing.error ==
                "'@DataApi' is applicable only to a class, but 'Money' is declared as 'interface'"
        )
    }

    @Test
    fun `should name an enum class the way its source spells it`() {
        // when
        val processing = process(
            """
            @DataApi
            enum class Color { RED }
            """.trimIndent()
        )

        // then
        assert(
            processing.error ==
                "'@DataApi' is applicable only to a class, but 'Color' is declared as 'enum class'"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject a private primary constructor`() {
        // when
        val processing = process(
            """
            @DataApi
            class Person private constructor(val name: String)
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' requires a primary constructor its generated " +
                "builder can call, but the one of 'Person' is declared 'private' — drop the " +
                "modifier, the constructor is made 'internal' anyway"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should accept a protected primary constructor`() {
        // given: the builder is a class of the same package, which is as far as the JVM's
        // `protected` reaches
        // when
        val processing = process(
            """
            @DataApi
            class Token protected constructor(val value: String)
            """.trimIndent()
        )

        // then
        assert(processing.errors.isEmpty())
        assert("TokenBuilder.kt" in processing.generated)
    }

    @Test
    fun `should reject a nested class whose enclosing class declares no companion object`() {
        // when
        val processing = process(
            """
            class Outer {
                @DataApi
                class Inner(val value: String)
            }
            """.trimIndent()
        )

        // then
        // the factory is an extension of the enclosing class's companion object, and a symbol
        // processor cannot add the companion it would extend
        assert(
            processing.error == "'@DataApi' generates the factory function of a nested class " +
                "as an extension of the enclosing class's companion object, but 'Outer' " +
                "declares none — add a 'companion object' to 'Outer'"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject a private class`() {
        // when
        val processing = process(
            """
            @DataApi
            private class Secret(val value: String)
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' is not applicable to a 'private' class — its " +
                "builder is generated into a file of its own, which could not refer to it"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject a class behind an opt-in marker its builder cannot name`() {
        // when
        val processing = process(
            """
            class Outer {
                @RequiresOptIn(level = RequiresOptIn.Level.ERROR)
                private annotation class Hidden
            
                @Hidden
                @DataApi
                class Inner(val value: String)
            
                companion object
            }
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' is not applicable to a class requiring an opt-in " +
                "to 'Hidden', which is out of reach — its builder is generated into a file " +
                "of its own, which could not refer to the marker"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject a local class`() {
        // when
        val processing = process(
            """
            fun enclosing() {
                @DataApi
                class Local(val value: String)
            }
            """.trimIndent()
        )

        // then
        assert(processing.error == "'@DataApi' is not applicable to a local class")
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject a class whose package already declares its builder`() {
        // when
        val processing = process(
            """
            @DataApi
            class Person(val name: String)
            
            class PersonBuilder
            """.trimIndent()
        )

        // then
        assert(
            processing.error ==
                "'@DataApi' generates a 'PersonBuilder' class, but 'sample' already declares one"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject two classes whose builders would share a name`() {
        // given: the nesting path is run together, so both ask for a `PayloadTextBuilder`
        // when
        val processing = process(
            """
            class Payload {
                @DataApi
                class Text(val text: String)
                companion object
            }
            
            @DataApi
            class PayloadText(val text: String)
            """.trimIndent()
        )

        // then
        assert(
            processing.errors == listOf(
                "'@DataApi' generates a 'PayloadTextBuilder' class for 'Payload.Text', but " +
                    "also for 'PayloadText' — rename one of the two",
                "'@DataApi' generates a 'PayloadTextBuilder' class for 'PayloadText', but " +
                    "also for 'Payload.Text' — rename one of the two"
            )
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject a primary constructor a single lambda can call`() {
        // given: a type alias, which names a function without looking like one
        // when
        val processing = process(
            """
            typealias Listener = (String) -> Unit
            
            @DataApi
            class Handler(val retries: Int = 3, val onEvent: Listener)
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' does not support a primary constructor that a " +
                "single lambda can call, but the last property of 'Handler', 'onEvent', is a " +
                "function and no other property is required — inside its module " +
                "'Handler { … }' would be ambiguous between that constructor and the " +
                "generated factory; declare 'onEvent' ahead of another property"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should report a property whose type nothing ever declares`() {
        // when
        val processing = process(
            """
            @DataApi
            class Order(val id: String, val item: Missing)
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' cannot generate the builder of 'Order', the type " +
                "of 'item' not being one it can resolve"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject a class without a primary constructor`() {
        // when
        // a class declaring only a *secondary* constructor; `class Money { }` would not do, an
        // implicit no-arg primary constructor being synthesized for it
        val processing = process(
            """
            @DataApi
            class Money {
                constructor(cents: Long)
            }
            """.trimIndent()
        )

        // then
        assert(
            processing.error ==
                "'@DataApi' requires a primary constructor, which 'Money' does not declare"
        )
    }

    @Test
    fun `should reject a primary constructor parameter declaring no property`() {
        // when
        val processing = process(
            """
            @DataApi
            class Money(cents: Long)
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' requires every primary constructor parameter to " +
                "declare a property, but 'cents' is neither a 'val' nor a 'var'"
        )
    }

    @Test
    fun `should reject a vararg primary constructor parameter`() {
        // when
        val processing = process(
            """
            @DataApi
            class Money(vararg val cents: Long)
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' does not support a 'vararg' primary constructor " +
                "parameter, but 'cents' is one"
        )
    }

    @Test
    fun `should reject a non-public property without a default value`() {
        // when
        val processing = process(
            """
            @DataApi
            class Credentials(val user: String, private val salt: String)
            """.trimIndent()
        )

        // then
        // nothing can assign it — the builder mirrors it privately — so without a default the
        // class would have no way of ever holding a value there
        assert(
            processing.error == "'@DataApi' requires a non-public primary constructor property " +
                "to have a default value, but 'salt' has none — the builder property mirroring " +
                "it is not assignable from the DSL, so nothing could ever set it"
        )
    }

    @Test
    fun `should reject a type parameter with declaration-site variance`() {
        // when
        val processing = process(
            """
            @DataApi
            class Box<out T>(val value: T)
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' does not support a type parameter with " +
                "declaration-site variance, but 'T' is declared 'out'"
        )
    }

    @Test
    fun `should accept a class it can generate for`() {
        // when
        val processing = process(
            """
            @DataApi
            class Person(val name: String, val age: Int?)
            """.trimIndent()
        )

        // then
        processing should {
            have(errors.isEmpty())
            have(generated.keys == setOf("PersonBuilder.kt"))
        }
    }

    @Test
    fun `should reject a class of the root package that already declares its builder`() {
        // when
        val processing = process(
            """
            @DataApi
            class Person(val name: String)
            
            class PersonBuilder
            """.trimIndent(),
            packageName = ""
        )

        // then
        assert(
            processing.error ==
                "'@DataApi' generates a 'PersonBuilder' class, but '' already declares one"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject a secondary constructor a single lambda can call`() {
        // given: every constructor is lowered to internal, not the primary one alone
        // when
        val processing = process(
            """
            @DataApi
            class Task(val name: String, val action: () -> Unit) {
                constructor(action: () -> Unit) : this("default", action)
            }
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' does not support a constructor that a single " +
                "lambda can call, but a secondary constructor of 'Task' takes a function as " +
                "its last parameter, 'action', and requires no other — inside its module " +
                "'Task { … }' would be ambiguous between that constructor and the generated " +
                "factory"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject a property behind an opt-in marker its builder cannot name`() {
        // when
        val processing = process(
            """
            class Outer {
                @RequiresOptIn
                private annotation class Hidden
            
                @DataApi
                class Inner(@property:Hidden val value: String)
            
                companion object
            }
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' is not applicable to a class with a property " +
                "requiring an opt-in to 'Hidden', which is out of reach — its builder is " +
                "generated into a file of its own, which could not refer to the marker"
        )
        assert(processing.generated.isEmpty())
    }

    @Test
    fun `should reject a class deprecated as hidden`() {
        // when
        val processing = process(
            """
            @Deprecated("Gone", level = DeprecationLevel.HIDDEN)
            @DataApi
            class Person(val name: String)
            """.trimIndent()
        )

        // then
        assert(
            processing.error == "'@DataApi' is not applicable to a class deprecated with " +
                "'DeprecationLevel.HIDDEN' — its builder is generated into a file of its " +
                "own, which could not refer to it"
        )
        assert(processing.generated.isEmpty())
    }

}
