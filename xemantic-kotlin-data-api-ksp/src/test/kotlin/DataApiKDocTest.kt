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

import com.xemantic.kotlin.test.assert
import com.xemantic.kotlin.test.have
import com.xemantic.kotlin.test.should
import kotlin.test.Test

/**
 * Every `docString` literal below is what KSP actually returned for the corresponding class, copied
 * verbatim from a processor run rather than written by hand: margins already stripped, one leading
 * space per line, a leading and a trailing newline. A splitter tested against a prettier input than
 * the one it will be given is a splitter tested against nothing.
 */
class DataApiKDocTest {

    @Test
    fun `should split a class KDoc into description and property tags`() {
        // given
        val docString = """
            |
            | A person.
            |
            | @property name the person's full name, as it should be rendered in the UI.
            |   Continues on a second line, indented.
            | @property age the person's age in years, or `null` when unknown.
            | @constructor should never be surfaced on a builder property.
            | @since 0.1.0
            |
        """.trimMargin()

        // when
        val kdoc = parseClassKDoc(docString)!!

        // then
        kdoc should {
            have(description == "A person.")
            have(
                propertyDocs == mapOf(
                    "name" to """
                        the person's full name, as it should be rendered in the UI.
                        Continues on a second line, indented.
                    """.trimIndent(),
                    "age" to "the person's age in years, or `null` when unknown."
                )
            )
            have(tags.map { it.name } == listOf("property", "property", "constructor", "since"))
            have(
                tags[2] == KDocTag(
                    name = "constructor",
                    subject = null,
                    body = "should never be surfaced on a builder property."
                )
            )
            have(tags[3] == KDocTag(name = "since", subject = null, body = "0.1.0"))
        }
    }

    @Test
    fun `should read property docs from param tags`() {
        // given
        val docString = """
            |
            | An account.
            |
            | @param id opaque identifier assigned by the server.
            | @param email primary contact address.
            |
        """.trimMargin()

        // when
        val kdoc = parseClassKDoc(docString)!!

        // then
        assert(
            kdoc.propertyDocs == mapOf(
                "id" to "opaque identifier assigned by the server.",
                "email" to "primary contact address."
            )
        )
    }

    @Test
    fun `should read property docs from tags naming their subject in brackets`() {
        // given
        val docString = """
            |
            | An account.
            |
            | @param[id] opaque identifier assigned by the server.
            | @property[email] primary contact address.
            |
        """.trimMargin()

        // when
        val kdoc = parseClassKDoc(docString)!!

        // then
        assert(
            kdoc.propertyDocs == mapOf(
                "id" to "opaque identifier assigned by the server.",
                "email" to "primary contact address."
            )
        )
    }

    @Test
    fun `should keep a fenced code block inside the tag it belongs to`() {
        // given
        val docString = """
            |
            | Tag body containing a fenced code block whose content starts with an at-sign,
            | to check whether a naive line-based tag split would swallow it.
            |
            | @property tricky assign it like this:
            |   ```kotlin
            |   @DataApi
            |   class X(val tricky: String)
            |   ```
            |   and note the `@DataApi` above must stay inside this tag.
            | @property plain a plain one, must survive after the code block.
            |
        """.trimMargin()

        // when
        val kdoc = parseClassKDoc(docString)!!

        // then
        kdoc should {
            have(
                propertyDocs["tricky"] == """
                    assign it like this:
                    ```kotlin
                    @DataApi
                    class X(val tricky: String)
                    ```
                    and note the `@DataApi` above must stay inside this tag.
                """.trimIndent()
            )
            have(propertyDocs["plain"] == "a plain one, must survive after the code block.")
        }
    }

    @Test
    fun `should treat a class KDoc without tags as description only`() {
        // given
        val docString = """
            |
            | A server configuration.
            |
            | Documented through prose referring to [host] and [port]
            | with no per-property tags at all.
            |
        """.trimMargin()

        // when
        val kdoc = parseClassKDoc(docString)!!

        // then
        kdoc should {
            have(
                description == """
                    A server configuration.
                    
                    Documented through prose referring to [host] and [port]
                    with no per-property tags at all.
                """.trimIndent()
            )
            have(tags.isEmpty())
            have(propertyDocs.isEmpty())
        }
    }

    @Test
    fun `should return no class KDoc when the class is undocumented`() {
        // then
        assert(parseClassKDoc(null) == null)
        assert(parseClassKDoc("  \n \n ") == null)
    }

    @Test
    fun `should prefer the inline parameter KDoc over the class level tag`() {
        // given
        val kdoc = parseClassKDoc(
            """
            |
            | Both an inline doc and a `@property` tag for the *same* property.
            |
            | @property conflicted TAG-VERSION
            |
            """.trimMargin()
        )

        // when
        val doc = builderPropertyDoc("INLINE-VERSION ", kdoc, "conflicted")

        // then
        assert(doc == "INLINE-VERSION")
    }

    @Test
    fun `should fall back to the class level tag when there is no inline KDoc`() {
        // given
        val kdoc = parseClassKDoc(
            """
            |
            | Credentials.
            |
            | @property token the secret, never logged.
            |
            """.trimMargin()
        )

        // then
        assert(builderPropertyDoc(null, kdoc, "token") == "the secret, never logged.")
        assert(builderPropertyDoc(null, kdoc, "user") == null)
    }

    @Test
    fun `should keep the paragraphs of a multiline inline KDoc`() {
        // given
        val inline = """
            |
            | Multi-line inline doc.
            |
            | With a second paragraph and a [link].
            |
        """.trimMargin()

        // when
        val doc = builderPropertyDoc(inline, null, "salt")

        // then
        assert(
            doc == """
                Multi-line inline doc.
                
                With a second paragraph and a [link].
            """.trimIndent()
        )
    }

    @Test
    fun `should render a property doc as an indented KDoc comment`() {
        // when
        val rendered = renderKDoc(
            text = """
                the person's full name.
                
                Assigned by the caller.
            """.trimIndent(),
            indent = "    "
        )

        // then
        assert(
            rendered == """
                |    /**
                |     * the person's full name.
                |     *
                |     * Assigned by the caller.
                |     */
            """.trimMargin()
        )
    }

    @Test
    fun `should leave a balanced block comment in the text as it was written`() {
        // when
        val rendered = renderKDoc("matches `/* … */` blocks")

        // then
        // block comments nest, so the pair that was balanced in the author's KDoc is balanced
        // here too — while escaping one half of it would leave the other dangling
        assert(
            rendered == """
                |/**
                | * matches `/* … */` blocks
                | */
            """.trimMargin()
        )
    }

    @Test
    fun `should escape a comment delimiter that has no counterpart`() {
        // then
        assert("ends with */ here".escapeUnbalancedComments() == "ends with *&#47; here")
        assert("starts /* here".escapeUnbalancedComments() == "starts /&#42; here")
        assert("a */ b /* c */ d /* e".escapeUnbalancedComments() == "a *&#47; b /* c */ d /&#42; e")
    }

    @Test
    fun `should render nothing when there is no documentation`() {
        // then
        assert(renderKDoc(null) == "")
        assert(renderKDoc("   ") == "")
    }

    @Test
    fun `should qualify the links naming a property`() {
        // when
        val qualified = qualifyPropertyLinks(
            text = "Binds [host] at [port], see [the docs][host] and [Other], not [host](url).",
            className = "Server",
            propertyNames = listOf("host", "port")
        )

        // then
        assert(
            qualified == "Binds [Server.host] at [Server.port], see [the docs][Server.host] " +
                "and [Other], not [host](url)."
        )
    }

    @Test
    fun `should leave fenced code alone when qualifying links`() {
        // given
        val text = """
            |Reads [host].
            |```
            |val first = hosts[host]
            |```
        """.trimMargin()

        // when
        val qualified = qualifyPropertyLinks(text, "Server", listOf("host"))

        // then
        assert(
            qualified == """
                |Reads [Server.host].
                |```
                |val first = hosts[host]
                |```
            """.trimMargin()
        )
    }

}
