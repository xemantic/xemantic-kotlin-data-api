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
    fun `should reject a default value referring to a private top-level declaration`() {
        // when
        val result = compile(
            """
            private val defaultPort = 8080
            
            @DataApi class Config(val host: String, val port: Int = defaultPort)
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a default value referring to a 'private' " +
                    "declaration, but the default of 'port' refers to 'defaultPort' — the " +
                    "builder evaluates the default from a file of its own; make 'defaultPort' " +
                    "internal"
            )
        }
    }

    @Test
    fun `should reject a default value calling a private companion function`() {
        // given: the reference sits inside a larger expression, where it has to be found too
        // when
        val result = compile(
            """
            @DataApi class Session(val user: String, val id: String = "s-" + newId().trim()) {
                companion object {
                    private fun newId(): String = "1"
                }
            }
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a default value referring to a 'private' " +
                    "declaration, but the default of 'id' refers to 'newId' — the builder " +
                    "evaluates the default from a file of its own; make 'newId' internal"
            )
        }
    }

    @Test
    fun `should reject a default value reading a public member of a private companion`() {
        // given: nothing about the member is hidden, and still the builder cannot reach it — the
        // instance of a private companion is held in a private field of the class
        // when
        val result = compile(
            """
            @DataApi class Config(val timeout: Int = DEFAULT_TIMEOUT) {
                private companion object {
                    val DEFAULT_TIMEOUT = 30
                }
            }
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a default value referring to a 'private' " +
                    "declaration, but the default of 'timeout' refers to the companion object " +
                    "of 'Config' — the builder evaluates the default from a file of its own; " +
                    "make the companion object of 'Config' internal"
            )
        }
    }

    @Test
    fun `should reject a default value naming a private companion itself`() {
        // given: the companion's instance is read whether the class stands in for it or it
        // is spelled out, by the name every companion has or by one of its own
        // when
        val result = compile(
            """
            @DataApi class Config(val timeout: Int = Config.Companion.DEFAULT) {
                private companion object {
                    val DEFAULT = 30
                }
            }
            
            @DataApi class Pool(val size: Int = Defaults.SIZE) {
                private companion object Defaults {
                    val SIZE = 4
                }
            }
            """.trimIndent()
        )

        // then
        result should {
            have(
                errors == listOf(
                    "'@DataApi' does not support a default value referring to a 'private' " +
                        "declaration, but the default of 'timeout' refers to the companion " +
                        "object of 'Config' — the builder evaluates the default from a file " +
                        "of its own; make the companion object of 'Config' internal",
                    "'@DataApi' does not support a default value referring to a 'private' " +
                        "declaration, but the default of 'size' refers to the companion " +
                        "object of 'Pool' — the builder evaluates the default from a file " +
                        "of its own; make the companion object of 'Pool' internal"
                )
            )
        }
    }

    @Test
    fun `should reject a default value reading a JvmField through a private receiver`() {
        // given: a `@JvmField` needs no accessor, and the instance it is read from is still
        // one the builder has to get hold of
        // when
        val result = compile(
            """
            class Box {
                @JvmField val value = 1
            }
            
            private fun box() = Box()
            
            @DataApi class Config(val size: Int = box().value)
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a default value referring to a 'private' " +
                    "declaration, but the default of 'size' refers to 'box' — the builder " +
                    "evaluates the default from a file of its own; make 'box' internal"
            )
        }
    }

    @Test
    fun `should reject a default value referring to a member of a private companion`() {
        // given: a reference is bound to the companion's instance, whatever it refers to — a
        // constant is not inlined into it, and a `@JvmField` is not read as the static field
        // when
        val result = compile(
            """
            @DataApi class Config(val limit: () -> Int = ::LIMIT) {
                private companion object {
                    const val LIMIT = 7
                }
            }
            
            @DataApi class Pool(val size: () -> Int = Companion::SIZE) {
                private companion object {
                    @JvmField val SIZE = 4
                }
            }
            """.trimIndent()
        )

        // then
        result should {
            have(
                errors == listOf(
                    "'@DataApi' does not support a default value referring to a 'private' " +
                        "declaration, but the default of 'limit' refers to the companion " +
                        "object of 'Config' — the builder evaluates the default from a file " +
                        "of its own; make the companion object of 'Config' internal",
                    "'@DataApi' does not support a default value referring to a 'private' " +
                        "declaration, but the default of 'size' refers to the companion " +
                        "object of 'Pool' — the builder evaluates the default from a file " +
                        "of its own; make the companion object of 'Pool' internal"
                )
            )
        }
    }

    @Test
    fun `should reject a default value reading a constant through a private receiver`() {
        // given: the constant is inlined, and the receiver it is read from is evaluated all
        // the same, being more than a name
        // when
        val result = compile(
            """
            object Defaults {
                const val SIZE = 4
            }
            
            private fun defaults() = Defaults
            
            @DataApi class Config(val size: Int = defaults().SIZE)
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a default value referring to a 'private' " +
                    "declaration, but the default of 'size' refers to 'defaults' — the builder " +
                    "evaluates the default from a file of its own; make 'defaults' internal"
            )
        }
    }

    @Test
    fun `should reject a default value assigning a property with a private setter`() {
        // given: the property is public and so is reading it, which leaves the setter the
        // only thing out of reach
        // when
        val result = compile(
            """
            @DataApi class Ticket(val id: Int = run { next += 1; next }) {
                companion object {
                    var next = 0
                        private set
                }
            }
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a default value referring to a 'private' " +
                    "declaration, but the default of 'id' refers to the setter of 'next' — the " +
                    "builder evaluates the default from a file of its own; make the setter of " +
                    "'next' internal"
            )
        }
    }

    @Test
    fun `should reject a default value referring to a property with a private setter`() {
        // given: where the property is declared the reference is a mutable one, and the
        // class it compiles into calls the setter
        // when
        val result = compile(
            """
            import kotlin.reflect.KProperty0
            
            @DataApi class Ticket(val next: KProperty0<Int> = ::counter) {
                companion object {
                    var counter = 0
                        private set
                }
            }
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a default value referring to a 'private' " +
                    "declaration, but the default of 'next' refers to the setter of " +
                    "'counter' — the builder evaluates the default from a file of its own; " +
                    "make the setter of 'counter' internal"
            )
        }
    }

    @Test
    fun `should reject a default value calling a protected member of a class of another package`() {
        // given: of `protected` the builder, no subclass, has the package half alone
        // when
        val result = compile(
            "@DataApi class Leaf(val a: Int = defaultA()) : base.KotlinBase()",
            others = listOf(
                SourceFile.kotlin(
                    "base/KotlinBase.kt",
                    """
                    package base
                    
                    open class KotlinBase {
                        companion object {
                            @JvmStatic protected fun defaultA(): Int = 1
                        }
                    }
                    """.trimIndent()
                )
            )
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a default value referring to a " +
                    "'protected' declaration, but the default of 'a' refers to 'defaultA' — " +
                    "the builder evaluates the default from a file of its own; make " +
                    "'defaultA' internal"
            )
        }
    }

    @Test
    fun `should name the class of a private constructor a default value calls`() {
        // given: a constructor has no name of its own to be told apart by
        // when
        val result = compile(
            """
            class Outer private constructor() {
                @DataApi class Inner(val outer: Outer = Outer())
                companion object
            }
            """.trimIndent()
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a default value referring to a 'private' " +
                    "declaration, but the default of 'outer' refers to the constructor of " +
                    "'Outer' — the builder evaluates the default from a file of its own; make " +
                    "the constructor of 'Outer' internal"
            )
        }
    }

    @Test
    fun `should reject a default value calling a protected member of a Java class of another package`() {
        // given: Java's `protected` is a visibility of its own, reaching the package as well,
        // of which the builder — no subclass — has nothing in another package
        // when
        val result = compile(
            "@DataApi class Leaf(val a: Int = defaultA()) : base.JavaBase()",
            others = listOf(javaBase(equalsModifier = ""))
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a default value referring to a " +
                    "'protected' declaration, but the default of 'a' refers to 'defaultA' — " +
                    "the builder evaluates the default from a file of its own; make " +
                    "'defaultA' public"
            )
        }
    }

    @Test
    fun `should reject a default value calling a protected member of a generic class of another package`() {
        // given: a generic superclass hands its members out as substituted copies, which are
        // filed under the class inheriting them — and under its package, the builder's own
        // when
        val result = compile(
            """
            @DataApi class Leaf(
                val parent: Leaf? = null,
                val item: Int? = parent?.current()
            ) : base.GenericBase<Int>()
            """.trimIndent(),
            others = listOf(
                SourceFile.kotlin(
                    "GenericBase.kt",
                    """
                    package base
                    
                    open class GenericBase<T> {
                        protected fun current(): T? = null
                    }
                    """.trimIndent()
                )
            )
        )

        // then
        result should {
            have(
                error == "'@DataApi' does not support a default value referring to a " +
                    "'protected' declaration, but the default of 'item' refers to 'current' — " +
                    "the builder evaluates the default from a file of its own; make " +
                    "'current' internal"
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
