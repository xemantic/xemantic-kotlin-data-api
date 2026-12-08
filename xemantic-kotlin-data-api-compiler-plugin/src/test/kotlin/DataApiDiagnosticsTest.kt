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
import com.xemantic.kotlin.test.have
import com.xemantic.kotlin.test.should
import kotlin.test.Test

/**
 * Every class shape `@DataApi` refuses, and the diagnostic it refuses each one with.
 *
 * Each of these would otherwise be a compiler crash, broken bytecode or a class no caller could
 * construct, so the diagnostic is the feature. The assertions are on the *whole* error list, not on
 * "contains", because reporting exactly one error is half of what is being tested: the shape rules
 * have three consumers — the checker, the declaration generator and the status transformer — and a
 * class that any two of them disagree about reports its violation buried under unresolved references
 * and inaccessible constructors.
 */
class DataApiDiagnosticsTest {

    @Test
    fun `should reject a non-class declaration`() {
        // when
        val result = compile("@DataApi interface Shape")

        // then
        result should {
            have(
                error == "'@DataApi' is applicable only to a class, " +
                    "but 'Shape' is declared as 'interface'"
            )
        }
    }

    @Test
    fun `should reject an inner class`() {
        // when
        val result = compile(
            """
            class Outer {
                @DataApi inner class Inner(val a: String)
            }
            """.trimIndent()
        )

        // then
        result should {
            have(error == "'@DataApi' is not applicable to an inner class")
        }
    }

    @Test
    fun `should reject a local class`() {
        // when
        val result = compile(
            """
            fun declare() {
                @DataApi class Local(val a: String)
            }
            """.trimIndent()
        )

        // then
        result should {
            have(error == "'@DataApi' is not applicable to a local class")
        }
    }

    @Test
    fun `should reject an abstract class`() {
        // when
        val result = compile("@DataApi abstract class Shape(val id: String)")

        // then
        result should {
            have(error == "'@DataApi' is not applicable to an abstract class")
        }
    }

    @Test
    fun `should reject a sealed class`() {
        // when
        val result = compile("@DataApi sealed class Shape(val id: String)")

        // then
        result should {
            have(error == "'@DataApi' is not applicable to a sealed class")
        }
    }

    @Test
    fun `should reject an open class without reporting its subclasses too`() {
        // given: a rejected class keeps its constructors as declared — privatizing a class that has
        // no generated builder to be constructed through would report an inaccessible constructor at
        // every call site and subclass, on top of the one diagnostic explaining what is wrong
        // when
        val result = compile(
            """
            @DataApi open class Shape(val id: String)
            class Circle : Shape("c")
            val direct = Shape("s")
            """.trimIndent()
        )

        // then
        result should {
            have(error == "'@DataApi' is not applicable to an open class")
        }
    }

    @Test
    fun `should reject a data class`() {
        // given: both generators produce `equals`/`hashCode`/`toString` and a `copy`, and left to
        // collide they crash Fir2Ir rather than report anything
        // when
        val result = compile("@DataApi data class Money(val cents: Long)")

        // then
        result should {
            have(
                error == "'@DataApi' is not applicable to a 'data' class — it generates 'equals', " +
                    "'hashCode', 'toString' and 'copy' itself; drop the 'data' modifier"
            )
        }
    }

    @Test
    fun `should reject a value class`() {
        // when
        val result = compile("@JvmInline @DataApi value class Cents(val value: Long)")

        // then
        result should {
            have(
                error == "'@DataApi' is not applicable to a 'value' class — it generates 'equals', " +
                    "'hashCode' and 'toString' itself, which a 'value' class generates too"
            )
        }
    }

    @Test
    fun `should reject a variant type parameter`() {
        // given: `var value: T?` in the builder is an `in` position
        // when
        val result = compile("@DataApi class Box<out T>(val value: T)")

        // then
        result should {
            have(
                error == "'@DataApi' does not support a type parameter with declaration-site " +
                    "variance, but 'T' is declared 'out'"
            )
        }
    }

    @Test
    fun `should reject a class without a primary constructor`() {
        // when
        val result = compile(
            """
            @DataApi class Person {
                constructor(name: String)
            }
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' requires a primary constructor, " +
                    "which 'Person' does not declare"
            )
        }
    }

    @Test
    fun `should reject a constructor parameter that declares no property`() {
        // when
        val result = compile("@DataApi class Person(name: String)")

        // then
        result should {
            have(
                error == "'@DataApi' requires every primary constructor parameter to declare a " +
                    "property, but 'name' is neither a 'val' nor a 'var'"
            )
        }
    }

    @Test
    fun `should reject a vararg constructor parameter`() {
        // given: a vararg is omissible at the constructor, which the builder cannot express
        // when
        val result = compile("@DataApi class Tags(vararg val names: String)")

        // then
        result should {
            have(
                error == "'@DataApi' does not support a 'vararg' primary constructor parameter, " +
                    "but 'names' is one"
            )
        }
    }

    @Test
    fun `should reject a private property without a default value`() {
        // given: the builder mirrors each property at its declared visibility, so a private one is
        // assignable by nothing — and the constructor is lowered too, leaving no other way in
        // when
        val result = compile("@DataApi class Token(private val secret: String, val issuer: String)")

        // then
        result should {
            have(
                error == "'@DataApi' requires a non-public primary constructor property to have " +
                    "a default value, but 'secret' has none — the builder property mirroring it " +
                    "is not assignable from the DSL, so nothing could ever set it"
            )
        }
    }

    @Test
    fun `should reject a nested class whose enclosing class declares no companion object`() {
        // given: the factory of a nested class goes into the enclosing class's companion, and the
        // plugin never generates that companion — doing so would add a public `Companion` to a class
        // its author never annotated, and collide with any other plugin contributing one
        // when
        val result = compile(
            """
            class Outer {
                @DataApi class Inner(val a: String)
            }
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' generates the factory function of a nested class as an " +
                    "extension of the enclosing class's companion object, but 'Outer' declares " +
                    "none — add a 'companion object' to 'Outer'"
            )
        }
    }

    @Test
    fun `should reject a private primary constructor`() {
        // when
        val result = compile(
            """
            @DataApi class Person private constructor(val name: String)
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' requires a primary constructor its generated builder can " +
                    "call, but the one of 'Person' is declared 'private' — drop the modifier, " +
                    "the constructor is made 'internal' anyway"
            )
        }
    }

    @Test
    fun `should reject a class inheriting a final equals from a Java class`() {
        // when
        val result = compile(
            "@DataApi class Leaf(val a: Int) : base.JavaBase()",
            others = listOf(javaBase(equalsModifier = "final"))
        )

        // then
        result should {
            have(
                error == "'@DataApi' generates 'equals' for 'Leaf', but its superclass " +
                    "'JavaBase' declares 'equals' final"
            )
        }
    }

    @Test
    fun `should leave a final member the class overrides itself to the compiler`() {
        // given: a member the class declares is not generated, so the override is the
        // author's own, and the compiler reports it the way it always does
        // when
        val result = compile(
            """
            abstract class Base {
                final override fun toString(): String = "base"
            }
            
            @DataApi class Leaf(val a: Int) : Base() {
                override fun toString(): String = "leaf"
            }
            """.trimIndent()
        )

        // then
        result should {
            have(error == "'toString' in 'Base' is final and cannot be overridden.")
        }
    }

    @Test
    fun `should reject a class inheriting a final toString`() {
        // when
        val result = compile(
            """
            abstract class Base {
                final override fun toString(): String = "base"
            }
            
            @DataApi class Leaf(val a: Int) : Base()
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' generates 'toString' for 'Leaf', but its superclass " +
                    "'Base' declares 'toString' final"
            )
        }
    }

    @Test
    fun `should reject a class inheriting a final equals from a superclass further up`() {
        // when
        val result = compile(
            """
            abstract class Root {
                final override fun equals(other: Any?): Boolean = this === other
            }
            
            abstract class Base : Root()
            
            @DataApi class Leaf(val a: Int) : Base()
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' generates 'equals' for 'Leaf', but its superclass " +
                    "'Root' declares 'equals' final"
            )
        }
    }

    @Test
    fun `should reject an equals overriding the typed one of an interface`() {
        // given: the generator takes any overridden `equals` for the one of `Any`, and
        // generates none
        // when
        val result = compile(
            """
            interface SameAmount {
                fun equals(other: Money): Boolean
            }
            
            @DataApi
            class Money(val amount: Int) : SameAmount {
                override fun equals(other: Money): Boolean = amount == other.amount
            }
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' leaves 'equals' to a class overriding it, but the " +
                    "'equals' that 'Money' overrides is not the one of 'Any' — the class " +
                    "would keep identity equality next to a generated 'hashCode'; override " +
                    "'equals(other: Any?)' as well"
            )
        }
    }

    @Test
    fun `should reject a primary constructor a single lambda can call`() {
        // given: a type alias, which only a resolved type shows to be a function
        // when
        val result = compile(
            """
            typealias Listener = (String) -> Unit
            
            @DataApi
            class Handler(val retries: Int = 3, val onEvent: Listener)
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a primary constructor that a single " +
                    "lambda can call, but the last property of 'Handler', 'onEvent', is a " +
                    "function and no other property is required — inside its module " +
                    "'Handler { … }' would be ambiguous between that constructor and the " +
                    "generated factory; declare 'onEvent' ahead of another property"
            )
        }
    }

    @Test
    fun `should reject a class the symbol processor generated no builder for`() {
        // when
        val result = compile(
            """
            class Outer {
                @DataApi class Inner(val a: String)
                companion object
            }
            """.trimIndent(),
            requireBuilder = true
        )

        // then
        result should {
            have(
                error == "'@DataApi' generates the builder DSL of 'Inner' with a symbol " +
                    "processor, but there is no 'OuterInnerBuilder' — the processor did not " +
                    "run over the source set declaring 'Inner'; in a multiplatform project it " +
                    "runs over 'commonMain' alone"
            )
        }
    }

    @Test
    fun `should report the violation of every rejected class`() {
        // given: the checker runs per class, so two bad shapes in one file are two diagnostics
        // when
        val result = compile(
            """
            @DataApi abstract class Shape(val id: String)
            @DataApi data class Money(val cents: Long)
            """.trimIndent()
        )

        // then
        assert(result.errors.size == 2)
    }

    @Test
    fun `should reject a secondary constructor a single lambda can call`() {
        // given: every constructor is lowered to internal, not the primary one alone
        // when
        val result = compile(
            """
            @DataApi
            class Task(val name: String, val action: () -> Unit) {
                constructor(action: () -> Unit) : this("default", action)
            }
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a constructor that a single lambda can " +
                    "call, but a secondary constructor of 'Task' takes a function as its last " +
                    "parameter, 'action', and requires no other — inside its module " +
                    "'Task { … }' would be ambiguous between that constructor and the " +
                    "generated factory"
            )
        }
    }

}

private fun javaBase(equalsModifier: String) = SourceFile.java(
    "base/JavaBase.java",
    """
    package base;
    
    public class JavaBase {
        protected static int defaultA() { return 1; }
        @Override public $equalsModifier boolean equals(Object other) { return this == other; }
        @Override public int hashCode() { return 1; }
    }
    """.trimIndent()
)
