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

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.dokka)
    alias(libs.plugins.maven.publish)
    id("xemantic.data.api.convention")
}

// The symbol processor generating the builder DSL of every `@DataApi` class. It runs on the host
// JVM for every Kotlin target, so this module is JVM-only even though what it generates is common
// code. What it cannot do — read a primary constructor's default value expressions — is left to
// the compiler plugin, which fills in the bodies of the functions declared here. See the "What is
// generated" section of README.md.
dependencies {
    implementation(libs.ksp.symbol.processing.api)
    implementation(libs.xemantic.kotlin.core)
    testImplementation(project(":xemantic-kotlin-data-api-annotations"))
    testImplementation(libs.kotlin.compile.testing)
    testImplementation(libs.kotlin.compile.testing.ksp)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.xemantic.kotlin.test)
}
