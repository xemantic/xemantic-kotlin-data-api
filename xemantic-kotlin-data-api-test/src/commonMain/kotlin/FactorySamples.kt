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

import com.xemantic.kotlin.data.api.DataApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A sample `@DataApi` class that is also `@Serializable` — the combination a payload model actually
 * crossing an API boundary has, and one that needs no boilerplate: the DSL entry point is a
 * top-level `Point(block)` function, so the companion object kotlinx.serialization generates for
 * `serializer()` is the only one, and nothing has to be declared by hand.
 */
@Serializable
@DataApi
class Point(
    val x: Int,
    val y: Int?
)

/**
 * A top-level `@DataApi` class declaring a companion object of its own, which the factory function —
 * being top-level itself — leaves entirely alone.
 */
@DataApi
class Temperature(
    val celsius: Double
) {

    companion object {

        const val ABSOLUTE_ZERO: Double = -273.15

    }

}

/**
 * An `internal` `@DataApi` class, whose factory function has to be `internal` too. Left at the
 * default the generated factory would be public — a public entry point to a type deliberately kept
 * out of the module's API, and an unexpected entry in the ABI dump.
 */
@DataApi
internal class Ticket(
    val id: String
)

/**
 * The shape an API payload model actually takes: a `@Serializable` polymorphic base whose variants
 * are `@DataApi` classes *nested* inside it. Each variant's DSL entry point is a function named
 * after it extending `Payload`'s companion object, so `Payload.Base64 { … }` reads exactly as if it
 * were the constructor.
 */
@Serializable
sealed class Payload {

    abstract val mediaType: String

    @Serializable
    @SerialName("base64")
    @DataApi
    class Base64(
        override val mediaType: String,
        val data: String
    ) : Payload()

    @Serializable
    @SerialName("url")
    @DataApi
    class Url(
        override val mediaType: String,
        val url: String,
        val title: String? = null
    ) : Payload()

    // what the variants' factory functions extend; kotlinx.serialization contributes
    // `serializer()` to this same object, `Payload` being `@Serializable`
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
 * The third place a nested `@DataApi` class can sit: inside a *companion* object, which is an object
 * that cannot have a companion of its own either. Its factory therefore extends that companion
 * directly, alongside the factories of the classes nested in [Catalog] itself — and both resolve
 * through the enclosing class, so `Catalog.Item { … }` and `Catalog.Sku { … }` read the same.
 */
class Catalog {

    @DataApi
    class Item(
        val name: String
    )

    companion object {

        @DataApi
        class Sku(
            val code: String
        )

    }

}

/**
 * A `@DataApi` class with no required property — every one either has a default value or is
 * nullable — whose factory can therefore be called with no block at all: `Retry()` builds what
 * `Retry { }` does. The same goes for one nested in a class, as `Client.Options()`.
 */
@DataApi
class Retry(
    val attempts: Int = 3,
    val delayMillis: Long?
)

class Client {

    @DataApi
    class Options(
        val timeoutSeconds: Int = 30,
        val proxy: String?
    )

    /** Nested, with nothing but one defaulted property: the constructor fits `Client.Limits()`. */
    @DataApi
    class Limits(val requestsPerSecond: Int = 10)

    companion object

}

/**
 * A class with nothing but one defaulted property, whose factory takes no default block: inside
 * this module `Timeout()` would be ambiguous between the two, the constructor being callable
 * with no arguments as well, and leaving just as many default values unsaid.
 */
@DataApi
class Timeout(val seconds: Int = 30)

/**
 * A class with nothing but defaulted properties, and more than one: `Backoff()` fits its
 * constructor as much as its factory, and is the factory.
 */
@DataApi
class Backoff(
    val attempts: Int = 3,
    val delayMillis: Long = 100
)

/**
 * A class with a convenience overload of its own, callable with no arguments, which the
 * factory leaves `Schedule()` to by taking no default block.
 */
@DataApi
class Schedule(
    val attempts: Int = 3,
    val delayMillis: Long?
)

fun Schedule(
    delaySeconds: Int = 2,
    attempts: Int = 5
): Schedule = Schedule {
    this.attempts = attempts
    delayMillis = delaySeconds * 1000L
}
