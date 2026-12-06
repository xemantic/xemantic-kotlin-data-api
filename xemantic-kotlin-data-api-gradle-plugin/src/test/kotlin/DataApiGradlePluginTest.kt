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

package com.xemantic.kotlin.data.api.gradle

import com.xemantic.kotlin.test.assert
import kotlin.test.Test

private const val PLUGIN = """id("com.xemantic.kotlin.data.api") version "%s""""

/**
 * What the plugin does to a consumer's build, observed on real builds: each test is a consumer
 * project built by Gradle TestKit, which makes it slow — a case earns its keep or is not written.
 *
 * A JVM project is *run* rather than only compiled: what the symbol processor declares compiles
 * on its own, and it is the bodies the compiler plugin writes that make it do anything.
 */
class DataApiGradlePluginTest {

    private val plugin = PLUGIN.format(DATA_API_VERSION_UNDER_TEST)

    private val ksp = """id("com.google.devtools.ksp") version "$KSP_VERSION""""

    private fun jvmProject(
        plugins: String = ksp,
        configuration: String = ""
    ) = ConsumerProject(
        buildScript = """
            plugins {
                kotlin("jvm") version "$KOTLIN_VERSION"
                application
                $plugins
                $plugin
            }
            application { mainClass = "sample.MainKt" }
            $configuration
        """.trimIndent()
    ).apply {
        file("src/main/kotlin/Person.kt", PERSON)
        file("src/main/kotlin/Main.kt", MAIN)
    }

    private fun multiplatformProject(targets: String) = ConsumerProject(
        buildScript = """
            plugins {
                kotlin("multiplatform") version "$KOTLIN_VERSION"
                $ksp
                $plugin
            }
            kotlin {
                $targets
            }
        """.trimIndent()
    ).apply {
        file("src/commonMain/kotlin/Person.kt", PERSON)
        file("src/commonMain/kotlin/Main.kt", MAIN)
    }

    @Test
    fun `should generate the DSL in a JVM project`() {
        // given
        val project = jvmProject()

        // when
        val result = project.build("run")

        // then
        assert("Person(name=Alice, age=42)" in result.output)
    }

    @Test
    fun `should generate the DSL in a JVM project in explicit API mode`() {
        // given
        // explicit API mode is the one setting the processor has to be told about, generating
        // into the consumer's own module as it does
        val project = jvmProject(configuration = "kotlin { explicitApi() }")

        // when
        val result = project.build("run")

        // then
        assert("Person(name=Alice, age=42)" in result.output)
    }

    @Test
    fun `should generate the DSL whatever order the plugins are applied in`() {
        // given
        val project = ConsumerProject(
            buildScript = """
                plugins {
                    $plugin
                    $ksp
                    application
                    kotlin("jvm") version "$KOTLIN_VERSION"
                }
                application { mainClass = "sample.MainKt" }
            """.trimIndent()
        ).apply {
            file("src/main/kotlin/Person.kt", PERSON)
            file("src/main/kotlin/Main.kt", MAIN)
        }

        // when
        val result = project.build("run")

        // then
        assert("Person(name=Alice, age=42)" in result.output)
    }

    @Test
    fun `should generate the DSL into the common code of a multiplatform project`() {
        // given
        val project = multiplatformProject(targets = "jvm(); js { nodejs() }")

        // then
        project.build("compileKotlinJvm", "compileKotlinJs")
    }

    @Test
    fun `should generate the DSL in a multiplatform project with a single target`() {
        // given
        // KSP runs no common generation for a single target, so the processor has to be handed
        // to that target instead, or the builders silently never exist
        val project = multiplatformProject(targets = "jvm()")

        // then
        project.build("assemble")
    }

    @Test
    fun `should require the KSP plugin`() {
        // given
        val project = jvmProject(plugins = "")

        // when
        val result = project.buildAndFail("help")

        // then
        assert(
            "requires the 'com.google.devtools.ksp' plugin to be applied to project ':'"
                in result.output
        )
    }

    @Test
    fun `should require a Kotlin plugin`() {
        // given
        val project = ConsumerProject(buildScript = "plugins { $plugin }")

        // when
        val result = project.buildAndFail("help")

        // then
        assert(
            "The 'com.xemantic.kotlin.data.api' plugin requires one of the following plugins " +
                "to be applied to project ':'" in result.output
        )
    }

}

private const val PERSON = """
    package sample

    import com.xemantic.kotlin.data.api.DataApi

    /**
     * A person.
     *
     * @property name the full name.
     */
    @DataApi
    public class Person(public val name: String, public val age: Int? = null)
""".trimIndent()

private const val MAIN = """
    package sample

    public fun main() {
        println(Person { name = "Alice" }.copy { age = 42 })
    }
""".trimIndent()
