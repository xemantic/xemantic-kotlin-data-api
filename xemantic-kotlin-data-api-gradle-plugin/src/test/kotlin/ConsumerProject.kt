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

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files

private fun property(name: String): String = System.getProperty("functionalTest.$name")
    ?: error("'functionalTest.$name' is not set: run these tests through Gradle")

internal val KOTLIN_VERSION: String = property("kotlinVersion")

internal val KSP_VERSION: String = property("kspVersion")

internal val DATA_API_VERSION_UNDER_TEST: String = property("dataApiVersion")

/**
 * A consumer project in a directory of its own, resolving the plugin under test — and everything
 * the plugin resolves in turn — from the repository this build published them to.
 */
internal class ConsumerProject(buildScript: String, settings: String = "") {

    private val directory: File = Files.createTempDirectory("data-api-consumer").toFile()

    init {
        val repository = File(property("repository")).toURI()
        file(
            "settings.gradle.kts",
            """
            pluginManagement {
                repositories {
                    maven { url = uri("$repository") }
                    mavenCentral()
                    google()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositories {
                    maven { url = uri("$repository") }
                    mavenCentral()
                    google()
                }
            }
            rootProject.name = "consumer"
            """.trimIndent() + "\n" + settings
        )
        file("build.gradle.kts", buildScript)
    }

    fun file(path: String, content: String) {
        File(directory, path).apply { parentFile.mkdirs() }.writeText(content)
    }

    fun build(vararg tasks: String): BuildResult = runner(*tasks).build()

    fun buildAndFail(vararg tasks: String): BuildResult = runner(*tasks).buildAndFail()

    private fun runner(vararg tasks: String): GradleRunner = GradleRunner.create()
        .withProjectDir(directory)
        .withArguments(*tasks, "--stacktrace")

}
