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

import com.xemantic.kotlin.data.api.DataApi

// The samples of this package are *documented*, each in a different way, which is what the
// package is for: the symbol processor carries the KDoc of a class and of its properties over to
// the builder it writes, and this module applies Dokka so that something renders the result.

/**
 * A person.
 *
 * @property name the person's full name, as it should be rendered in the UI.
 * @property age the person's age in years, or `null` when unknown.
 */
@DataApi
class Person(val name: String, val age: Int?)

/**
 * A sample covering every shape a primary constructor default value can take: a required property
 * without one ([host]), a non-nullable property with one ([port]), a nullable property with a
 * non-null one ([protocol]), a default expression referring to preceding properties ([url]), and
 * the ubiquitous nullable-defaulting-to-null ([comment]).
 */
@DataApi
class Server(
    val host: String,
    /** The port to bind, 8080 unless assigned. */
    val port: Int = 8080,
    val protocol: String? = "https",
    val url: String = "$protocol://$host:$port",
    val comment: String? = null
)

/**
 * A generic sample whose [body] is typed as a bare type parameter, and whose [key] carries a
 * bound, which the generated builder has to mirror onto its own type parameter.
 */
@DataApi
class Response<K : Comparable<K>, V>(
    val body: V,
    val key: K,
    val status: Int?
)

/**
 * A sample with an array property, whose `hashCode` and `toString` must treat it by *content* — the
 * way a `data` class does — rather than by the identity its own inherited `hashCode` would give.
 */
@DataApi
class Blob(val data: ByteArray)

/**
 * A sample declaring its own `toString`, which the plugin must leave in place rather than generate
 * a clashing one — the same rule the Kotlin compiler applies to a `data` class.
 */
@DataApi
class Tag(val name: String) {

    override fun toString(): String = "#$name"

}

/**
 * A sample with a non-public primary constructor property. [salt] is private, so nothing in the
 * DSL can assign it and it always holds its declared default — which is why a private property is
 * required to have one.
 */
@DataApi
class Credentials(
    val user: String,
    private val salt: String = "pepper"
) {

    /** Exposes the private [salt] to the test, which cannot see it otherwise. */
    fun saltOrNull(): String = salt

}

/**
 * The shape an API payload model actually takes: a sealed base whose variants are `@DataApi`
 * classes *nested* inside it. A symbol processor cannot add a factory to `Payload`, so each
 * variant's is an extension of the companion `Payload` declares — and `Payload.Base64 { … }` reads
 * exactly as if it were the constructor.
 */
sealed class Payload {

    abstract val mediaType: String

    /** Inline content, [data] holding it base64-encoded. */
    @DataApi
    class Base64(
        override val mediaType: String,
        val data: String
    ) : Payload()

    @DataApi
    class Url(
        override val mediaType: String,
        val url: String,
        val title: String? = null
    ) : Payload()

    companion object

}

/**
 * A `@DataApi` class nested in an `object`, which cannot have a companion object — the factory
 * extends the object itself, so `Registry.Entry { … }` still resolves.
 */
object Registry {

    @DataApi
    class Entry(
        val key: String,
        val value: String?
    )

}

/**
 * The third place a nested `@DataApi` class can sit: inside a *companion* object, whose factory
 * extends that companion directly — and a second level of nesting, each level needing a companion
 * of its own.
 */
class Catalog {

    @DataApi
    class Item(
        val name: String
    ) {

        @DataApi
        class Variant(
            val size: Int
        )

        companion object

    }

    companion object {

        @DataApi
        class Sku(
            val code: String
        )

    }

}

