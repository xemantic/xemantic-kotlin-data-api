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

}
