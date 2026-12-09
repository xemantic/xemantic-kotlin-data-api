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

import com.google.devtools.ksp.getConstructors
import com.google.devtools.ksp.getVisibility
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeAlias
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.google.devtools.ksp.symbol.KSValueParameter
import com.google.devtools.ksp.symbol.Visibility
import com.xemantic.kotlin.core.text.unaryPlus
import java.net.URLDecoder

/** The fully qualified name of the annotation this processor acts on. */
internal const val DATA_API_ANNOTATION = "com.xemantic.kotlin.data.api.DataApi"

/**
 * The KSP option listing the source directories of `commonMain` in a multiplatform project —
 * absent anywhere else.
 *
 * Everything this processor generates there ends up in `commonMain`, including, in a project
 * with a single target, what it generates for a class of that target's own source set — which
 * `commonMain` cannot see, so the generated file would not compile. With this option the
 * processor generates only for the classes declared under one of these directories.
 *
 * The directories are absolute, each URL-encoded — KSP takes no whitespace in an option handed
 * over the way this one is — and separated by `:`. Absolute, because a file is known by an
 * absolute path and nothing else, and a relative directory looked for inside it is also found
 * where it does not start: in the path of another source set, or of the checkout.
 */
internal const val COMMON_MAIN_OPTION = "com.xemantic.kotlin.data.api.commonMain"

class DataApiProcessorProvider : SymbolProcessorProvider {

    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor =
        DataApiProcessor(environment)

}

/**
 * Generates the builder DSL of every `@DataApi` class: a top-level `<Name>Builder`, a top-level
 * factory function named after the class, and a `copy` extension.
 *
 * The builder is a *sibling* of the annotated class rather than nested in it, because a
 * symbol processor can only add new declarations, never members to an existing class. Being real
 * source rather than synthesized declarations is the point: the IDE indexes it with no plugin of
 * its own, and — the reason for the whole arrangement — every property can carry the KDoc its
 * author wrote, which the compiler could never have handed to a consumer, Kotlin metadata having
 * nowhere to put documentation.
 *
 * What the file looks like is in `DataApiSource.kt`, written as the text it produces.
 */
class DataApiProcessor(
    private val environment: SymbolProcessorEnvironment
) : SymbolProcessor {

    /**
     * The classes the last round put off, each with the property whose type did not resolve —
     * see [unresolvedProperty].
     */
    private var deferred: List<Pair<KSClassDeclaration, String>> = emptyList()

    override fun process(resolver: Resolver): List<KSAnnotated> {
        val unresolved = mutableListOf<Pair<KSClassDeclaration, String>>()
        resolver
            // in depth, so that a local class is reached and rejected rather than silently skipped
            .getSymbolsWithAnnotation(DATA_API_ANNOTATION, inDepth = true)
            .filterIsInstance<KSClassDeclaration>()
            .filter { it.isInCommonMain() }
            .forEach { declaration ->
                val violation = declaration.dataApiViolation { resolver.declares(declaration, it) }
                    ?: declaration.builderClashViolation(resolver)
                val unresolvedProperty = declaration.unresolvedProperty()
                when {
                    // reported *and* skipped: generation runs long before anything reads a
                    // diagnostic, so a half-generated unsupported class buries the one message
                    // the user needs
                    violation != null -> environment.logger.error(violation, declaration)
                    unresolvedProperty != null -> unresolved += declaration to unresolvedProperty
                    else -> declaration.generate(resolver)
                }
            }
        deferred = unresolved
        return unresolved.map { it.first }
    }

    /**
     * A class still deferred when processing ends is one whose property type nothing generated.
     * It is reported rather than left without a builder, for which the compiler plugin would
     * blame the source set.
     */
    override fun finish() {
        deferred.forEach { [declaration, property] ->
            environment.logger.error(
                "'@DataApi' cannot generate the builder of " +
                    "'${declaration.simpleName.asString()}', the type of '$property' not " +
                    "being one it can resolve",
                declaration
            )
        }
    }

    /**
     * The first primary constructor property whose type does not resolve, or `null` when all do.
     *
     * A type another symbol processor generates does not exist before that processor's round
     * completes. A builder written now would spell it as the error it is, in a file its author
     * cannot edit, so the class is handed back to be processed again once the type is there.
     */
    private fun KSClassDeclaration.unresolvedProperty(): String? =
        primaryConstructor?.parameters
            ?.firstOrNull { it.type.resolve().isUnresolved() }
            ?.name?.asString()

    private fun KSType.isUnresolved(): Boolean =
        isError || arguments.any { it.type?.resolve()?.isUnresolved() == true }

    /**
     * Whether this class is declared in one of the directories of [COMMON_MAIN_OPTION], or the
     * option is not there to ask.
     *
     * A class that is not is left alone *silently*: the compiler plugin reports every
     * `@DataApi` class with no builder, and says the same thing about this one as about a class
     * the processor never got to see at all.
     */
    private fun KSClassDeclaration.isInCommonMain(): Boolean {
        val roots = environment.options[COMMON_MAIN_OPTION]
            ?.split(':')
            ?.filter { it.isNotEmpty() }
            ?.map { URLDecoder.decode(it, Charsets.UTF_8).normalized() }
        if (roots.isNullOrEmpty()) return true
        val path = containingFile?.filePath?.normalized() ?: return true
        return roots.any { path.startsWith("$it/") }
    }

    private fun String.normalized(): String = replace('\\', '/').trimEnd('/')

    private fun KSClassDeclaration.generate(resolver: Resolver) {
        val packageName = packageName.asString()
        val model = DataApiClass(
            declaration = this,
            explicitApi = environment.options[EXPLICIT_API_OPTION].toBoolean(),
            imports = Imports(packageName) { resolver.declares(this, it) },
            emptyCallTaken = isEmptyCallTaken(resolver)
        )
        environment.codeGenerator
            .createNewFile(
                dependencies = Dependencies(
                    aggregating = false,
                    sources = listOfNotNull(containingFile).toTypedArray()
                ),
                packageName = packageName,
                fileName = model.builderName
            )
            .writer()
            .use { it.write(model.source()) }
    }

}

/** Whether the package of [sibling] declares a class of the given simple name. */
private fun Resolver.declares(sibling: KSClassDeclaration, simpleName: String): Boolean {
    val pkg = sibling.packageName.asString()
    // the root package has no name to put a dot after
    val name = getKSNameFromString(if (pkg.isEmpty()) simpleName else "$pkg.$simpleName")
    return getClassDeclarationByName(name) != null
}

/**
 * Everything the generated file needs to know about one `@DataApi` class, resolved once, with
 * every type already spelled the way the file will write it.
 *
 * The type parameters are mirrored onto the builder — a sibling class cannot use the annotated
 * class's own — bounds included, so `<T : Comparable<T>>` is carried across.
 */
internal class DataApiClass(
    val declaration: KSClassDeclaration,
    explicitApi: Boolean,
    val imports: Imports,
    /** Whether a call with no arguments already means something — see [isEmptyCallTaken]. */
    emptyCallTaken: Boolean = false
) {

    /** `public`, where the module's explicit API mode asks for it to be spelled out — see [EXPLICIT_API_OPTION]. */
    val public: String = if (explicitApi) "public " else ""

    val packageName: String = declaration.packageName.asString()

    val name: String = declaration.simpleName.asString()

    /** The name within the package, `Outer.Inner` for a nested class: what a KDoc link names. */
    val relativeName: String = declaration.relativeName

    val builderName: String = declaration.builderName

    init {
        // claimed before any property type is rendered, so that the names the templates spell
        // out are the ones a clashing user type has to give way to
        declaration.typeParameters.forEach { imports.reserve(it.name.asString()) }
        imports.nameOf(packageName, relativeName)
        imports.nameOf(packageName, builderName)
        listOf("DataApiBuilder", "DataApiDsl", "generatedByCompilerPlugin").forEach {
            imports.nameOf(ANNOTATIONS_PACKAGE, it)
        }
        // the annotations included: a class called `OptIn` would otherwise take the name, and
        // the opt-ins of the generated file resolve to it
        listOf("Unit", "OptIn", "Suppress", "Deprecated", "DeprecationLevel", "ReplaceWith")
            .forEach { imports.nameOf("kotlin", it) }
    }

    /**
     * The type parameters as declared, `<T : Comparable<T>, V>`, with a leading space for where a
     * function puts them, or empty. Variance is dropped: the builder both reads and writes each.
     */
    val typeParameters: String = declaration.typeParameters.source { it.sourceWithBound() }

    /** The type parameters as arguments, `<T, V>`, or empty. */
    val typeArguments: String = declaration.typeParameters.source { it.name.asString().escaped() }

    /** The bounds of a type parameter declaring more than one, as a `where` clause, or empty. */
    val whereClause: String = declaration.typeParameters
        .flatMap { parameter ->
            val bounds = parameter.explicitBounds()
            if (bounds.size < 2) emptyList()
            else bounds.map { "${parameter.name.asString().escaped()} : $it" }
        }
        .let { if (it.isEmpty()) "" else " where ${it.joinToString()}" }

    /** The annotated type as the generated file refers to it, `Response<T>` rather than `Response`. */
    val classType: String = imports.nameOf(packageName, relativeName) + typeArguments

    /**
     * What the factory of a nested class extends, followed by the dot — `Outer.Companion.` — or
     * empty for a top-level class, whose factory is a plain function.
     */
    val factoryReceiver: String = declaration.factoryHost()
        ?.let { "${imports.nameOf(packageName, it.relativeName)}." }
        .orEmpty()

    val builderType: String = builderName.escaped() + typeArguments

    /**
     * What the code around the class opted into: the `@OptIn` of the class, of every class it is
     * nested in, of its file, and of its primary constructor and the parameters of it.
     *
     * A generated file refers to everything the class refers to, a property type behind an
     * opt-in marker included, and its author cannot edit it to opt in.
     *
     * A marker another file cannot name is left out: it guards nothing a builder could refer
     * to, and a file opting into it for the sake of its other declarations would otherwise
     * have every builder it generates fail to compile.
     */
    private val optedInto: List<KSDeclaration> = run {
        val constructor = declaration.primaryConstructor
        val annotated: List<KSAnnotated> = buildList {
            addAll(this@run.declaration.enclosingChain())
            addAll(listOfNotNull(this@run.declaration.containingFile, constructor))
            addAll(constructor?.parameters.orEmpty())
        }
        annotated
            .asSequence()
            .flatMap { it.annotations }
            .filter { it.isAnnotation("kotlin.OptIn") }
            .flatMap { it.arguments.flatMap { argument -> argument.value.asTypes() } }
            .map { it.declaration }
            .filterNot { it.isOutOfReach() }
            .toList()
    }

    /**
     * The opt-in markers the class, a class it is nested in, or its primary constructor is
     * annotated with: a builder of an experimental class is as experimental as the class.
     */
    private val markers: List<KSDeclaration> = declaration.optInMarkers()

    /** The opt-ins of the builder class, one annotation per line, or empty — see [optIns]. */
    val classOptIns: String = optIns(target = "CLASS")

    /** The opt-ins of the factory function and of `copy`, likewise. */
    val functionOptIns: String = optIns(target = "FUNCTION")

    /**
     * The opt-ins a generated declaration of the given annotation [target] repeats.
     *
     * A marker is repeated as itself only where it can be written — on a target it allows, and
     * with no arguments to supply. Anywhere else the declaration opts into it instead, which
     * keeps the file compiling, at the price of that one declaration not passing the
     * requirement on to its callers.
     */
    private fun optIns(
        target: String,
        markers: List<KSDeclaration> = this.markers,
        optedInto: List<KSDeclaration> = this.optedInto,
        indent: String = ""
    ): String = buildString {
        val [repeated, optedIntoInstead] = markers.partition { it.isApplicableBareTo(target) }
        val optIns = (optedInto + optedIntoInstead).map { imports.nameOf(it) }.distinct()
        if (optIns.isNotEmpty()) {
            +"$indent@OptIn(${optIns.joinToString { "$it::class" }})\n"
        }
        repeated.map { imports.nameOf(it) }.distinct().forEach { +"$indent@$it\n" }
    }

    /**
     * The deprecation of the class, or of the nearest class it is nested in, to be repeated on
     * the factory, on `copy` and on the builder: a call site names those, never the class, and
     * would otherwise go on constructing a deprecated class with no warning.
     *
     * The replacement is not carried over. It names what to write instead of the class, which
     * is not what to write instead of a call of its factory.
     */
    val deprecation: String = declaration.enclosingChain()
        .firstNotNullOfOrNull { it.deprecation() }
        ?.source(imports, withReplacement = false)
        .orEmpty()

    private val propertyMarkers: Map<String, List<KSDeclaration>> =
        declaration.propertyOptInMarkers()

    private val propertyDeprecations: Map<String, Deprecation> = declaration.getAllProperties()
        .mapNotNull { property ->
            property.deprecation()?.let { property.simpleName.asString() to it }
        }
        .toMap()

    val properties: List<DataApiProperty> = declaration.primaryConstructor!!.parameters
        .map { DataApiProperty(it, imports) }

    /**
     * The default value of the factory's block, there only for a class with no required
     * property: `Person()` then builds what `Person { }` does. With a required property that
     * call could do nothing but throw, so it is left not compiling.
     *
     * Nor is it there where `Person()` already means something else, which the default would
     * tie with or quietly take over — see [isEmptyCallTaken].
     */
    val blockDefault: String =
        if (properties.none { it.required } && !emptyCallTaken) " = {}" else ""

    /**
     * What the builder property mirroring [property] repeats of its annotations, one per line:
     * its deprecation, replacement included — the builder has a property of every name the
     * class has — and the opt-in markers it is annotated with, by the rule of [optIns].
     */
    fun annotationsOf(property: DataApiProperty, indent: String): String =
        propertyDeprecations[property.name]
            ?.source(imports, withReplacement = true, indent = indent)
            .orEmpty() +
            optIns(
                target = "PROPERTY",
                markers = propertyMarkers[property.name].orEmpty(),
                optedInto = emptyList(),
                indent = indent
            )

    /**
     * Whether the generated file refers to anything deprecated: the class, a class it is
     * nested in, a property, or a type one of the properties or type parameters is declared with.
     *
     * Such a file suppresses the warnings about it, which are the author's to read where the
     * class is declared, and under `allWarningsAsErrors` would fail the build in a file nobody
     * can edit.
     */
    val usesDeprecated: Boolean = deprecation.isNotEmpty() ||
        propertyDeprecations.isNotEmpty() ||
        declaration.primaryConstructor!!.parameters.any { it.type.resolve().isDeprecated() } ||
        declaration.typeParameters.any { parameter ->
            parameter.bounds.any { it.resolve().isDeprecated() }
        }

    /** The KDoc of the annotated class, the source of every `@property` and `@param` tag. */
    val kdoc: ClassKDoc? = parseClassKDoc(declaration.docString)

    /** The KDoc written directly on each primary constructor property, keyed by property name. */
    private val inlineDocs: Map<String, String?> = declaration.getAllProperties()
        .associate { it.simpleName.asString() to it.docString }

    /**
     * Generated declarations carry the annotated class's visibility — the effective one, a public
     * class nested in an internal one being internal: an `internal` class silently
     * given a public factory would be a public entry point to a type deliberately kept out of the
     * module's API, and an unexpected `apiCheck` failure.
     *
     * Like every modifier the model hands to the templates, it carries its trailing space, so
     * that an omitted `public` leaves nothing behind.
     */
    val visibility: String =
        if (declaration.enclosingChain().any { it.getVisibility() == Visibility.INTERNAL }) {
            "internal "
        } else public

    /**
     * The visibility of the factory function, which for a nested class is that of the companion
     * object it extends as well: a public extension of an `internal` companion does not compile.
     * An enclosing `object` is already part of [visibility], being one of the enclosing classes.
     */
    val factoryVisibility: String =
        if (declaration.factoryHost()?.getVisibility() == Visibility.INTERNAL) "internal "
        else visibility

    private val propertyVisibilities: Map<String, Visibility> = declaration.getAllProperties()
        .associate { it.simpleName.asString() to it.getVisibility() }

    /**
     * The builder mirrors each property at its *declared* visibility, so that an `internal`
     * property does not become publicly settable through the DSL.
     */
    fun visibilityOf(property: DataApiProperty): String =
        when (propertyVisibilities[property.name]) {
            Visibility.PUBLIC -> public
            Visibility.INTERNAL -> "internal "
            // anything the author hid is assignable by nothing at all — not even the DSL — which is
            // why such a property is required to have a default
            else -> "private "
        }

    fun docOf(property: DataApiProperty): String? =
        builderPropertyDoc(inlineDocs[property.name], kdoc, property.name)

    private fun KSTypeParameter.explicitBounds(): List<String> = bounds
        .map { it.resolve() }
        .filterNot { it.isImplicitBound() }
        .map { it.source(imports) }
        .toList()

    private fun KSTypeParameter.sourceWithBound(): String {
        val name = name.asString().escaped()
        return explicitBounds().singleOrNull()?.let { "$name : $it" } ?: name
    }

    private fun List<KSTypeParameter>.source(transform: (KSTypeParameter) -> String): String =
        if (isEmpty()) "" else joinToString(prefix = "<", postfix = ">", transform = transform)

}

/**
 * Whether this annotation class can annotate a declaration of the given [target], an
 * `AnnotationTarget` name, with nothing in parentheses.
 */
private fun KSDeclaration.isApplicableBareTo(target: String): Boolean {
    val parameters = (this as? KSClassDeclaration)?.primaryConstructor?.parameters.orEmpty()
    if (parameters.isNotEmpty()) return false
    val targets = annotations
        .firstOrNull { it.isAnnotation("kotlin.annotation.Target") }
        // an annotation declaring no targets is applicable to a class and a function alike
        ?: return true
    return targets.arguments
        .flatMap { (it.value as? List<*>) ?: listOf(it.value) }
        .any { it.enumEntryName() == target }
}

/** The name of an enum entry given as an annotation argument, however KSP models it. */
internal fun Any?.enumEntryName(): String = when (this) {
    is KSType -> declaration.simpleName.asString()
    is KSDeclaration -> simpleName.asString()
    else -> toString().substringAfterLast('.')
}

/** The classes of an annotation argument holding one `KClass` or several. */
private fun Any?.asTypes(): List<KSType> = when (this) {
    is KSType -> listOf(this)
    is List<*> -> filterIsInstance<KSType>()
    else -> emptyList()
}

/** One primary constructor property, as the generated builder mirrors it. */
internal class DataApiProperty(
    parameter: KSValueParameter,
    imports: Imports
) {

    val name: String = parameter.name!!.asString()

    /** The builder holds every property nullable, whatever the constructor declared. */
    val nullableType: String = parameter.type.resolve().makeNullable().source(imports)

    /**
     * Whether the builder refuses to build with this property left unassigned: it has no default
     * value, and is not nullable either, a nullable one being `null` unless assigned.
     *
     * That is the rule the compiler plugin applies in `build()`. A property typed as a bare type
     * parameter is required by it too — it may hold `null`, but only one that was assigned.
     */
    val required: Boolean = !parameter.hasDefault && !parameter.type.resolve().isNullable()

}

/**
 * Whether this type is marked nullable, by itself or by a type alias it is declared through.
 *
 * The arguments of an alias have no say in it: an alias cannot expand to one of its own type
 * parameters — `typealias Id<T> = T` is an error — so none is nullable through an argument.
 */
private fun KSType.isNullable(): Boolean {
    var type = this
    while (true) {
        if (type.isMarkedNullable) return true
        type = (type.declaration as? KSTypeAlias)?.type?.resolve() ?: return false
    }
}

/**
 * Whether a call of the class's name with no arguments — `Person()` — already means something
 * other than building it from its defaults, so that the factory cannot take a default block.
 *
 * Overload resolution prefers the candidate leaving the fewest default values unsaid, and a
 * factory with a default block leaves one. Measured, each of these against it:
 *
 * - the constructor of a top-level class with a single property, a defaulted one, leaves one as
 *   well, and inside the module — where the constructor is `internal`, and so a candidate — the
 *   call is an "Overload resolution ambiguity". With more properties the factory wins, with none
 *   the constructor does, and both build the same value. A nested class is free of all that:
 *   its factory is an extension, which a constructor is always preferred to.
 * - a secondary constructor callable with no arguments is tied with in the same way, or loses
 *   to the factory once it leaves two values unsaid — a call that went on compiling while
 *   building something else. One taking no parameters wins instead, but only inside the module,
 *   the same call building another value outside of it.
 * - a function of the same name, a hand-written convenience overload, likewise.
 */
private fun KSClassDeclaration.isEmptyCallTaken(resolver: Resolver): Boolean {
    val primary = primaryConstructor
    val nested = parentDeclaration is KSClassDeclaration
    if (!nested && primary?.parameters?.singleOrNull()?.hasDefault == true) return true
    if (getConstructors().any { it != primary && it.isCallableWithNoArguments() }) return true
    val pkg = packageName.asString()
    val name = simpleName.asString()
    return resolver
        .getFunctionDeclarationsByName(
            // the root package has no name to put a dot after
            name = resolver.getKSNameFromString(if (pkg.isEmpty()) name else "$pkg.$name"),
            includeTopLevel = true
        )
        // the factory of a nested class is an extension, which a plain function is no rival of
        .any { (it.extensionReceiver != null) == nested && it.isCallableWithNoArguments() }
}

private fun KSFunctionDeclaration.isCallableWithNoArguments(): Boolean =
    parameters.all { it.hasDefault || it.isVararg }
