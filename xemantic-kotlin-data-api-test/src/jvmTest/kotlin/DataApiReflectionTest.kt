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

package com.xemantic.kotlin.data.api.test

import com.xemantic.kotlin.data.api.DataApiDsl
import com.xemantic.kotlin.test.assert
import java.lang.reflect.Modifier
import kotlin.reflect.KVisibility
import kotlin.reflect.full.declaredMemberProperties
import kotlin.reflect.full.primaryConstructor
import kotlin.test.Test

/**
 * The half of the `@DataApi` toolchain that leaves no trace in Kotlin source, asserted through
 * reflection and therefore only runnable on targets that ship `kotlin-reflect` (the JVM): the
 * constructors the compiler plugin lowers, and the shape of the builders it completes.
 *
 * Constructors are lowered to `internal` rather than `private`, and read back through
 * `KVisibility` — the Kotlin metadata — precisely because that is where the boundary is. The JVM
 * emits an internal constructor as `ACC_PUBLIC`, a constructor being unable to carry the name
 * mangling an internal function does, so a Java caller can still reach it positionally; a Kotlin
 * consumer in another module cannot, which is what the annotation is for. `private` is not on
 * offer: the JVM synthesizes the accessor reaching a private constructor only for a caller in the
 * *same file*, and a generated builder is a file of its own.
 */
class DataApiReflectionTest {

    @Test
    fun `should lower the primary constructor to internal`() {
        // then
        assert(Person::class.primaryConstructor!!.visibility == KVisibility.INTERNAL)
    }

    @Test
    fun `should lower a secondary constructor to internal as well`() {
        // given: a public secondary constructor would be a construction path bypassing the
        // builder's required-property validation
        val constructors = Session::class.constructors

        // then
        assert(constructors.size == 2)
        assert(constructors.all { it.visibility == KVisibility.INTERNAL })
    }

    @Test
    fun `should keep a non-public property non-public in the generated builder`() {
        // given
        val properties = CredentialsBuilder::class.declaredMemberProperties
            .associate { it.name to it.visibility }

        // then: the builder must not re-expose, as publicly settable, what the author hid
        assert(properties["user"] == KVisibility.PUBLIC)
        assert(properties["token"] == KVisibility.INTERNAL)
        assert(properties["salt"] == KVisibility.PRIVATE)
    }

    @Test
    fun `should mark the generated builder as a DSL scope`() {
        // given: the marker is what stops a nested DSL block from resolving an unknown assignment
        // against the enclosing builder
        val markers = AddressBuilder::class.annotations.map { it.annotationClass }

        // then
        assert(DataApiDsl::class in markers)
    }

    @Test
    fun `should keep the assignment tracking of defaulted properties private to the builder`() {
        // given: the flags letting build() tell "unset" from "assigned null" are declared by the
        // compiler plugin in the backend only — no source and no Kotlin metadata mentions them —
        // so it is the class file that has to be asked
        val flags = ServerBuilder::class.java.declaredFields
            .filter { it.name.endsWith($$"$isAssigned") }

        // then: one per defaulted property — `host`, the only one without a default, has none
        assert(flags.map { it.name }.toSet() == setOf(
            $$"port$isAssigned",
            $$"protocol$isAssigned",
            $$"url$isAssigned",
            $$"comment$isAssigned"
        ))
        assert(flags.all { Modifier.isPrivate(it.modifiers) })
    }

}
