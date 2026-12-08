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
import com.xemantic.kotlin.test.be
import com.xemantic.kotlin.test.have
import com.xemantic.kotlin.test.should
import kotlin.test.Test
import kotlin.test.assertFailsWith

/**
 * Exercises the documented samples on every backend: the builders come from generated *source*,
 * and the one body that source cannot express — the constructor call, with each default inlined —
 * comes from the compiler plugin, in the same compilation.
 */
class DataApiKDocSamplesTest {

    @Test
    fun `should build an instance from all properties`() {
        // when
        val person = Person {
            name = "Ada"
            age = 36
        }

        // then
        person should {
            have(name == "Ada")
            have(age == 36)
        }
    }

    @Test
    fun `should allow to omit a nullable property`() {
        // when
        val person = Person { name = "Grace" }

        // then
        person should {
            have(name == "Grace")
            have(age == null)
        }
    }

    @Test
    fun `should fail when missing a required property`() {
        // then
        val exception = assertFailsWith<IllegalArgumentException> {
            // when
            Person { age = 42 }
        }
        exception should {
            have(message == "Cannot build Person: missing required properties [name]")
        }
    }

    @Test
    fun `should apply every declared default when nothing was assigned`() {
        // when
        val server = Server { host = "example.com" }

        // then
        server should {
            have(port == 8080)
            have(protocol == "https")
            have(url == "https://example.com:8080")
            have(comment == null)
        }
    }

    @Test
    fun `should let a default expression see a preceding property that was assigned`() {
        // when
        val server = Server {
            host = "localhost"
            port = 9090
        }

        // then
        assert(server.url == "https://localhost:9090")
    }

    @Test
    fun `should carry an explicitly assigned null into a default expression`() {
        // when
        val server = Server {
            host = "localhost"
            protocol = null
        }

        // then
        // assigning null is not the same as leaving the property alone, which is what the
        // generated assignment flags are for
        server should {
            have(protocol == null)
            have(url == "null://localhost:8080")
        }
    }

    @Test
    fun `should copy an instance carrying over what the block does not change`() {
        // given
        val server = Server {
            host = "example.com"
            comment = "original"
        }

        // when
        val copy = server.copy { host = "other.com" }

        // then
        copy should {
            have(host == "other.com")
            have(port == 8080)
            have(url == "https://example.com:8080")
            have(comment == "original")
        }
    }

    @Test
    fun `should not recompute a derived default when copying`() {
        // given
        val server = Server { host = "example.com" }

        // when
        val copy = server.copy { host = "other.com" }

        // then
        // `copy` carries over the values the instance *holds*, assigning each through the builder's
        // setters — so `url`, which was derived from the original host, stays as it was computed
        // rather than being derived again from the new one
        copy should {
            have(host == "other.com")
            have(url == "https://example.com:8080")
        }
    }

    @Test
    fun `should give a private property its declared default and keep it through a copy`() {
        // given
        val credentials = Credentials { user = "ada" }

        // when
        val copy = credentials.copy { user = "grace" }

        // then
        // the generated builder is a file of its own and cannot read a private property off an
        // instance, so `copy` skips it and the copy takes the default again — indistinguishable
        // here, nothing being able to assign it in the first place
        credentials should { have(saltOrNull() == "pepper") }
        copy should {
            have(user == "grace")
            have(saltOrNull() == "pepper")
        }
    }

    @Test
    fun `should build a generic instance with a bounded and a bare type parameter`() {
        // when
        val response = Response {
            body = 42
            key = "answer"
        }

        // then
        response should {
            have(body == 42)
            have(key == "answer")
            have(status == null)
        }
    }

    @Test
    fun `should hold null in a property typed as a bare type parameter`() {
        // when
        val response = Response<String, Int?> {
            body = null
            key = "empty"
        }

        // then
        // `body` is declared non-null as `V`, and `Response<String, Int?>` legitimately holds null
        // in it — so it counts as missing only when never assigned, never by being null
        assert(response.body == null)
    }

    @Test
    fun `should report a bare type parameter property missing only when never assigned`() {
        // then
        assertFailsWith<IllegalArgumentException> {
            // when
            Response<String, Int> { key = "answer" }
        } should {
            have(message == "Cannot build Response: missing required properties [body]")
        }
    }

    @Test
    fun `should build a nested class through an extension of the enclosing companion`() {
        // when
        val payload: Payload = Payload.Url {
            mediaType = "image/png"
            url = "https://example.com/a.png"
        }

        // then
        payload should {
            be<Payload.Url>()
            have(mediaType == "image/png")
            have(url == "https://example.com/a.png")
            have(title == null)
        }
    }

    @Test
    fun `should copy and compare a nested class`() {
        // given
        val base64 = Payload.Base64 {
            mediaType = "text/plain"
            data = "QWRh"
        }

        // when
        val copy = base64.copy { data = "R3JhY2U=" }

        // then
        copy should {
            have(copy.data == "R3JhY2U=")
            have(copy.mediaType == "text/plain")
            have(copy.copy { data = "QWRh" } == base64)
        }
        assert(base64.toString() == "Base64(mediaType=text/plain, data=QWRh)")
    }

    @Test
    fun `should report the missing properties of a nested class`() {
        // then
        assertFailsWith<IllegalArgumentException> {
            // when
            Payload.Base64 { data = "QWRh" }
        } should {
            have(message == "Cannot build Base64: missing required properties [mediaType]")
        }
    }

    @Test
    fun `should build a class nested in an object`() {
        // when
        val entry = Registry.Entry { key = "answer" }

        // then
        entry should {
            have(key == "answer")
            have(value == null)
        }
    }

    @Test
    fun `should build classes nested in a companion object and two levels deep`() {
        // when
        val item = Catalog.Item { name = "shirt" }
        val variant = Catalog.Item.Variant { size = 42 }
        val sku = Catalog.Sku { code = "A-1" }

        // then
        assert(item.name == "shirt")
        assert(variant.size == 42)
        assert(sku.code == "A-1")
    }

}
