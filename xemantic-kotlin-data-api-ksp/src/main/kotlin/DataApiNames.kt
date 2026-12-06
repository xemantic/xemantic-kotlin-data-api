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

/** The hard keywords, which are never identifiers and so are the only spellings to escape. */
private val HARD_KEYWORDS = setOf(
    "as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if", "in",
    "interface", "is", "null", "object", "package", "return", "super", "this", "throw", "true",
    "try", "typealias", "typeof", "val", "var", "when", "while"
)

/**
 * This name as it has to be spelled in source: in backticks only when it cannot do without them.
 *
 * That is a hard keyword, or a name no identifier can spell, which only the
 * author of the annotated class can have put in backticks. A soft or modifier keyword such as
 * `data` or `value` is an ordinary identifier wherever a name is expected, and stays bare.
 */
internal fun String.escaped(): String = if (isPlainIdentifier()) this else "`$this`"

/** A dot-separated name with each of its segments [escaped]. */
internal fun String.escapedQualified(): String = split('.').joinToString(".") { it.escaped() }

private fun String.isPlainIdentifier(): Boolean =
    this !in HARD_KEYWORDS &&
        isNotEmpty() &&
        (first().isLetter() || first() == '_') &&
        all { it.isLetterOrDigit() || it == '_' } &&
        any { it != '_' }
