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


@file:OptIn(ExperimentalSerializationApi::class)

package com.xemantic.kotlin.data.api.json

import com.xemantic.kotlin.test.assert
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertFailsWith

@Serializable(with = PersonSerializer::class)
@KeepGeneratedSerializer
data class Person(
    val name: String,
    @SerialName("full_age")
    val age: Int? = null,
    @JsonNames("mail")
    val email: String? = null,
    val additionalProperties: Map<String, JsonElement?>? = null
)

object PersonSerializer : AdditionalPropertiesSerializer<Person>(Person.generatedSerializer())

@Serializable
sealed interface Event {
    val at: Long
}

@Serializable(with = CreatedSerializer::class)
@KeepGeneratedSerializer
@SerialName("created")
data class Created(
    override val at: Long,
    val what: String,
    val additionalProperties: Map<String, JsonElement?>? = null
) : Event

object CreatedSerializer : AdditionalPropertiesSerializer<Created>(Created.generatedSerializer())

/** A leaf with no bag, next to one that has it. */
@Serializable
@SerialName("deleted")
data class Deleted(
    override val at: Long
) : Event

@Serializable
@JsonClassDiscriminator("kind")
sealed interface Block

@Serializable(with = TextSerializer::class)
@KeepGeneratedSerializer
@SerialName("text")
data class Text(
    val text: String,
    val additionalProperties: Map<String, JsonElement?>? = null
) : Block

object TextSerializer : AdditionalPropertiesSerializer<Text>(Text.generatedSerializer())

/** The bag under a name of its own, and nested bag classes, one of them polymorphic. */
@Serializable(with = EnvelopeSerializer::class)
@KeepGeneratedSerializer
data class Envelope(
    val event: Event,
    val sender: Person,
    val extras: Map<String, JsonElement?>? = null
)

object EnvelopeSerializer : AdditionalPropertiesSerializer<Envelope>(
    serializer = Envelope.generatedSerializer(),
    property = "extras"
)

@Serializable(with = CamelSerializer::class)
@KeepGeneratedSerializer
data class Camel(
    val humpCount: Int,
    val additionalProperties: Map<String, JsonElement?>? = null
)

object CamelSerializer : AdditionalPropertiesSerializer<Camel>(Camel.generatedSerializer())

class AdditionalPropertiesSerializerTest {

    // a plain class

    @Test
    fun `should decode unknown properties into the bag`() {
        // when
        val person = Json.decodeFromString<Person>(
            """{"name":"Alice","full_age":30,"nickname":"Al","tags":["a","b"]}"""
        )

        // then
        assert(
            person == Person(
                name = "Alice",
                age = 30,
                additionalProperties = mapOf(
                    "nickname" to JsonPrimitive("Al"),
                    "tags" to Json.parseToJsonElement("""["a","b"]""")
                )
            )
        )
    }

    @Test
    fun `should encode the bag as properties of the object itself`() {
        // given
        val person = Person(
            name = "Alice",
            additionalProperties = mapOf("nickname" to JsonPrimitive("Al"))
        )

        // when
        val json = Json.encodeToString(person)

        // then
        assert(json == """{"name":"Alice","nickname":"Al"}""")
    }

    @Test
    fun `should leave the bag null when every property is declared`() {
        // given
        val json = """{"name":"Alice","full_age":30}"""

        // when
        val person = Json.decodeFromString<Person>(json)

        // then
        assert(person == Person(name = "Alice", age = 30))
        assert(Json.encodeToString(person) == json)
    }

    @Test
    fun `should not encode an absent bag even when defaults are encoded`() {
        // given
        val json = Json { encodeDefaults = true }

        // when
        val encoded = json.encodeToString(Person(name = "Alice"))

        // then
        assert(encoded == """{"name":"Alice","full_age":null,"email":null}""")
    }

    @Test
    fun `should keep a null among unknown properties`() {
        // given
        val json = """{"name":"Alice","nickname":null}"""

        // when
        val person = Json.decodeFromString<Person>(json)

        // then
        assert(person.additionalProperties == mapOf("nickname" to null))
        assert(Json.encodeToString(person) == json)
    }

    @Test
    fun `should take an alternative name of a declared property for the property`() {
        // when
        val person = Json.decodeFromString<Person>("""{"name":"Alice","mail":"a@example.com"}""")

        // then
        assert(person == Person(name = "Alice", email = "a@example.com"))
    }

    @Test
    fun `should treat a property named like the bag as any unknown property`() {
        // given
        val json = """{"name":"Alice","additionalProperties":{"a":1}}"""

        // when
        val person = Json.decodeFromString<Person>(json)

        // then
        assert(
            person.additionalProperties == mapOf(
                "additionalProperties" to Json.parseToJsonElement("""{"a":1}""")
            )
        )
        assert(Json.encodeToString(person) == json)
    }

    @Test
    fun `should refuse to encode a bag entry named like a declared property`() {
        // given
        val person = Person(
            name = "Alice",
            additionalProperties = mapOf("full_age" to JsonPrimitive(30))
        )

        // then
        val failure = assertFailsWith<SerializationException> {
            // when
            Json.encodeToString(person)
        }
        assert(
            failure.message == "Additional property 'full_age' of " +
                "'com.xemantic.kotlin.data.api.json.Person' is named like a declared property"
        )
    }

    @Test
    fun `should follow the naming strategy of the format`() {
        // given
        val json = Json { namingStrategy = JsonNamingStrategy.SnakeCase }
        val encoded = """{"hump_count":2,"waterLevel":0.5}"""

        // when
        val camel = json.decodeFromString<Camel>(encoded)

        // then
        assert(
            camel == Camel(
                humpCount = 2,
                additionalProperties = mapOf("waterLevel" to JsonPrimitive(0.5))
            )
        )
        assert(json.encodeToString(camel) == encoded)
    }

    @Test
    fun `should work with a JSON tree as well as with a string`() {
        // given
        val tree = buildJsonObject {
            put("name", "Alice")
            put("nickname", "Al")
        }

        // when
        val person = Json.decodeFromJsonElement(Person.serializer(), tree)

        // then
        assert(person.additionalProperties == mapOf("nickname" to JsonPrimitive("Al")))
        assert(Json.encodeToJsonElement(Person.serializer(), person) == tree)
    }

    // a leaf of a sealed hierarchy

    @Test
    fun `should encode a sealed leaf with its discriminator and its bag`() {
        // given
        val event: Event = Created(
            at = 1,
            what = "thing",
            additionalProperties = mapOf("by" to JsonPrimitive("Bob"))
        )

        // when
        val json = Json.encodeToString(event)

        // then
        assert(json == """{"type":"created","at":1,"what":"thing","by":"Bob"}""")
    }

    @Test
    fun `should decode a sealed leaf without taking the discriminator for an unknown property`() {
        // when
        val event = Json.decodeFromString<Event>(
            """{"type":"created","at":1,"what":"thing","by":"Bob"}"""
        )

        // then
        assert(
            event == Created(
                at = 1,
                what = "thing",
                additionalProperties = mapOf("by" to JsonPrimitive("Bob"))
            )
        )
    }

    @Test
    fun `should decode a sealed leaf with no unknown properties into a null bag`() {
        // when
        val event = Json.decodeFromString<Event>("""{"type":"created","at":1,"what":"thing"}""")

        // then
        assert(event == Created(at = 1, what = "thing"))
    }

    @Test
    fun `should decode a sealed leaf whose discriminator is not the first property`() {
        // given: the streaming decoder takes another path when the discriminator does not lead
        val json = """{"at":1,"by":"Bob","type":"created","what":"thing"}"""

        // when
        val event = Json.decodeFromString<Event>(json)

        // then
        assert(
            event == Created(
                at = 1,
                what = "thing",
                additionalProperties = mapOf("by" to JsonPrimitive("Bob"))
            )
        )
    }

    @Test
    fun `should round-trip a list of sealed leaves with and without a bag`() {
        // given
        val json = """[{"type":"deleted","at":1},{"type":"created","at":2,"what":"thing","by":"Bob"}]"""

        // when
        val events = Json.decodeFromString<List<Event>>(json)

        // then
        assert(
            events == listOf(
                Deleted(at = 1),
                Created(
                    at = 2,
                    what = "thing",
                    additionalProperties = mapOf("by" to JsonPrimitive("Bob"))
                )
            )
        )
        assert(Json.encodeToString(events) == json)
    }

    @Test
    fun `should round-trip a sealed leaf through a JSON tree`() {
        // given
        val tree = Json.parseToJsonElement("""{"type":"created","at":1,"what":"thing","by":"Bob"}""")

        // when
        val event = Json.decodeFromJsonElement<Event>(tree)

        // then
        assert(
            event == Created(
                at = 1,
                what = "thing",
                additionalProperties = mapOf("by" to JsonPrimitive("Bob"))
            )
        )
        assert(Json.encodeToJsonElement(event) == tree)
    }

    @Test
    fun `should follow the discriminator the sealed base declares`() {
        // given
        val json = """{"kind":"text","text":"Hello","citations":[]}"""

        // when
        val block = Json.decodeFromString<Block>(json)

        // then
        assert(
            block == Text(
                text = "Hello",
                additionalProperties = mapOf("citations" to Json.parseToJsonElement("[]"))
            )
        )
        assert(Json.encodeToString(block) == json)
    }

    @Test
    fun `should follow the discriminator the format is configured with`() {
        // given
        val format = Json { classDiscriminator = "#class" }
        val json = """{"#class":"created","at":1,"what":"thing","type":"other"}"""

        // when
        val event = format.decodeFromString<Event>(json)

        // then: `type` is no discriminator here, and unknown like any other
        assert(
            event == Created(
                at = 1,
                what = "thing",
                additionalProperties = mapOf("type" to JsonPrimitive("other"))
            )
        )
        assert(format.encodeToString(event) == json)
    }

    @Test
    fun `should not encode the discriminator twice when the bag holds it`() {
        // given: a bag put together by hand, out of an object decoded as a JSON tree
        val event: Event = Created(
            at = 1,
            what = "thing",
            additionalProperties = mapOf(
                "type" to JsonPrimitive("created"),
                "by" to JsonPrimitive("Bob")
            )
        )

        // when
        val json = Json.encodeToString(event)

        // then
        assert(json == """{"type":"created","at":1,"what":"thing","by":"Bob"}""")
    }

    @Test
    fun `should decode a sealed leaf on its own`() {
        // given: what an API returns from an endpoint with a single type of response
        val json = """{"type":"created","at":1,"what":"thing","by":"Bob"}"""

        // when
        val created = Json.decodeFromString<Created>(json)

        // then
        assert(
            created == Created(
                at = 1,
                what = "thing",
                additionalProperties = mapOf("by" to JsonPrimitive("Bob"))
            )
        )
    }

    // nesting

    @Test
    fun `should round-trip bags at every level of nesting`() {
        // given
        val json = """{"event":{"type":"created","at":1,"what":"thing","by":"Bob"},""" +
            """"sender":{"name":"Alice","nickname":"Al"},"priority":"high"}"""

        // when
        val envelope = Json.decodeFromString<Envelope>(json)

        // then
        assert(
            envelope == Envelope(
                event = Created(
                    at = 1,
                    what = "thing",
                    additionalProperties = mapOf("by" to JsonPrimitive("Bob"))
                ),
                sender = Person(
                    name = "Alice",
                    additionalProperties = mapOf("nickname" to JsonPrimitive("Al"))
                ),
                extras = mapOf("priority" to JsonPrimitive("high"))
            )
        )
        assert(Json.encodeToString(envelope) == json)
    }

}
