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

package com.xemantic.kotlin.data.api.test.kdoc

import com.xemantic.kotlin.test.assert
import com.xemantic.kotlin.test.have
import com.xemantic.kotlin.test.should
import kotlin.test.Test

/** The `data` class counterpart of [Person] — the behavior the toolchain has to reproduce. */
private data class ReferencePerson(val name: String, val age: Int?)

/** The `data` class counterpart of [Blob]. */
private data class ReferenceBlob(
    @Suppress("ArrayInDataClass")
    val data: ByteArray
)

/**
 * `equals`, `hashCode` and `toString`.
 *
 * These three are the compiler plugin's — they are members of the annotated class, which a symbol
 * processor cannot add to it — while everything else comes from generated source.
 *
 * Asserted as *parity with an equivalent `data` class* rather than against literals: a `Double`
 * renders without its fractional part on Kotlin/JS, and an array member hashes by content on
 * JVM/Native while the JS backend maps it to identity, so a literal expectation would pass on some
 * backends and fail on others for reasons that have nothing to do with this plugin.
 */
class DataApiDataMembersTest {

    @Test
    fun `should be equal to an instance built from the same properties`() {
        // given
        val ada = Person { name = "Ada"; age = 36 }
        val same = Person { name = "Ada"; age = 36 }
        val other = Person { name = "Grace"; age = 45 }

        // then
        assert(ada == same)
        assert(ada != other)
        assert(ada != Any())
    }

    @Test
    fun `should hash the way an equivalent data class does`() {
        // given
        val person = Person { name = "Ada"; age = 36 }
        val reference = ReferencePerson(name = "Ada", age = 36)

        // then
        assert(person.hashCode() == reference.hashCode())
    }

    @Test
    fun `should render the way an equivalent data class does`() {
        // given
        val person = Person { name = "Ada"; age = 36 }
        val reference = ReferencePerson(name = "Ada", age = 36)

        // then
        assert(person.toString() == reference.toString().replace("ReferencePerson", "Person"))
    }

    @Test
    fun `should treat an array property the way a data class does`() {
        // given
        val bytes = byteArrayOf(1, 2, 3)
        val blob = Blob { data = bytes }
        val reference = ReferenceBlob(data = bytes)

        // then
        blob should {
            have(hashCode() == reference.hashCode())
            have(toString() == reference.toString().replace("ReferenceBlob", "Blob"))
        }
    }

    @Test
    fun `should leave a user-declared toString in place`() {
        // given
        val tag = Tag { name = "kotlin" }

        // then
        // a clashing generated `toString` would not be a diagnostic but a platform declaration
        // clash, so the generator has to step aside for the one the author wrote
        tag should {
            have(toString() == "#kotlin")
            have(hashCode() == Tag { name = "kotlin" }.hashCode())
            have(this == Tag { name = "kotlin" })
        }
    }

    @Test
    fun `should stay equal after a copy that changes nothing`() {
        // given
        val person = Person { name = "Ada"; age = 36 }

        // when
        val copy = person.copy { }

        // then
        assert(person == copy)
    }

}
