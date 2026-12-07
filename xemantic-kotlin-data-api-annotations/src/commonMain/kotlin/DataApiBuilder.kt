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

package com.xemantic.kotlin.data.api

/**
 * Marks a builder generated for a [DataApi] class.
 *
 * The builder is generated as *source*, by the symbol processor, so that every property can carry
 * the KDoc its author wrote — documentation being a property of source, which the compiler could
 * never hand to a consumer, Kotlin metadata having nowhere to put it. The source declares what a
 * caller can name and nothing more; how the builder tells a property left alone from one assigned
 * `null`, and the constructor call with its default values, are the compiler plugin's, and this
 * annotation is how it finds the class.
 *
 * Applied by the symbol processor; there is no reason to use it directly.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
public annotation class DataApiBuilder

/**
 * The body of a function the compiler plugin writes, as it stands in generated source.
 *
 * Generating source and generating bodies are two halves of one toolchain. The symbol processor
 * alone produces a builder that compiles, and whose `build()` then ends up here — so this names the
 * missing half rather than leaving a consumer with an unexplained failure.
 *
 * Called by generated source; there is no reason to use it directly.
 */
public fun generatedByCompilerPlugin(): Nothing = throw IllegalStateException(
    "@DataApi: this function was generated without the compiler plugin, which writes the bodies " +
        "a symbol processor cannot. Apply the com.xemantic.kotlin.data.api Gradle plugin."
)

/**
 * The type of the last parameter of the constructor the compiler plugin adds to a [DataApi] class
 * declaring default values.
 *
 * A generated builder hands that constructor every property as it stands, together with whether it
 * was assigned, and the constructor evaluates the default values of the ones left alone — in the
 * file declaring them, which is the only place a change to one is certain to be compiled. The
 * parameter of this type is always `null`: it is there to keep the signature from clashing with a
 * constructor the class declares itself.
 *
 * Used by generated code; there is no reason to use it directly.
 */
public class DataApiConstructorMarker private constructor()
