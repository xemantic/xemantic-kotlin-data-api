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

package com.xemantic.kotlin.data.api.compiler

import com.tschuchort.compiletesting.SourceFile
import com.xemantic.kotlin.test.assert
import kotlin.test.Test

/**
 * The other edge of [DataApiDiagnosticsTest]: shapes that sit close to a rejected one and must stay
 * *accepted*.
 *
 * A shape rule is only as good as its boundary, and every rule here reads a declaration through its
 * unresolved syntax — which is all that is available at the phase the generator runs — so each is one
 * careless widening away from rejecting legitimate code. These are the cases that widening would take
 * with it. `xemantic-kotlin-data-api-test` proves the generated code *works*; these prove the plugin
 * lets it be written in the first place. The snippets declare and never call the DSL, which is
 * the symbol processor's to generate and is not on this classpath.
 */
class DataApiApplicabilityTest {

    @Test
    fun `should accept a private property with a default value`() {
        // given: nothing can assign it through the builder, but the constructor has a value to fall
        // back on, which is what makes it constructible
        // when
        val result = compile(
            """
            @DataApi
            class Token(val user: String, private val salt: String = "pepper")
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept an internal property without a default value`() {
        // given: unlike a private one, an internal property stays assignable from inside the module
        // when
        val result = compile(
            """
            @DataApi class Token(
                val user: String,
                @Suppress("RedundantVisibilityModifier")
                internal val secret: String
            )
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a typed equals overload alongside the generated one`() {
        // given: `fun equals(other: Money)` overloads rather than overrides `Any equals`, so the
        // plugin must still generate the real one rather than mistake this for it
        // when
        val result = compile(
            """
            @DataApi class Money(val cents: Long) {
                @Suppress("CovariantEquals")
                fun equals(other: Money): Boolean = cents == other.cents
            }
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept an equals overriding through a type alias for Any`() {
        // given: the parameter type is not spelled `Any` at all, so only the `override` modifier
        // identifies this as the member the plugin would clash with
        // when
        val result = compile(
            """
            typealias Anything = Any
            
            @DataApi class Money(val cents: Long) {
                override fun equals(other: Anything?): Boolean = other is Money && other.cents == cents
                override fun hashCode(): Int = cents.hashCode()
            }
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept an equals overriding both the typed one of an interface and Any's`() {
        // when
        val result = compile(
            """
            interface SameAmount {
                fun equals(other: Money): Boolean
            }
            
            @DataApi
            class Money(val amount: Int) : SameAmount {
                override fun equals(other: Money): Boolean = amount == other.amount
                override fun equals(other: Any?): Boolean = other is Money && equals(other)
            }
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a function property a lambda alone cannot construct the class with`() {
        // given: a required property ahead of the function, and a property after it
        // when
        val result = compile(
            """
            @DataApi
            class Button(val label: String, val onClick: () -> Unit)
            
            @DataApi
            class Handler(val onEvent: (String) -> Unit, val retries: Int = 3)
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a class nested in a companion object`() {
        // given: a companion cannot have a companion of its own, so the factory extends it directly
        // when
        val result = compile(
            """
            class Outer {
                companion object {
                    @DataApi class Inner(val a: String)
                }
            }
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a class nested in an object`() {
        // when
        val result = compile(
            """
            object Registry {
                @DataApi class Entry(val key: String)
            }
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a class declaring a secondary constructor`() {
        // when
        val result = compile(
            """
            @DataApi class Session(val id: String, val user: String?) {
                constructor() : this("anonymous", null)
            }
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a default value referring to an internal or a private const declaration`() {
        // given: an internal declaration is within reach of the builder's file, and a constant
        // is inlined into the expression before reach is ever a question
        // when
        val result = compile(
            """
            private const val DEFAULT_PORT = 8080
            internal fun defaultHost(): String = "localhost"
            
            @DataApi class Config(val host: String = defaultHost(), val port: Int = DEFAULT_PORT)
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a default value using a lambda parameter and a local`() {
        // given: declarations of the default expression itself are local, not hidden
        // when
        val result = compile(
            """
            @DataApi class Config(
                val ports: List<Int> = listOf(1, 2).map { port -> val base = 8000; base + port }
            )
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a default value declaring an anonymous object with a private member`() {
        // given: the member is declared by the default itself, so the builder gets a copy of it
        // along with the expression referring to it
        // when
        val result = compile(
            """
            @DataApi class Config(
                val order: Comparator<String> = object : Comparator<String> {
                    private val lengths = HashMap<String, Int>()
                    private fun length(text: String) = lengths.getOrPut(text) { text.length }
                    override fun compare(a: String, b: String) = length(a) - length(b)
                }
            )
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a class inheriting open data members`() {
        // when
        val result = compile(
            """
            abstract class Base {
                override fun toString(): String = "base"
                override fun hashCode(): Int = 1
            }
            
            @DataApi class Leaf(val a: Int) : Base()
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a class inheriting a final function merely named like a data member`() {
        // given: a member extension is final unless declared open, and shares the name and the
        // number of value parameters with the member of `Any`, which it does not override
        // when
        val result = compile(
            """
            abstract class Base {
                fun Int.toString(): String = "#" + this
                fun Int.equals(other: Any?): Boolean = false
            }
            
            @DataApi class Leaf(val a: Int) : Base()
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a class inheriting open data members from a Java class`() {
        // given: a Java declaration has no resolved types of its own to be read directly, and
        // spells the parameter of `equals` as the flexible `Any!`
        // when
        val result = compile(
            "@DataApi class Leaf(val a: Int, val b: Int = defaultB()) : JavaBase()",
            others = listOf(
                SourceFile.java(
                    "JavaBase.java",
                    """
                    public class JavaBase {
                        protected static int defaultB() { return 1; }
                        @Override public boolean equals(Object other) { return this == other; }
                        @Override public int hashCode() { return 1; }
                    }
                    """.trimIndent()
                )
            )
        )

        // then
        assert(result.succeeded)
    }

    @Test
    fun `should accept a private secondary constructor a single lambda can call`() {
        // when: a private constructor is not lowered, and stays out of reach of a call site
        val result = compile(
            """
            @DataApi
            class Task(val name: String, val action: () -> Unit) {
                private constructor(action: () -> Unit) : this("default", action)
            }
            """.trimIndent()
        )

        // then
        assert(result.succeeded)
    }

}
