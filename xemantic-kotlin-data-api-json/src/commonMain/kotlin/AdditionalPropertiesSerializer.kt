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


package com.xemantic.kotlin.data.api.json

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Serializes a class with a bag of additional properties — the properties of a JSON object its
 * class does not declare — as if they were properties of the object itself.
 *
 * Decoding, every property the class does not declare is collected into the bag, a property
 * of a type like `Map<String, JsonElement?>?`. Encoding, the entries of the bag are written
 * next to the declared properties. A class then survives, without loss, a round trip of a JSON
 * object carrying more than its author knew of.
 *
 * It wraps the serializer the compiler plugin generates, which a class with a serializer of its own
 * retains when it is annotated with `@KeepGeneratedSerializer`:
 *
 * ```
 * @Serializable(with = MessageSerializer::class)
 * @KeepGeneratedSerializer
 * class Message(
 *     val id: String,
 *     val additionalProperties: Map<String, JsonElement?>? = null
 * )
 *
 * object MessageSerializer : AdditionalPropertiesSerializer<Message>(Message.generatedSerializer())
 * ```
 *
 * The class discriminator of a polymorphic hierarchy is not an additional property: a property
 * named like the discriminator, and holding the serial name of the class, is left out of the bag,
 * also when the class is decoded on its own, with nothing polymorphic about it. Encoding leaves
 * such an entry of the bag out as well: the encoder of the base writes the discriminator, and the
 * object would carry the same key twice.
 *
 * An entry named like the discriminator and holding **anything else** is written like any other,
 * which is right for a class encoded on its own — `type` is a common name for a property — and
 * leaves the object with the key twice when the class is encoded as its base: a serializer is not
 * told which of the two is happening.
 *
 * @param serializer the generated serializer of the class.
 * @param property the serial name of the property holding the bag.
 */
public open class AdditionalPropertiesSerializer<T>(
    private val serializer: KSerializer<T>,
    private val property: String = "additionalProperties"
) : KSerializer<T> {

    override val descriptor: SerialDescriptor get() = serializer.descriptor

    override fun serialize(encoder: Encoder, value: T) {
        val output = encoder as? JsonEncoder ?: throw SerializationException(
            "Additional properties of '${descriptor.serialName}' can be encoded as JSON only"
        )
        val names = Names(output.json)
        val element = output.json.encodeToJsonElement(serializer, value)
        output.encodeJsonElement(
            if (element is JsonObject) names.flatten(element) else element
        )
    }

    override fun deserialize(decoder: Decoder): T {
        val input = decoder as? JsonDecoder ?: throw SerializationException(
            "Additional properties of '${descriptor.serialName}' can be decoded from JSON only"
        )
        val names = Names(input.json)
        val element = input.decodeJsonElement()
        return input.json.decodeFromJsonElement(
            serializer,
            if (element is JsonObject) names.nest(element) else element
        )
    }

    /**
     * The names the properties of the class go by in a given format, which may rename them.
     */
    @OptIn(ExperimentalSerializationApi::class)
    private inner class Names(json: Json) {

        private val names: List<String> = json.configuration.namingStrategy.let { strategy ->
            List(descriptor.elementsCount) { index ->
                val name = descriptor.getElementName(index)
                strategy?.serialNameForJson(descriptor, index, name) ?: name
            }
        }

        private val bagIndex: Int = descriptor.getElementIndex(property).also {
            if (it < 0) throw SerializationException(
                "'${descriptor.serialName}' has no property '$property' to hold additional properties"
            )
        }

        private val bag: String = names[bagIndex]

        private val declared: Set<String> = buildSet {
            names.forEachIndexed { index, name ->
                if (index != bagIndex) {
                    add(name)
                    descriptor.getElementAnnotations(index).forEach {
                        if (it is JsonNames) addAll(it.names)
                    }
                }
            }
        }

        private val discriminator: String = descriptor.annotations.firstNotNullOfOrNull {
            (it as? JsonClassDiscriminator)?.discriminator
        } ?: json.configuration.classDiscriminator

        fun nest(element: JsonObject): JsonObject {
            val additional = element.filter { [name, value] ->
                name !in declared && !(name == discriminator && value.isSerialName())
            }
            return JsonObject(buildMap {
                element.forEach { [name, value] -> if (name in declared) put(name, value) }
                if (additional.isNotEmpty()) put(bag, JsonObject(additional))
            })
        }

        fun flatten(element: JsonObject): JsonObject = JsonObject(buildMap {
            element.forEach { [name, value] -> if (name != bag) put(name, value) }
            (element[bag] as? JsonObject)?.forEach { [name, value] ->
                if (name in declared) throw SerializationException(
                    "Additional property '$name' of '${descriptor.serialName}' is named like a declared property"
                )
                // the discriminator itself, which is the encoder's to write when there is one
                if (name == discriminator && value.isSerialName()) return@forEach
                put(name, value)
            }
        })

        private fun JsonElement.isSerialName() =
            this is JsonPrimitive && isString && content == descriptor.serialName

    }

}
