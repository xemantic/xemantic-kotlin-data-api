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

package com.xemantic.kotlin.data.api.ksp

import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSType
import com.xemantic.kotlin.core.text.unaryPlus

private const val DEPRECATED = "kotlin.Deprecated"

/**
 * A `@Deprecated` annotation, read into what a generated declaration can repeat of it.
 *
 * Unlike the arguments of any other annotation, these are all within a symbol processor's reach:
 * every one is a constant, and KSP hands out the value of a constant where it keeps the source of
 * an expression to itself.
 *
 * @property level the name of the `DeprecationLevel` entry.
 * @property replacement the expression of `replaceWith`, or `null` when there is none.
 */
internal class Deprecation(
    val message: String,
    val level: String,
    val replacement: String?,
    val replacementImports: List<String>
)

/** The deprecation this is annotated with, or `null`. */
internal fun KSAnnotated.deprecation(): Deprecation? {
    val annotation = annotations.firstOrNull { it.isAnnotation(DEPRECATED) } ?: return null
    val replaceWith = annotation.argument("replaceWith") as? KSAnnotation
    return Deprecation(
        message = annotation.argument("message") as? String ?: "",
        level = annotation.argument("level")?.enumEntryName() ?: "WARNING",
        replacement = (replaceWith?.argument("expression") as? String)?.ifEmpty { null },
        replacementImports = (replaceWith?.argument("imports") as? List<*>)
            .orEmpty()
            .filterIsInstance<String>()
    )
}

private fun KSAnnotation.argument(name: String): Any? =
    arguments.firstOrNull { it.name?.asString() == name }?.value

/**
 * This deprecation as the annotation saying it, on a line of its own:
 * `@Deprecated("…", ReplaceWith("…"), level = DeprecationLevel.ERROR)`, the level left out when it
 * is the default one.
 */
internal fun Deprecation.source(
    imports: Imports,
    withReplacement: Boolean,
    indent: String = ""
): String = buildString {
    +"$indent@${imports.nameOf("kotlin", "Deprecated")}(${message.literal()}"
    if (withReplacement && replacement != null) {
        val arguments = (listOf(replacement) + replacementImports).joinToString { it.literal() }
        +", ${imports.nameOf("kotlin", "ReplaceWith")}($arguments)"
    }
    if (level != "WARNING") {
        +", level = ${imports.nameOf("kotlin", "DeprecationLevel")}.$level"
    }
    +")\n"
}

/**
 * Whether this type names anything deprecated: its own declaration — a type alias as the author
 * wrote it, not what it expands to — or one of its arguments.
 */
internal fun KSType.isDeprecated(): Boolean =
    declaration.annotations.any { it.isAnnotation(DEPRECATED) } ||
        arguments.any { it.type?.resolve()?.isDeprecated() == true }

/** This text as a string literal. */
private fun String.literal(): String = buildString {
    +'"'
    this@literal.forEach { char ->
        when (char) {
            '\\' -> +"\\\\"
            '"' -> +"\\\""
            '$' -> +"\\$"
            '\n' -> +"\\n"
            '\r' -> +"\\r"
            '\t' -> +"\\t"
            else -> append(char)
        }
    }
    +'"'
}
