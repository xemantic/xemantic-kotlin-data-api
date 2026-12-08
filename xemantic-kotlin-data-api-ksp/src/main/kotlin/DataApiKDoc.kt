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

import com.xemantic.kotlin.core.text.unaryPlus

/**
 * A single KDoc block tag of a class-level comment.
 *
 * [subject] is the first word after the tag name for the tags that take one, and `null` for the
 * rest — see [TAGS_WITH_SUBJECT].
 */
internal data class KDocTag(
    val name: String,
    val subject: String?,
    val body: String
)

/**
 * A class-level KDoc comment, split into the prose preceding the first block tag and the tags
 * themselves.
 *
 * KSP models documentation as one opaque string per declaration and offers nothing above it: a
 * `KSValueParameter` has no doc accessor at all, and the primary constructor's `docString` is
 * `null` even for a class whose KDoc carries `@param` tags. Reaching the documentation an author
 * wrote for a primary constructor property therefore means parsing the class comment here.
 */
internal data class ClassKDoc(
    val description: String?,
    val tags: List<KDocTag>
) {

    /**
     * Documentation contributed to a primary constructor property by the class KDoc, keyed by
     * property name.
     *
     * `@property` wins over `@param` for the same name, which is the precedence Dokka applies to a
     * `val` parameter — it is documented as both, and the author who wrote `@property` was
     * describing the property rather than the constructor argument.
     */
    val propertyDocs: Map<String, String> = buildMap {
        tags.filter { it.name == PARAM_TAG && it.subject != null && it.body.isNotEmpty() }
            .forEach { put(it.subject!!, it.body) }
        tags.filter { it.name == PROPERTY_TAG && it.subject != null && it.body.isNotEmpty() }
            .forEach { put(it.subject!!, it.body) }
    }

}

private const val PARAM_TAG = "param"

private const val PROPERTY_TAG = "property"

/** Tags whose first word names what the tag documents rather than being part of its text. */
private val TAGS_WITH_SUBJECT = setOf(
    PROPERTY_TAG, PARAM_TAG, "throws", "exception", "see", "sample"
)

// the subject may be given in brackets, `@param[name]`, the form KDoc offers next to `@param name`
private val TAG_START = Regex("""^@([A-Za-z][A-Za-z0-9_]*)(?:\[([^]]*)])?\s*(.*)$""")

private val FENCE = Regex("""^(```|~~~)""")

/**
 * Parses the raw KDoc content KSP hands out through `KSDeclaration.docString`, which arrives with
 * the `/**`, `*/` and leading `*` margins already removed but the per-line indentation kept.
 *
 * A block tag is recognised by a line whose trimmed content starts with `@` followed by an
 * identifier, *unless* that line falls inside a fenced code block. That exception is deliberately
 * stricter than the KDoc lexer, which ends a tag on an `@Annotation` written inside a fence — and
 * a `@DataApi` class documented by an example of itself is exactly the shape that would hit it.
 */
internal fun parseClassKDoc(docString: String?): ClassKDoc? {
    if (docString.isNullOrBlank()) return null
    val description = mutableListOf<String>()
    val tags = mutableListOf<MutableList<String>>()
    var fenced = false
    docString.dedent().forEach { line ->
        val trimmed = line.trim()
        if (FENCE.containsMatchIn(trimmed)) fenced = !fenced
        when {
            !fenced && TAG_START.matches(trimmed) -> tags += mutableListOf(trimmed)
            tags.isNotEmpty() -> tags.last() += line
            else -> description += line
        }
    }
    return ClassKDoc(
        description = description.joinToString("\n").trimBlankEdges().ifBlank { null },
        tags = tags.map { it.toTag() }
    )
}

private fun List<String>.toTag(): KDocTag {
    val [name, bracketed, rest] = TAG_START.matchEntire(first().trim())!!.destructured
    // a bracketed subject leaves the whole rest of the line to the text
    val hasSubject = name in TAGS_WITH_SUBJECT && bracketed.isEmpty()
    return KDocTag(
        name = name,
        subject = when {
            bracketed.isNotEmpty() -> bracketed.trim()
            hasSubject -> rest.substringBefore(' ').ifEmpty { null }
            else -> null
        },
        body = (
            listOf(if (hasSubject) rest.substringAfter(' ', missingDelimiterValue = "") else rest)
                + drop(1)
            ).dedentContinuations().trimBlankEdges()
    )
}

/**
 * The documentation a generated builder property should carry, given the KDoc written directly on
 * the primary constructor parameter and the one contributed by the class KDoc's tags.
 *
 * The inline KDoc wins: it is the more specific of the two, and the only one whose author was
 * looking at the property while writing it.
 */
internal fun builderPropertyDoc(
    inlineDoc: String?,
    classKDoc: ClassKDoc?,
    propertyName: String
): String? = inlineDoc?.dedent()?.joinToString("\n")?.trimBlankEdges()?.ifBlank { null }
    ?: classKDoc?.propertyDocs?.get(propertyName)

/**
 * Rewrites the links in [text] naming one of [propertyNames] — `[host]` — to name it through
 * [className] — `[Server.host]`.
 *
 * A class description links to the class's own properties by their bare names, which resolve on
 * the class and on its builder, whose properties mirror them, but not on the factory function the
 * same description is copied onto: there the link is dead, and Dokka warns about every one.
 * Fenced code is left alone, a bracketed name in it being an index rather than a link.
 */
internal fun qualifyPropertyLinks(
    text: String,
    className: String,
    propertyNames: Collection<String>
): String {
    if (propertyNames.isEmpty()) return text
    val names = propertyNames.joinToString("|") { Regex.escape(it) }
    // not followed by `(` or `[`: that would make it the label of a link going elsewhere
    val link = Regex("""\[(`?)($names)\1](?![(\[])""")
    var fenced = false
    return text.lines().joinToString("\n") { line ->
        if (FENCE.containsMatchIn(line.trim())) fenced = !fenced
        if (fenced) line
        else link.replace(line) {
            val [tick, name] = it.destructured
            "[$className.$tick$name$tick]"
        }
    }
}

/**
 * Renders [text] as a KDoc comment indented by [indent], or an empty string when there is none.
 *
 * The text goes in as it is, apart from a comment delimiter with no counterpart — see
 * [escapeUnbalancedComments].
 */
internal fun renderKDoc(text: String?, indent: String = ""): String {
    if (text.isNullOrBlank()) return ""
    return buildString {
        +"$indent/**\n"
        text.trimBlankEdges().escapeUnbalancedComments().lines().forEach { line ->
            +"$indent *"
            if (line.isNotBlank()) +" $line"
            +"\n"
        }
        +"$indent */"
    }
}

/**
 * Escapes the comment delimiters that would change where the enclosing KDoc block ends.
 *
 * Kotlin block comments nest, so a balanced pair — an example containing a comment, say — is
 * left exactly as written: it was balanced inside the author's KDoc and stays so in the copy.
 * Only a delimiter with no counterpart is escaped — a terminator that would end the block early,
 * an opener that would keep it from ending at all. Escaping every terminator and no opener, as
 * this once did, is what unbalances a pair.
 */
internal fun String.escapeUnbalancedComments(): String {
    val openers = ArrayDeque<Int>()
    val terminators = mutableListOf<Int>()
    var index = 0
    while (index < length - 1) {
        when {
            startsWith("/*", index) -> { openers.addLast(index); index += 2 }
            startsWith("*/", index) -> {
                if (openers.isEmpty()) terminators += index else openers.removeLast()
                index += 2
            }
            else -> index++
        }
    }
    if (openers.isEmpty() && terminators.isEmpty()) return this
    val escapes = openers.associateWith { "/&#42;" } + terminators.associateWith { "*&#47;" }
    return buildString {
        var position = 0
        while (position < this@escapeUnbalancedComments.length) {
            val escape = escapes[position]
            if (escape != null) { +escape; position += 2 }
            else { append(this@escapeUnbalancedComments[position]); position++ }
        }
    }
}

/**
 * Removes the margin the comment syntax left behind: the minimum indentation of all non-blank
 * lines, which for a conventionally formatted KDoc is the single space following each `*`.
 */
private fun String.dedent(): List<String> {
    val lines = lines()
    val margin = lines.filter { it.isNotBlank() }.minOfOrNull { it.indentWidth() } ?: 0
    return lines.map { if (it.isBlank()) "" else it.substring(margin) }
}

/**
 * Dedents a tag's continuation lines by *their own* common indentation, so that a code block
 * indented under the tag keeps its relative shape while losing the tag's indentation.
 */
private fun List<String>.dedentContinuations(): String {
    val tail = drop(1)
    val margin = tail.filter { it.isNotBlank() }.minOfOrNull { it.indentWidth() } ?: 0
    return (listOf(first()) + tail.map { if (it.isBlank()) "" else it.substring(margin) })
        .joinToString("\n")
}

private fun String.indentWidth(): Int = indexOfFirst { !it.isWhitespace() }
    .let { if (it == -1) length else it }

private fun String.trimBlankEdges(): String = lines()
    .dropWhile { it.isBlank() }
    .dropLastWhile { it.isBlank() }
    .joinToString("\n") { it.trimEnd() }
