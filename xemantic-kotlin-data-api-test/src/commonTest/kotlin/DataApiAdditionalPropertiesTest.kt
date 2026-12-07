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

import com.xemantic.kotlin.test.assert
import com.xemantic.kotlin.test.have
import com.xemantic.kotlin.test.should
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test

/**
 * The serializer of `xemantic-kotlin-data-api-json` wrapped around `@DataApi` classes: the bag of
 * additional properties is a property like any other to the builder, and to `equals` and `copy`.
 */
class DataApiAdditionalPropertiesTest {

    @Test
    fun `should encode additional properties assigned in the builder`() {
        // given
        val message = Message {
            id = "msg_1"
            text = "Hello"
            additionalProperties = mapOf("priority" to JsonPrimitive("high"))
        }

        // when
        val json = Json.encodeToString(message)

        // then
        assert(json == """{"id":"msg_1","text":"Hello","priority":"high"}""")
    }

    @Test
    fun `should decode properties the class does not declare and write them back`() {
        // given
        val json = """{"id":"msg_1","text":"Hello","priority":"high"}"""

        // when
        val message = Json.decodeFromString<Message>(json)

        // then
        message should {
            have(id == "msg_1")
            have(text == "Hello")
            have(additionalProperties == mapOf("priority" to JsonPrimitive("high")))
        }
        assert(Json.encodeToString(message) == json)
    }

    @Test
    fun `should tell instances apart by their additional properties`() {
        // given
        val plain = Json.decodeFromString<Message>("""{"id":"msg_1","text":"Hello"}""")
        val urgent = Json.decodeFromString<Message>(
            """{"id":"msg_1","text":"Hello","priority":"high"}"""
        )

        // then
        assert(plain != urgent)
        assert(plain == Message { id = "msg_1"; text = "Hello" })
    }

    @Test
    fun `should carry additional properties over to a copy`() {
        // given
        val message = Json.decodeFromString<Message>(
            """{"id":"msg_1","text":"Hello","priority":"high"}"""
        )

        // when
        val edited = message.copy { text = "Bye" }

        // then
        assert(Json.encodeToString(edited) == """{"id":"msg_1","text":"Bye","priority":"high"}""")
    }

    @Test
    fun `should round-trip a polymorphic leaf with additional properties`() {
        // given
        val json = """{"type":"text","text":"Hello","citations":[]}"""

        // when
        val content = Json.decodeFromString<Content>(json)

        // then: the discriminator is no additional property
        assert(
            content == TextContent {
                text = "Hello"
                additionalProperties = mapOf("citations" to Json.parseToJsonElement("[]"))
            }
        )
        assert(Json.encodeToString(content) == json)
    }

}
