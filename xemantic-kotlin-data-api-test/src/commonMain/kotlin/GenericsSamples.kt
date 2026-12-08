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

/**
 * A sample generic `@DataApi` class — the shape of an API envelope. The generated builder carries
 * its own copies of `T` and `E`, being a class of its own.
 */
@DataApi
class Response<T, E>(
    val data: T,
    val error: E?,
    val status: Int = 200
)

/**
 * A generic `@DataApi` class with a single type parameter used in a nested position, so that the
 * builder property is `List<T>?` rather than `T?`.
 */
@DataApi
class Page<T>(
    val items: List<T>,
    val next: String?
)

/**
 * A generic `@DataApi` class whose type parameter spells out the `Any?` upper bound every unbounded
 * one has anyway. It is the same parameter as [Page]'s, and the bound is mirrored onto the builder's
 * own type parameter like any other.
 */
@DataApi
class Box<T : Any?>(
    val value: T
)

/**
 * A generic `@DataApi` class whose type parameter is bounded by a non-null type, and so can never
 * be instantiated with a nullable one: unlike [Box]'s, a property typed by it has no `null` to
 * hold, assigned or not.
 */
@DataApi
class Span<T : Comparable<T>>(
    val low: T,
    val high: T = low
)

/**
 * A generic `@DataApi` class whose type parameter a nullable type can instantiate, with a property
 * typed as its definitely non-null form: unlike the `value` of a [Box], [value] has no `null` to
 * hold whatever `T` turns out to be.
 */
@DataApi
class Sure<T>(
    val value: T & Any,
    val fallback: T
)
