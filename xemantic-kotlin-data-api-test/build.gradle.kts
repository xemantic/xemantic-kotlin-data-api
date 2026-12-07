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

import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

// End-to-end consumer module for the @DataApi toolchain. Not published. It wires the toolchain
// the way DataApiGradlePlugin does for a real consumer, but with project dependencies, so that the
// build exercises the in-repo modules directly across every target:
//  - the annotations, on commonMain,
//  - the symbol processor, in a single generation pass over the common code,
//  - the compiler plugin, on every compilation's compiler-plugin classpath.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.plugin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.dokka)
    id("xemantic.data.api.convention")
}

kotlin {

    jvm()

    js {
        browser()
        nodejs()
    }

    wasmJs {
        browser()
        nodejs()
        d8()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmWasi {
        wasmtime()
    }

    // native, see https://kotlinlang.org/docs/native-target-support.html
    // tier 1
    macosArm64()
    iosSimulatorArm64()
    iosArm64()

    // tier 2
    linuxX64()
    linuxArm64()
    watchosSimulatorArm64()
    watchosArm64()
    tvosSimulatorArm64()
    tvosArm64()

    // tier 3
    mingwX64()
    watchosDeviceArm64()
    iosX64()

    sourceSets {

        commonMain {
            // KSP writes the builders here; the source set has to be told about it
            kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/metadata/commonMain/kotlin"))
            dependencies {
                implementation(project(":xemantic-kotlin-data-api-annotations"))
                // the @DataApi and the kotlinx.serialization compiler plugins both want to
                // contribute a companion object to the same class, which is the interop this
                // module has to keep exercising
                implementation(libs.kotlinx.serialization.json)
                // the serializer of a bag of additional properties, wrapped around a @DataApi class
                implementation(project(":xemantic-kotlin-data-api-json"))
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.xemantic.kotlin.test)
            }
        }

        jvmTest {
            dependencies {
                implementation(libs.kotlin.reflect)
            }
        }

    }

}

dependencies {
    // a single generation pass over the metadata (common) compilation, rather than one per target,
    // which is what puts the generated builders into commonMain
    add("kspCommonMainMetadata", project(":xemantic-kotlin-data-api-ksp"))
    // one compiler-plugin classpath configuration is created per target/compilation
    configurations
        .matching { it.name.startsWith("kotlinCompilerPluginClasspath") }
        .configureEach {
            add(name, project(":xemantic-kotlin-data-api-compiler-plugin"))
        }
}

// Every compilation waits for the single generation pass. So do the *other* KSP tasks: the KSP
// plugin creates one per compilation even though only `kspCommonMainMetadata` has a processor, and
// each of them reads commonMain — which now contains a generated directory, so Gradle fails
// validation on the undeclared dependency until they are told about it too. The same goes for every
// other reader of commonMain: a sources jar, and Dokka.
val kspCommonMain = "kspCommonMainKotlinMetadata"

tasks.withType<KotlinCompilationTask<*>>().configureEach {
    if (name != kspCommonMain) dependsOn(kspCommonMain)
}

tasks.matching {
    it.name != kspCommonMain && (
        it.name.startsWith("ksp") ||
            it.name.endsWith("ourcesJar") ||
            it.name.startsWith("dokkaGenerate")
        )
}.configureEach {
    dependsOn(kspCommonMain)
}

// Dokka leaves everything under build/generated out by default, which here is exactly what is
// worth documenting: the builders are the place a property's KDoc is meant to end up
dokka {
    dokkaSourceSets.configureEach {
        suppressGeneratedFiles.set(false)
    }
}

// skip tests which require XCode components to be installed
tasks {
    named("tvosSimulatorArm64Test") { enabled = false }
    named("watchosSimulatorArm64Test") { enabled = false }
}
