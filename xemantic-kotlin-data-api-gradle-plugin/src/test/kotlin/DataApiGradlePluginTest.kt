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

// only ever configured, never built with: these tests have no Android SDK to count on
private const val ANDROID_PLUGIN_VERSION = "9.5.3"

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
    fun `should pick up an edited default value in an incremental build`() {
        // given: the default is evaluated by the class, whose file is the one that changes,
        // and not by the builder, which incremental compilation leaves as it was
        val project = jvmProject().apply {
            file("src/main/kotlin/Person.kt", person(age = 1))
            file("src/main/kotlin/Main.kt", MAIN_WITH_DEFAULTS)
        }
        project.build("run")
        project.file("src/main/kotlin/Person.kt", person(age = 2))

        // when
        val result = project.build("run")

        // then
        assert("Person(name=Alice, age=2)" in result.output)
    }

    @Test
    fun `should build incrementally once a class joins a package`() {
        // given: the builder of the new class brings a top-level `copy`, which has the
        // builders already in the package recompiled without the classes they build
        val project = jvmProject().apply { file("src/main/kotlin/Person.kt", person(age = 1)) }
        project.build("run")
        project.file("src/main/kotlin/Local.kt", LOCAL)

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
    fun `should let the sources jar of a multiplatform project wait for the generated sources`() {
        // given
        // every reader of commonMain reads the generated directory too, not only the compilations
        // — the sources jar of a published library first of all — and Gradle fails the build
        // over a reader that was not told which task writes it
        val project = multiplatformProject(targets = "jvm(); js { nodejs() }")

        // then
        project.build("sourcesJar", "jvmSourcesJar", "compileKotlinJvm")
    }

    @Test
    fun `should let the sources jar of a single target project wait for the generated sources`() {
        // given
        val project = multiplatformProject(targets = "jvm()")

        // then
        project.build("sourcesJar", "jvmSourcesJar", "compileKotlinJvm")
    }

    @Test
    fun `should generate the DSL for a single target where KSP isolates projects`() {
        // given
        // isolating projects, KSP makes its task depend on whatever builds the source sets
        // it reads — and the generated directory is in commonMain, written by that very task
        val project = multiplatformProject(targets = "jvm()").apply {
            file("gradle.properties", "ksp.project.isolation.enabled=true")
        }

        // then
        project.build("sourcesJar", "compileKotlinJvm")
    }

    @Test
    fun `should explain a multiplatform class the symbol processor does not reach`() {
        // given
        // the processor makes one pass, over commonMain, while the compiler plugin runs on
        // every compilation and lowers the constructors of a class wherever it is declared
        val project = multiplatformProject(targets = "jvm(); js { nodejs() }").apply {
            file("src/jvmMain/kotlin/Local.kt", LOCAL)
        }

        // when
        val result = project.buildAndFail("compileKotlinJvm")

        // then
        assert(
            "'@DataApi' generates the builder DSL of 'Local' with a symbol processor, but " +
                "there is no 'LocalBuilder'" in result.output
        )
    }

    @Test
    fun `should explain a class of the single target the symbol processor does not generate for`() {
        // given
        // with a single target the processor does see the class, on the compilation of that
        // target — and everything it generates goes into commonMain, which does not
        val project = multiplatformProject(targets = "jvm()").apply {
            file("src/jvmMain/kotlin/Local.kt", LOCAL)
        }

        // when
        val result = project.buildAndFail("compileKotlinJvm")

        // then
        assert(
            "'@DataApi' generates the builder DSL of 'Local' with a symbol processor, but " +
                "there is no 'LocalBuilder'" in result.output
        )
        assert("Unresolved reference" !in result.output)
    }

    @Test
    fun `should generate the DSL for the tests of a JVM project`() {
        // given
        val project = jvmProject().apply {
            file(
                "src/test/kotlin/Fixture.kt",
                """
                package sample
                
                import com.xemantic.kotlin.data.api.DataApi
                
                @DataApi
                class Fixture(val id: String)
                
                fun fixture(): Fixture = Fixture { id = "1" }
                """.trimIndent()
            )
        }

        // then
        project.build("compileTestKotlin")
    }

    @Test
    fun `should generate the DSL for the test fixtures of a JVM project`() {
        // given
        // any source set gets a compilation of its own, which the compiler plugin runs on, and
        // so has to get the symbol processor too
        val project = jvmProject(plugins = "$ksp\n`java-test-fixtures`").apply {
            file(
                "src/testFixtures/kotlin/Fixture.kt",
                """
                package sample
                
                import com.xemantic.kotlin.data.api.DataApi
                
                @DataApi
                class Fixture(val id: String)
                
                fun fixture(): Fixture = Fixture { id = "1" }
                """.trimIndent()
            )
        }

        // then
        project.build("compileTestFixturesKotlin")
    }

    @Test
    fun `should keep the DSL scope of a library for the modules depending on it`() {
        // given
        // a builder is public API annotated with @DataApiDsl, and it is that annotation being a
        // @DslMarker which keeps an outer builder's property out of a nested block — as long
        // as the module compiling the call site can see the annotation class
        val project = ConsumerProject(
            settings = """include(":library", ":app")""",
            // declared once, for both modules to apply: a Kotlin plugin loaded per module is
            // a configuration error of its own
            buildScript = """
                plugins {
                    kotlin("jvm") version "$KOTLIN_VERSION" apply false
                    $ksp apply false
                    $plugin apply false
                }
            """.trimIndent()
        ).apply {
            file(
                "library/build.gradle.kts",
                """
                plugins {
                    kotlin("jvm")
                    id("com.google.devtools.ksp")
                    id("com.xemantic.kotlin.data.api")
                }
                """.trimIndent()
            )
            file(
                "library/src/main/kotlin/Company.kt",
                """
                package sample
                
                import com.xemantic.kotlin.data.api.DataApi
                
                @DataApi
                class Address(val city: String)
                
                @DataApi
                class Company(val name: String, val headquarters: Address)
                """.trimIndent()
            )
            file(
                "app/build.gradle.kts",
                """
                plugins {
                    kotlin("jvm")
                }
                dependencies {
                    implementation(project(":library"))
                }
                """.trimIndent()
            )
            file(
                "app/src/main/kotlin/Main.kt",
                """
                package app
                
                import sample.Address
                import sample.Company
                
                fun company(): Company = Company {
                    headquarters = Address {
                        city = "Berlin"
                        name = "oops"
                    }
                }
                """.trimIndent()
            )
        }

        // when
        val result = project.buildAndFail(":app:compileKotlin")

        // then
        assert(
            "'var name: String?' cannot be called in this context with an implicit receiver"
                in result.output
        )
    }

    @Test
    fun `should build a class with no required property without a block in another module`() {
        // given
        // inside its own module such a call may as well resolve to the constructor, which is
        // `internal` there; in another module only the factory is left, and for a nested class
        // it has to be reached past a constructor that fits the call but cannot be seen. A
        // top-level class with a single defaulted property is the one whose factory takes no
        // default block, being ambiguous with the constructor inside the module otherwise
        val project = ConsumerProject(
            settings = """include(":library", ":app")""",
            buildScript = """
                plugins {
                    kotlin("jvm") version "$KOTLIN_VERSION" apply false
                    $ksp apply false
                    $plugin apply false
                }
            """.trimIndent()
        ).apply {
            file(
                "library/build.gradle.kts",
                """
                plugins {
                    kotlin("jvm")
                    id("com.google.devtools.ksp")
                    id("com.xemantic.kotlin.data.api")
                }
                """.trimIndent()
            )
            file(
                "library/src/main/kotlin/Retry.kt",
                """
                package sample
                
                import com.xemantic.kotlin.data.api.DataApi
                
                @DataApi
                class Retry(val attempts: Int = 3, val delayMillis: Long? = null)
                
                class Client {
                
                    @DataApi
                    class Options(val timeoutSeconds: Int = 30)
                
                    companion object
                
                }
                
                @DataApi
                class Timeout(val seconds: Int = 30)
                
                fun defaults(): List<Any> = listOf(Retry(), Client.Options(), Timeout())
                """.trimIndent()
            )
            file(
                "app/build.gradle.kts",
                """
                plugins {
                    kotlin("jvm")
                }
                dependencies {
                    implementation(project(":library"))
                }
                """.trimIndent()
            )
            file(
                "app/src/main/kotlin/Main.kt",
                """
                package app
                
                import sample.Client
                import sample.Options
                import sample.Retry
                import sample.Timeout
                
                fun retry(): Retry = Retry()
                
                fun timeout(): Timeout = Timeout { }
                
                fun options(): Client.Options = Client.Options()
                """.trimIndent()
            )
        }

        // then
        project.build(":app:compileKotlin")
    }

    @Test
    fun `should explain a multiplatform project whose only target is Android`() {
        // given
        // KSP has no single task for an Android target to hand the processor to, so the
        // builders of commonMain would silently never exist
        val project = ConsumerProject(
            buildScript = """
                plugins {
                    kotlin("multiplatform") version "$KOTLIN_VERSION"
                    id("com.android.kotlin.multiplatform.library") version "$ANDROID_PLUGIN_VERSION"
                    $ksp
                    $plugin
                }
                kotlin {
                    androidLibrary {
                        namespace = "sample"
                        compileSdk = 36
                    }
                }
            """.trimIndent()
        ).apply {
            // a daemon of its own: the Android plugin does not fit into the metaspace of the
            // one the other tests share, which then takes them all down with it
            file("gradle.properties", "org.gradle.jvmargs=-XX:MaxMetaspaceSize=1g")
            file("src/commonMain/kotlin/Person.kt", PERSON)
        }

        // when
        val result = project.buildAndFail("help")

        // then
        assert(
            "does not support a multiplatform project whose only target is Android, which " +
                "project ':' is" in result.output
        )
    }

    @Test
    fun `should wire the toolchain into an Android project using the built-in Kotlin`() {
        // given
        // the Android Gradle plugin compiles Kotlin itself since 9.0, with no Kotlin plugin
        // applied for this one to wait for
        val project = ConsumerProject(
            buildScript = """
                plugins {
                    id("com.android.library") version "$ANDROID_PLUGIN_VERSION"
                    $ksp
                    $plugin
                }
                android {
                    namespace = "sample"
                    compileSdk = 36
                }
                tasks.register("wiring") {
                    val wired = listOf(
                        "api", "ksp", "kspTest", "kspPluginClasspath",
                        "kotlinCompilerPluginClasspathDebug"
                    ).associateWith { name ->
                        configurations[name].allDependencies.map { it.name }
                            .filter { it.startsWith("xemantic-kotlin-data-api") }
                    }
                    doLast { wired.forEach { (name, artifacts) -> println("${'$'}name=${'$'}artifacts") } }
                }
            """.trimIndent()
        ).apply {
            // a daemon of its own, as for the other project applying the Android plugin
            file("gradle.properties", "org.gradle.jvmargs=-XX:MaxMetaspaceSize=1g")
        }

        // when
        val result = project.build("wiring", "-q")

        // then
        val wiring = result.output.lines().filter { "=[" in it }
        assert(
            wiring == listOf(
                "api=[xemantic-kotlin-data-api-annotations]",
                "ksp=[xemantic-kotlin-data-api-ksp]",
                "kspTest=[xemantic-kotlin-data-api-ksp]",
                // a classpath of KSP's own, however much it is named like the two above
                "kspPluginClasspath=[]",
                "kotlinCompilerPluginClasspathDebug=[xemantic-kotlin-data-api-compiler-plugin]"
            )
        )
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

private fun person(age: Int) = """
    package sample
    
    import com.xemantic.kotlin.data.api.DataApi
    
    @DataApi
    public class Person(public val name: String, public val age: Int? = $age)
""".trimIndent()

private const val MAIN_WITH_DEFAULTS = """
    package sample
    
    public fun main() {
        println(Person { name = "Alice" })
    }
""".trimIndent()

private const val MAIN = """
    package sample
    
    public fun main() {
        println(Person { name = "Alice" }.copy { age = 42 })
    }
""".trimIndent()

private const val LOCAL = """
    package sample
    
    import com.xemantic.kotlin.data.api.DataApi
    
    @DataApi
    public class Local(public val path: String)
""".trimIndent()
