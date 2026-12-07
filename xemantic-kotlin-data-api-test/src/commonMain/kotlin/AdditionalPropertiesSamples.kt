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

package com.xemantic.kotlin.data.api.test

import com.xemantic.kotlin.data.api.DataApi
import com.xemantic.kotlin.data.api.json.AdditionalPropertiesSerializer
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * A `@DataApi` class that is forward compatible: whatever a JSON object carries beyond [id] and
 * [text] lands in [additionalProperties] instead of failing the decoding, and is written back.
 */
@Serializable(with = MessageSerializer::class)
@KeepGeneratedSerializer
@DataApi
class Message(
    val id: String,
    val text: String,
    val additionalProperties: Map<String, JsonElement?>? = null
)

object MessageSerializer : AdditionalPropertiesSerializer<Message>(Message.generatedSerializer())

/**
 * A polymorphic hierarchy whose leaf carries the bag, the shape of a payload discriminated by
 * `type`.
 */
@Serializable
sealed class Content

@Serializable(with = TextContentSerializer::class)
@KeepGeneratedSerializer
@SerialName("text")
@DataApi
class TextContent(
    val text: String,
    val additionalProperties: Map<String, JsonElement?>? = null
) : Content()

object TextContentSerializer : AdditionalPropertiesSerializer<TextContent>(
    TextContent.generatedSerializer()
)
