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

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.dsl.ExplicitApiMode
import org.jetbrains.kotlin.gradle.dsl.KotlinBaseExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.KotlinSourceSetContainer
import org.jetbrains.kotlin.gradle.plugin.KotlinTargetsContainer
import org.jetbrains.kotlin.gradle.plugin.SubpluginArtifact
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import java.io.File
import java.net.URLEncoder

private const val GROUP = "com.xemantic.kotlin"
private const val COMPILER_PLUGIN_ARTIFACT = "xemantic-kotlin-data-api-compiler-plugin"
private const val SYMBOL_PROCESSOR_ARTIFACT = "xemantic-kotlin-data-api-ksp"
private const val ANNOTATIONS_ARTIFACT = "xemantic-kotlin-data-api-annotations"

private const val DATA_API_PLUGIN_ID = "com.xemantic.kotlin.data.api"

private const val KSP_PLUGIN_ID = "com.google.devtools.ksp"

private const val KSP_EXTENSION_NAME = "ksp"

// both must match the options the symbol processor reads, its own constants of the same names;
// the second holds the absolute directories of commonMain, each URL-encoded, separated by ':'
private const val EXPLICIT_API_OPTION = "com.xemantic.kotlin.data.api.explicitApi"
private const val COMMON_MAIN_OPTION = "com.xemantic.kotlin.data.api.commonMain"

// the single generation pass over the metadata (common) compilation, which is what puts the
// generated builders into commonMain rather than into one copy per target
private const val KSP_COMMON_MAIN_TASK = "kspCommonMainKotlinMetadata"

private const val KSP_COMMON_MAIN_SOURCES = "generated/ksp/metadata/commonMain/kotlin"

private const val KOTLIN_JVM_PLUGIN_ID = "org.jetbrains.kotlin.jvm"
private const val KOTLIN_ANDROID_PLUGIN_ID = "org.jetbrains.kotlin.android"
private const val KOTLIN_MPP_PLUGIN_ID = "org.jetbrains.kotlin.multiplatform"

private val SUPPORTED_KOTLIN_PLUGIN_IDS = listOf(
    KOTLIN_JVM_PLUGIN_ID,
    KOTLIN_ANDROID_PLUGIN_ID,
    KOTLIN_MPP_PLUGIN_ID
)

// The Kotlin built into the Android Gradle plugin since 9.0, which takes the place of
// 'org.jetbrains.kotlin.android' — applying that one is an error there — and has no plugin id
// to be waited for: the Android plugin applies this class of the Kotlin Gradle plugin instead.
// Known by its name, since naming the class would be naming a type of the Kotlin Gradle plugin
private const val BUILT_IN_KOTLIN_PLUGIN = "org.jetbrains.kotlin.gradle.plugin.KotlinBaseApiPlugin"

private const val ANDROID_PLUGIN_ID = "com.android.base"

/** Whether this is the plugin the Android Gradle plugin applies for the Kotlin built into it. */
private fun Plugin<*>.isBuiltInKotlin(): Boolean =
    // Gradle instantiates a plugin as a generated subclass of the one it was asked for
    generateSequence<Class<*>>(javaClass) { it.superclass }.any { it.name == BUILT_IN_KOTLIN_PLUGIN }

/**
 * Wires the `@DataApi` toolchain into a project: the annotations, the symbol processor writing
 * the builder DSL as source, and the compiler plugin completing it.
 */
// instantiated reflectively by Gradle from the plugin descriptor, not referenced in code
@Suppress("unused")
class DataApiGradlePlugin : Plugin<Project> {

    // Nothing in this class may name a type of the Kotlin Gradle plugin: it is compiled against
    // one the consumer is expected to supply, and in a project applying no Kotlin plugin a mere
    // supertype from it turns the explanation below into a bare NoClassDefFoundError. Everything
    // that needs those types lives in DataApiCompilerPluginSupport, loaded only once a Kotlin
    // plugin is there.
    override fun apply(target: Project) {
        var kotlinApplied = false
        SUPPORTED_KOTLIN_PLUGIN_IDS.forEach { id ->
            target.pluginManager.withPlugin(id) {
                kotlinApplied = true
                target.plugins.apply(DataApiCompilerPluginSupport::class.java)
            }
        }
        // the Android plugin applies the Kotlin built into it ahead of the plugin this id
        // stands for, so it is there by now if it is going to be — and it is looked for rather
        // than waited for, a plugin not being something to apply from a callback of the plugin
        // collection
        target.pluginManager.withPlugin(ANDROID_PLUGIN_ID) {
            if (target.plugins.any { it.isBuiltInKotlin() }) {
                kotlinApplied = true
                target.plugins.apply(DataApiCompilerPluginSupport::class.java)
            }
        }
        target.afterEvaluate {
            check(kotlinApplied) {
                "The '$DATA_API_PLUGIN_ID' plugin requires one of the following plugins to be " +
                    "applied to project '${target.path}': " +
                    SUPPORTED_KOTLIN_PLUGIN_IDS.joinToString { "'$it'" } +
                    ", or the Android Gradle plugin with the Kotlin built into it"
            }
            // the builder DSL is source a symbol processor writes, and this plugin cannot apply
            // KSP on the consumer's behalf: which KSP goes with their Kotlin is theirs to pick
            check(target.pluginManager.hasPlugin(KSP_PLUGIN_ID)) {
                "The '$DATA_API_PLUGIN_ID' plugin requires the '$KSP_PLUGIN_ID' plugin to be " +
                    "applied to project '${target.path}': the builder DSL of a '@DataApi' class " +
                    "is generated by a symbol processor"
            }
        }
    }

}

/**
 * The half of the plugin talking to the Kotlin Gradle plugin, applied by [DataApiGradlePlugin] as
 * soon as the project applies one.
 */
class DataApiCompilerPluginSupport : KotlinCompilerPluginSupportPlugin {

    override fun apply(target: Project) {
        // `api`, not `implementation`: a generated builder is annotated with them, and is public
        // API whenever the class is. A module depending on this one has to see @DataApiDsl to
        // know it is a @DslMarker, or the property of an outer builder silently resolves inside
        // a nested block
        fun wireAnnotations(configuration: String) {
            target.dependencies.add(configuration, artifact(ANNOTATIONS_ARTIFACT))
        }
        target.pluginManager.withPlugin(KOTLIN_JVM_PLUGIN_ID) { wireAnnotations("api") }
        target.pluginManager.withPlugin(KOTLIN_ANDROID_PLUGIN_ID) { wireAnnotations("api") }
        target.pluginManager.withPlugin(KOTLIN_MPP_PLUGIN_ID) {
            wireAnnotations("commonMainApi")
        }
        // the Kotlin built into the Android Gradle plugin, which comes with none of the ids
        // above, and is already there when it is what this plugin was applied for
        if (target.plugins.any { it.isBuiltInKotlin() }) {
            target.configurations.matching { it.name == "api" }.configureEach {
                it.dependencies.addAllLater(
                    target.provider {
                        // a multiplatform project has its annotations in commonMain
                        if (target.pluginManager.hasPlugin(KOTLIN_MPP_PLUGIN_ID)) emptyList()
                        else listOf(target.dependencies.create(artifact(ANNOTATIONS_ARTIFACT)))
                    }
                )
            }
        }
        // whichever of the two is applied first: a Kotlin plugin is there by now, and this runs
        // as soon as KSP is too — in time for KSP, which decides what to run from the dependencies
        // its configurations hold once the project is evaluated
        target.pluginManager.withPlugin(KSP_PLUGIN_ID) { target.wireSymbolProcessor() }
    }

    override fun isApplicable(kotlinCompilation: KotlinCompilation<*>): Boolean = true

    override fun getCompilerPluginId(): String = DATA_API_PLUGIN_ID

    override fun getPluginArtifact(): SubpluginArtifact = SubpluginArtifact(
        groupId = GROUP,
        artifactId = COMPILER_PLUGIN_ARTIFACT,
        version = DATA_API_VERSION
    )

    override fun applyToCompilation(
        kotlinCompilation: KotlinCompilation<*>
    ): Provider<List<SubpluginOption>> =
        kotlinCompilation.target.project.provider { emptyList() }

}

private fun artifact(name: String): String = "$GROUP:$name:${DATA_API_VERSION}"

/**
 * Hands an option to the symbol processor.
 *
 * As a *provider*, because what it says is decided by a build script that runs after this plugin
 * is applied; one that always has a value, because KSP keeps its arguments in a `MapProperty`,
 * which a single absent entry makes absent as a whole; and through reflection, because this
 * plugin does not compile against KSP's.
 */
private fun Project.kspArgument(name: String, value: Provider<String>) {
    val ksp = extensions.getByName(KSP_EXTENSION_NAME)
    ksp.javaClass
        .getMethod("arg", String::class.java, Provider::class.java)
        .invoke(ksp, name, value)
}

/**
 * Tells the symbol processor whether the module is in explicit API mode, which decides whether
 * the generated declarations spell out `public`.
 */
private fun Project.wireExplicitApi() {
    kspArgument(
        EXPLICIT_API_OPTION,
        provider {
            val mode = (extensions.findByName("kotlin") as? KotlinBaseExtension)?.explicitApi
            (mode != null && mode != ExplicitApiMode.Disabled).toString()
        }
    )
}

/**
 * Tells the symbol processor where `commonMain` is, the one source set it generates for.
 *
 * With several targets it sees nothing else anyway. With a single one it runs on that target's
 * compilation, the source set of the target included, and what it generates is moved into
 * `commonMain` — from where a class of the target is an unresolved reference in a file its
 * author cannot edit. Left alone instead, such a class is reported by the compiler plugin as
 * having no builder, which is what happens to it with several targets.
 */
private fun Project.wireCommonMain() {
    val directories = provider {
        (extensions.findByName("kotlin") as? KotlinSourceSetContainer)
            ?.sourceSets
            ?.findByName("commonMain")
            ?.kotlin
            ?.srcDirs
            .orEmpty()
            .toList()
    }
    val ksp = extensions.getByName(KSP_EXTENSION_NAME)
    ksp.javaClass
        .getMethod("arg", CommandLineArgumentProvider::class.java)
        .invoke(ksp, CommonMainArgument(directories, projectDir))
}

/**
 * The directories of `commonMain`, handed to the symbol processor as the absolute paths it
 * compares the files it is given against — anything less is a guess: a directory matched by its
 * path relative to the project is also found in the middle of an unrelated path, that of another
 * source set or of the checkout itself.
 *
 * Which is why this is an argument *provider* and not an option like the other: an absolute path
 * among the inputs of a KSP task would be a build cache miss on every other checkout, and here
 * the argument is no input at all, the task being told the [locations] instead.
 */
internal class CommonMainArgument(
    private val directories: Provider<List<File>>,
    private val projectDirectory: File
) : CommandLineArgumentProvider {

    /** Where the directories are, relative to the project wherever they are inside it. */
    @get:Input
    val locations: Provider<List<String>> = directories.map { directories ->
        directories.map {
            if (it.startsWith(projectDirectory)) {
                it.relativeTo(projectDirectory).invariantSeparatorsPath
            } else it.absolutePath
        }
    }

    // KSP takes an argument only as `name=value` with no whitespace in either, which a path is
    // free to contain — so each is encoded, leaving ':' to separate them as a bonus
    override fun asArguments(): Iterable<String> {
        val paths = directories.get().map { URLEncoder.encode(it.absolutePath, Charsets.UTF_8) }
        return if (paths.isEmpty()) emptyList() else {
            listOf("$COMMON_MAIN_OPTION=${paths.joinToString(":")}")
        }
    }

}

private fun Project.wireSymbolProcessor() {
    wireExplicitApi()
    val processor = artifact(SYMBOL_PROCESSOR_ARTIFACT)
    if (!pluginManager.hasPlugin(KOTLIN_MPP_PLUGIN_ID)) {
        dependencies.add("ksp", processor)
        // any other source set may well declare `@DataApi` classes of its own — the tests, test
        // fixtures, another test suite, an Android variant — and `ksp` alone does not reach
        // them, whatever KSP says about handing it to every compilation: without this, such a
        // compilation reports each of them as having no builder. KSP names a configuration
        // after each source set, and when it creates one is its own business — hence lazily
        val sourceSets = (extensions.findByName("kotlin") as? KotlinSourceSetContainer)?.sourceSets
        sourceSets?.configureEach { sourceSet ->
            val name = "ksp" + sourceSet.name.replaceFirstChar(Char::uppercase)
            configurations.matching { it.name == name }.configureEach {
                it.dependencies.add(dependencies.create(processor))
            }
        }
        // the Kotlin built into the Android Gradle plugin has no Kotlin source sets to go by:
        // there KSP names its configurations after the Android ones, which this plugin cannot
        // ask for without compiling against the Android plugin — so they are told from the
        // classpaths KSP resolves, sharing the prefix, by being nothing but declared on
        if (plugins.any { it.isBuiltInKotlin() }) {
            configurations.matching {
                it.name.startsWith("ksp") && it.name != "ksp" &&
                    !it.isCanBeResolved && !it.isCanBeConsumed
            }.configureEach {
                it.dependencies.add(dependencies.create(processor))
            }
        }
        return
    }
    wireCommonMain()
    dependencies.add("kspCommonMainMetadata", processor)
    // reached through the interfaces of kotlin-gradle-plugin-api rather than through
    // KotlinMultiplatformExtension: that API is all this plugin compiles against — a dependency
    // on the full Kotlin Gradle plugin would be published onto every consumer's buildscript
    // classpath
    val kotlin = extensions.findByName("kotlin")
    // depended on as a *collection* rather than by name: KSP creates the metadata task only for a
    // project with more than one target, and a name that does not resolve fails the whole build
    // rather than the compilation that needed it
    val kspCommonMain = tasks.matching { it.name == KSP_COMMON_MAIN_TASK }
    (kotlin as? KotlinSourceSetContainer)
        ?.sourceSets
        ?.named("commonMain") {
            // a plain directory, and deliberately not one `builtBy` the task writing it: that
            // task reads commonMain itself, and would end up depending on itself
            it.kotlin.srcDir(layout.buildDirectory.dir(KSP_COMMON_MAIN_SOURCES))
        }
    tasks.withType(KotlinCompilationTask::class.java).configureEach {
        if (it.name != KSP_COMMON_MAIN_TASK) it.dependsOn(kspCommonMain)
    }
    // so every other reader of commonMain has to be told one by one, or Gradle fails the build
    // over the undeclared dependency: the KSP tasks of the targets, the sources jars any
    // published library builds, and Dokka once it is asked to document generated sources
    tasks.matching {
        it.name != KSP_COMMON_MAIN_TASK && (
            it.name.startsWith("ksp") ||
                it.name.endsWith("ourcesJar") ||
                it.name.startsWith("dokkaGenerate")
            )
    }.configureEach { it.dependsOn(kspCommonMain) }
    wireSingleTarget(processor)
}

/**
 * Makes a multiplatform project with a **single target** work, where KSP runs no common
 * generation at all — there is no metadata compilation worth one — and the builders of the
 * `@DataApi` classes in `commonMain` would silently never exist.
 *
 * The processor is handed to that one target instead, and what it generates is moved from the
 * target's source set, where KSP registers it, into `commonMain`: common code cannot see a
 * declaration of a platform source set, even in the one compilation both are part of.
 *
 * How many targets there are is known only once the build script has run, and `afterEvaluate` is
 * too late, KSP having looked at its configurations by then — so everything here is lazy,
 * decided when it is asked for.
 */
private fun Project.wireSingleTarget(processor: String) {
    val kotlin = extensions.findByName("kotlin")
    val targets = (kotlin as? KotlinTargetsContainer)?.targets ?: return
    val sourceSets = (kotlin as? KotlinSourceSetContainer)?.sourceSets ?: return
    // the name of the single target, or null when there are several
    val singleTarget = provider {
        targets.singleOrNull { it.platformType != KotlinPlatformType.common }?.name
    }
    // an Android target is the one this cannot be done for: KSP runs there once per build
    // variant, or under a task named after the source set, and never as the one task of the
    // target the rest of this function counts on — the builders would silently not exist
    afterEvaluate {
        val single = targets.singleOrNull { it.platformType != KotlinPlatformType.common }
        check(single?.platformType != KotlinPlatformType.androidJvm) {
            "The '$DATA_API_PLUGIN_ID' plugin does not support a multiplatform project whose " +
                "only target is Android, which project '$path' is: the builder DSL is " +
                "generated in a single pass over 'commonMain', and KSP makes none for such " +
                "a project — declare another target next to it"
        }
    }
    fun String.capitalized() = replaceFirstChar(Char::uppercase)
    val generated = singleTarget.flatMap { target ->
        layout.buildDirectory.dir("generated/ksp/$target/${target}Main/kotlin")
    }
    configurations.matching { it.name.startsWith("ksp") }.configureEach { configuration ->
        configuration.dependencies.addAllLater(
            singleTarget.map { target ->
                if (configuration.name == "ksp${target.capitalized()}") {
                    listOf(dependencies.create(processor))
                } else emptyList()
            }.orElse(emptyList())
        )
    }
    val kspSingleTarget = singleTarget.map { target ->
        tasks.matching { it.name == "kspKotlin${target.capitalized()}" }
    }.orElse(tasks.matching { false })
    sourceSets.configureEach { sourceSet ->
        if (sourceSet.name == "commonMain") {
            // a plain directory here as well, and not one `builtBy` the task writing it: once
            // KSP isolates projects, that task depends on whatever builds the source sets it
            // reads, commonMain among them, and so on itself
            sourceSet.kotlin.srcDir(files(generated.map { listOf(it) }.orElse(emptyList())))
        } else {
            // where KSP registers what it generates depends on whether it isolates projects
            @Suppress("OPT_IN_USAGE")
            listOf(sourceSet.kotlin, sourceSet.generatedKotlin).forEach { sources ->
                sources.exclude { element ->
                    generated.orNull?.asFile?.let { element.file.startsWith(it) } ?: false
                }
            }
        }
    }
    // the target's own compilation waits for its KSP task already; the others reading commonMain
    // have to be told, one by one as with several targets
    tasks.withType(KotlinCompilationTask::class.java).configureEach { task ->
        if (!task.name.startsWith("ksp")) task.dependsOn(kspSingleTarget)
    }
    tasks.matching {
        it.name.endsWith("ourcesJar") || it.name.startsWith("dokkaGenerate")
    }.configureEach { it.dependsOn(kspSingleTarget) }
}
