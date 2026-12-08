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
import com.google.devtools.ksp.isLocal
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeAlias
import com.google.devtools.ksp.symbol.Modifier
import com.google.devtools.ksp.symbol.Variance
import com.google.devtools.ksp.symbol.Visibility

/**
 * The reason `@DataApi` cannot generate for this class — `null` when it can.
 *
 * Reporting is not enough on its own: generation runs before anything reads these messages, so a
 * half-generated unsupported class buries the one diagnostic the user is meant to read under the
 * unresolved references and clashing declarations that follow it. Every caller therefore *skips*
 * what this rejects. The compiler plugin has rules of the same name, for the same reason, and the
 * two are worded alike wherever they overlap.
 *
 * @param isDeclared whether the package of this class already declares a class of the given simple
 *   name, which is what the generated builder would collide with.
 */
internal fun KSClassDeclaration.dataApiViolation(
    isDeclared: (simpleName: String) -> Boolean = { false }
): String? {
    val name = simpleName.asString()

    if (classKind != ClassKind.CLASS) {
        // spelled as in source, `enum class` rather than KSP's `enum_class`, which is also how
        // the compiler plugin words the same mistake
        return "'@DataApi' is applicable only to a class, but '$name' is declared as " +
            "'${classKind.type.replace('_', ' ')}'"
    }
    if (Modifier.INNER in modifiers) return "'@DataApi' is not applicable to an inner class"
    // tested before the nested-class rule, which a local class would otherwise trip with the
    // name of the function it is declared in
    if (isLocal()) return "'@DataApi' is not applicable to a local class"
    if (Modifier.ABSTRACT in modifiers) {
        return "'@DataApi' is not applicable to an abstract class"
    }
    if (Modifier.SEALED in modifiers) return "'@DataApi' is not applicable to a sealed class"
    // the generated `equals` tests `other is Person`, exactly as a `data` class does, which stays
    // correct only while no subclass can pass that test — the very reason a `data` class is final
    if (Modifier.OPEN in modifiers) return "'@DataApi' is not applicable to an open class"
    // `@DataApi` generates the very members the compiler generates for a `data` or `value` class
    if (Modifier.DATA in modifiers) {
        return "'@DataApi' is not applicable to a 'data' class — it generates 'equals', " +
            "'hashCode', 'toString' and 'copy' itself; drop the 'data' modifier"
    }
    if (Modifier.VALUE in modifiers || Modifier.INLINE in modifiers) {
        return "'@DataApi' is not applicable to a 'value' class — it generates 'equals', " +
            "'hashCode' and 'toString' itself, which a 'value' class generates too"
    }
    // the builder, the factory and `copy` are generated into a file of their own, from which a
    // `private` declaration is out of reach — `private` being a per-file visibility at top level
    // — and a `protected` one just as much
    enclosingChain().firstOrNull { it.getVisibility() !in ASSIGNABLE_VISIBILITIES }?.let {
        val visibility = it.getVisibility().name.lowercase()
        val subject = if (it == this) "a '$visibility' class"
        else "a class nested in the '$visibility' '${it.simpleName.asString()}'"
        return "'@DataApi' is not applicable to $subject — its builder is generated into a " +
            "file of its own, which could not refer to it"
    }
    // everything generated for a class behind an opt-in marker has to name the marker, to
    // repeat it or to opt into it
    optInMarkers().firstOrNull { it.isOutOfReach() }?.let {
        return "'@DataApi' is not applicable to a class requiring an opt-in to " +
            "'${it.simpleName.asString()}', which is out of reach — its builder is generated " +
            "into a file of its own, which could not refer to the marker"
    }
    propertyOptInMarkers().values.flatten().firstOrNull { it.isOutOfReach() }?.let {
        return "'@DataApi' is not applicable to a class with a property requiring an opt-in to " +
            "'${it.simpleName.asString()}', which is out of reach — its builder is generated " +
            "into a file of its own, which could not refer to the marker"
    }
    // a hidden declaration is one no source can name, a generated file included
    enclosingChain().firstOrNull { it.deprecation()?.level == "HIDDEN" }?.let {
        val subject = if (it == this) "a class"
        else "a class nested in '${it.simpleName.asString()}', which is"
        return "'@DataApi' is not applicable to $subject deprecated with 'DeprecationLevel.HIDDEN' " +
            "— its builder is generated into a file of its own, which could not refer to it"
    }
    factoryHostViolation()?.let { return it }
    // the builder is a sibling of the class rather than nested in it, so its name is taken from
    // the package: left to collide, the clash is reported as a redeclaration inside a generated
    // file its author cannot edit
    if (isDeclared(builderName)) {
        return "'@DataApi' generates a '$builderName' class, " +
            "but '${packageName.asString()}' already declares one"
    }
    typeParameters.forEach { parameter ->
        // `var value: T?` in the builder is an `in` position, which a covariant parameter cannot
        // occupy, and a contravariant one could not be read back out of
        if (parameter.variance != Variance.INVARIANT) {
            return "'@DataApi' does not support a type parameter with declaration-site variance, " +
                "but '${parameter.name.asString()}' is declared '${parameter.variance.label}'"
        }
    }

    val constructor = primaryConstructor
        ?: return "'@DataApi' requires a primary constructor, which '$name' does not declare"

    // the generated `build()` is the one caller of this constructor, from a file of its own,
    // which a private one is out of reach of — unlike a protected one, the builder being a
    // class of the same package, which is as far as the JVM's `protected` reaches
    if (constructor.getVisibility() == Visibility.PRIVATE) {
        return "'@DataApi' requires a primary constructor its generated builder can call, " +
            "but the one of '$name' is declared 'private' — drop the modifier, the " +
            "constructor is made 'internal' anyway"
    }

    val propertyVisibilities = getAllProperties()
        .associate { it.simpleName.asString() to it.getVisibility() }
    constructor.parameters.forEach { parameter ->
        val parameterName = parameter.name?.asString() ?: return@forEach
        // the generated members are built from the class's properties, so a parameter that
        // declares none has nothing to generate from
        if (!parameter.isVal && !parameter.isVar) {
            return "'@DataApi' requires every primary constructor parameter to declare a " +
                "property, but '$parameterName' is neither a 'val' nor a 'var'"
        }
        // a vararg is omissible at the constructor, a distinction the builder cannot express
        if (parameter.isVararg) {
            return "'@DataApi' does not support a 'vararg' primary constructor parameter, " +
                "but '$parameterName' is one"
        }
        // the builder mirrors each property at its declared visibility, so a hidden one is
        // assignable by nothing at all — fine only while the constructor has a value to fall back
        // on, the constructor itself being lowered out of reach as well
        if (
            propertyVisibilities[parameterName] !in ASSIGNABLE_VISIBILITIES &&
            !parameter.hasDefault
        ) {
            return "'@DataApi' requires a non-public primary constructor property to have a " +
                "default value, but '$parameterName' has none — the builder property mirroring " +
                "it is not assignable from the DSL, so nothing could ever set it"
        }
    }

    // inside its module the constructor is as visible as the factory, and a call with nothing
    // but a lambda — `Handler { … }` — fits both once a lambda is all the constructor needs
    if (constructor.isCallableWithLambda()) {
        val lastName = constructor.parameters.last().name?.asString()
        return "'@DataApi' does not support a primary constructor that a single lambda can " +
            "call, but the last property of '$name', '$lastName', is a function and no other " +
            "property is required — inside its module '$name { … }' would be ambiguous between " +
            "that constructor and the generated factory; declare '$lastName' ahead of another " +
            "property"
    }
    // every other constructor is lowered to `internal` like the primary one, and is as visible
    // inside the module — but for one declared `private` or `protected`, which stays that
    getConstructors()
        .filter { it != constructor && it.getVisibility() in ASSIGNABLE_VISIBILITIES }
        .firstOrNull { it.isCallableWithLambda() }
        ?.let {
            val lastName = it.parameters.last().name?.asString()
            return "'@DataApi' does not support a constructor that a single lambda can call, " +
                "but a secondary constructor of '$name' takes a function as its last " +
                "parameter, '$lastName', and requires no other — inside its module " +
                "'$name { … }' would be ambiguous between that constructor and the generated " +
                "factory"
        }

    return null
}

/** Whether a call passing nothing but a trailing lambda fits this constructor. */
private fun KSFunctionDeclaration.isCallableWithLambda(): Boolean {
    val last = parameters.lastOrNull() ?: return false
    return last.type.resolve().isFunction() && parameters.dropLast(1).all { it.hasDefault }
}

/** Whether a lambda can be passed where this type is expected, a type alias looked through. */
private fun KSType.isFunction(): Boolean {
    var type = this
    while (true) {
        val alias = type.declaration as? KSTypeAlias ?: break
        type = alias.type.resolve()
    }
    return type.isFunctionType || type.isSuspendFunctionType
}

/**
 * Another `@DataApi` class of the same package is given a builder of the same name.
 *
 * The builder is named by running the nesting path together, so `Payload.Text` and a top-level
 * `PayloadText` both ask for `PayloadTextBuilder`. Neither is generated for, and each is told
 * about the other: which of the two a round gets to see first is not theirs to depend on.
 *
 * The classes to compare with are looked up by name rather than taken from the round, which
 * under incremental processing holds only the classes of the files that changed.
 */
internal fun KSClassDeclaration.builderClashViolation(resolver: Resolver): String? {
    val other = resolver
        .classesJoinedAs(packageName.asString(), relativeName.replace(".", ""))
        .firstOrNull { candidate ->
            candidate.qualifiedName?.asString() != qualifiedName?.asString() &&
                candidate.annotations.any { it.isAnnotation(DATA_API_ANNOTATION) }
        }
        ?: return null
    return "'@DataApi' generates a '$builderName' class for '$relativeName', but also for " +
        "'${other.relativeName}' — rename one of the two"
}

/**
 * The classes of [qualifier] — a package, or a class to look for nested ones in — whose names,
 * with those of the classes they are nested in, run together into [joined].
 */
private fun Resolver.classesJoinedAs(
    qualifier: String,
    joined: String
): Sequence<KSClassDeclaration> = sequence {
    for (length in 1..joined.length) {
        val name = joined.take(length)
        val declaration = getClassDeclarationByName(
            getKSNameFromString(if (qualifier.isEmpty()) name else "$qualifier.$name")
        ) ?: continue
        if (length == joined.length) yield(declaration)
        else yieldAll(classesJoinedAs(declaration.qualifiedName!!.asString(), joined.drop(length)))
    }
}

/** The visibilities a generated sibling class can read and assign. */
internal val ASSIGNABLE_VISIBILITIES = setOf(Visibility.PUBLIC, Visibility.INTERNAL)

/** This class preceded by every class it is nested in, innermost first. */
internal fun KSClassDeclaration.enclosingChain(): List<KSClassDeclaration> =
    generateSequence(this) { it.parentDeclaration as? KSClassDeclaration }.toList()

/**
 * The opt-in markers this class requires of whatever refers to it or constructs it: the ones the
 * class, a class it is nested in, or its primary constructor is annotated with.
 */
internal fun KSClassDeclaration.optInMarkers(): List<KSDeclaration> =
    (enclosingChain() + listOfNotNull(primaryConstructor)).optInMarkers()

/**
 * The opt-in markers a single primary constructor property requires of whatever reads or assigns
 * it, keyed by the name of the property, one requiring none left out.
 *
 * A marker is looked for on the constructor parameter and on the property it declares: which of
 * the two an annotation written in front of `val` ends up on depends on its targets.
 */
internal fun KSClassDeclaration.propertyOptInMarkers(): Map<String, List<KSDeclaration>> {
    val properties = getAllProperties().associateBy { it.simpleName.asString() }
    return primaryConstructor?.parameters.orEmpty()
        .mapNotNull { parameter ->
            val name = parameter.name?.asString() ?: return@mapNotNull null
            name to listOfNotNull(parameter, properties[name]).optInMarkers()
        }
        .filter { it.second.isNotEmpty() }
        .toMap()
}

private fun List<KSAnnotated>.optInMarkers(): List<KSDeclaration> =
    flatMap { it.annotations }
        .map { it.annotationType.resolve().declaration }
        .filter { marker -> marker.annotations.any { it.isAnnotation("kotlin.RequiresOptIn") } }
        .distinct()

/**
 * Whether a file other than the one declaring this cannot name it: a `private`, `protected` or
 * local declaration, or one nested in such a declaration.
 */
internal fun KSDeclaration.isOutOfReach(): Boolean =
    generateSequence(this) { it.parentDeclaration }.any {
        it.getVisibility() in setOf(Visibility.PRIVATE, Visibility.PROTECTED, Visibility.LOCAL)
    }

/**
 * Whether this is the annotation called [qualifiedName], however it is written: [shortName] is
 * the name as spelled in source, which an import alias or a type alias makes any other.
 */
internal fun KSAnnotation.isAnnotation(qualifiedName: String): Boolean {
    var declaration = annotationType.resolve().declaration
    while (declaration is KSTypeAlias) declaration = declaration.type.resolve().declaration
    return declaration.qualifiedName?.asString() == qualifiedName
}

/** The name of this class within its package, `Outer.Inner` for a nested one. */
internal val KSClassDeclaration.relativeName: String
    get() = enclosingChain().reversed().joinToString(".") { it.simpleName.asString() }

/**
 * The name of the generated builder: the class's own followed by `Builder`, preceded by the names
 * of the classes it is nested in — `OuterInnerBuilder` — since the builder is a top-level class
 * and two nested classes of one package may well share a simple name.
 */
internal val KSClassDeclaration.builderName: String
    get() = relativeName.replace(".", "") + "Builder"

/**
 * What the factory function of a nested class is an extension of, so that `Outer.Inner { … }`
 * keeps reading like the constructor it replaces: the enclosing object itself, or the enclosing
 * class's companion object. `null` for a top-level class, whose factory is a plain function, and
 * for a nested one whose enclosing class declares no companion — see [factoryHostViolation].
 */
internal fun KSClassDeclaration.factoryHost(): KSClassDeclaration? {
    val outer = parentDeclaration as? KSClassDeclaration ?: return null
    // an object — including a companion object, which cannot have a companion of its own — hosts
    // the factories of the classes nested in it directly
    if (outer.classKind == ClassKind.OBJECT) return outer
    return outer.declarations
        .filterIsInstance<KSClassDeclaration>()
        .firstOrNull { it.isCompanionObject }
}

/**
 * The reason the factory function of this class has nowhere to go — `null` when it has.
 *
 * The companion has to be one the enclosing class *declares*: a symbol processor cannot add one,
 * and an extension needs a receiver to extend.
 */
private fun KSClassDeclaration.factoryHostViolation(): String? {
    val outer = parentDeclaration as? KSClassDeclaration ?: return null
    val outerName = outer.simpleName.asString()
    val host = factoryHost()
        ?: return "'@DataApi' generates the factory function of a nested class as an extension " +
            "of the enclosing class's companion object, but '$outerName' declares none — add a " +
            "'companion object' to '$outerName'"
    if (host.getVisibility() !in ASSIGNABLE_VISIBILITIES) {
        return "'@DataApi' generates the factory function of a nested class as an extension " +
            "of the enclosing class's companion object, but the one '$outerName' declares is " +
            "'${host.getVisibility().name.lowercase()}'"
    }
    return null
}
