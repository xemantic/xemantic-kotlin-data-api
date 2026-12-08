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

import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.configureKsp
import com.tschuchort.compiletesting.kspSourcesDir
import com.tschuchort.compiletesting.useKsp2
import org.intellij.lang.annotations.Language
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLEncoder

/**
 * Runs the processor over a source snippet, in this JVM, and returns what it generated.
 *
 * Asserting the *whole* generated file rather than a fragment of it is deliberate: the point of
 * moving generation out of the compiler is that a human reads this output, so its shape — the
 * KDoc, the ordering, the blank lines — is the behaviour under test, not an implementation detail.
 */
@OptIn(ExperimentalCompilerApi::class)
internal fun process(
    @Language("kotlin") code: String,
    explicitApi: Boolean = false,
    fileAnnotations: String = "",
    // empty for a snippet declared in the root package
    packageName: String = "sample",
    // the processors running after this one, in the same rounds
    others: List<SymbolProcessorProvider> = emptyList(),
    // given the directory the snippet is compiled from
    commonMain: ((sources: File) -> List<File>)? = null
): DataApiProcessing {
    val messages = ByteArrayOutputStream()
    val compilation = KotlinCompilation().apply {
        sources = listOf(SourceFile.kotlin("Sample.kt", fileAnnotations + preamble(packageName) + code))
        // the snippets refer to `@DataApi`, which is on this module's own test classpath
        inheritClassPath = true
        useKsp2()
        configureKsp {
            symbolProcessorProviders += DataApiProcessorProvider()
            symbolProcessorProviders += others
            if (explicitApi) processorOptions[EXPLICIT_API_OPTION] = "true"
            if (commonMain != null) {
                processorOptions[COMMON_MAIN_OPTION] = commonMain(workingDir.resolve("sources"))
                    .joinToString(":") { URLEncoder.encode(it.absolutePath, Charsets.UTF_8) }
            }
        }
        messageOutputStream = messages
    }
    val result = compilation.compile()
    val text = messages.toString()
    return DataApiProcessing(
        succeeded = result.exitCode == KotlinCompilation.ExitCode.OK,
        errors = text.lines()
            .filter { it.startsWith("e: [ksp]") }
            .map { it.removePrefix("e: [ksp]").substringAfter(".kt:").substringAfter(" ").trim() },
        generated = compilation.kspSourcesDir
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .associate { it.name to it.readText() }
    )
}

private fun preamble(packageName: String): String =
    (if (packageName.isEmpty()) "" else "package $packageName\n\n") +
        "import com.xemantic.kotlin.data.api.DataApi\n\n"

/** What the processor made of a snippet. */
internal class DataApiProcessing(
    val succeeded: Boolean,
    val errors: List<String>,
    val generated: Map<String, String>
) {

    /**
     * The single error reported, failing when the snippet produced none or more than one.
     *
     * Asserting on *one* error is half of what these tests are for: a shape that is rejected but
     * still generated for reports its violation buried under whatever the half-generated builder
     * then fails to resolve.
     */
    val error: String
        get() = errors.singleOrNull()
            ?: error("expected exactly 1 error, got ${errors.size}: $errors")

    /** The single generated file, failing when the processor produced none or more than one. */
    val file: String
        get() = generated.values.singleOrNull()
            ?: error("expected exactly 1 generated file, got ${generated.keys}")

}
