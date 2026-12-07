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

import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeAlias
import com.google.devtools.ksp.symbol.KSTypeArgument
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.google.devtools.ksp.symbol.Variance
import com.xemantic.kotlin.core.text.unaryPlus

/** The packages every Kotlin file imports implicitly, on every platform. */
private val DEFAULT_IMPORTS = setOf(
    "kotlin", "kotlin.annotation", "kotlin.collections", "kotlin.comparisons", "kotlin.io",
    "kotlin.ranges", "kotlin.sequences", "kotlin.text"
)

/**
 * Decides how each type is named in one generated file, and which imports that takes.
 *
 * A generated file has none of the annotated file's imports and KSP exposes no import list, so
 * every type has to be named from its declaration. Naming it by its simple name and importing it
 * keeps the file readable, and is also what lets a KDoc `[Link]` copied out of the annotated class
 * keep resolving — as long as it names a type the generated code refers to anyway.
 *
 * A simple name belongs to the first declaration that claims it; a later one of the same name from
 * another package is spelled fully qualified instead. A default-imported type (`kotlin.String`)
 * needs no import line, *unless* [packageName] declares a type of that name, which would otherwise
 * win over the default import — [isDeclaredInPackage] answers that.
 */
internal class Imports(
    private val packageName: String,
    private val isDeclaredInPackage: (simpleName: String) -> Boolean
) {

    /** The package owning each simple name in this file; `null` for a name that is not a class. */
    private val owners = mutableMapOf<String, String?>()

    /** Keeps [name] — a type parameter — from being taken by a class of the same name. */
    fun reserve(name: String) {
        owners[name] = null
    }

    /** The name to write for the declaration [relativeName] (`Outer.Inner`) of package [pkg]. */
    fun nameOf(pkg: String, relativeName: String): String {
        val topLevelName = relativeName.substringBefore('.')
        val owner = if (topLevelName in owners) owners[topLevelName]
        else pkg.also { owners[topLevelName] = it }
        return when {
            owner == pkg -> relativeName
            pkg.isEmpty() -> relativeName
            else -> "$pkg.$relativeName"
        }.escapedQualified()
    }

    fun nameOf(declaration: KSDeclaration): String {
        val pkg = declaration.packageName.asString()
        val qualifiedName = declaration.qualifiedName?.asString()
            ?: return declaration.simpleName.asString().escaped()
        return nameOf(pkg, if (pkg.isEmpty()) qualifiedName else qualifiedName.removePrefix("$pkg."))
    }

    /** The import lines of the file, to be read once everything else has been rendered. */
    val lines: List<String>
        get() = owners
            .filter { [name, pkg] ->
                pkg != null && pkg != packageName &&
                    (pkg !in DEFAULT_IMPORTS || isDeclaredInPackage(name))
            }
            .map { [name, pkg] -> if (pkg!!.isEmpty()) name else "$pkg.$name" }
            .sorted()
            .map { "import ${it.escapedQualified()}" }

}

/**
 * This type as source.
 *
 * A function type is spelled as one — `suspend String.(Int) -> Unit` — rather than as the
 * `FunctionN` class KSP models it by, `SuspendFunctionN` not even being nameable in source. A type
 * alias is kept as the author wrote it rather than expanded.
 *
 * The annotations of the type are kept — `@Composable () -> Unit` is another type without its
 * annotation, and a lambda assigned to a builder property typed without it is compiled as
 * another kind of function than the constructor takes. See [typeAnnotations] for which.
 */
internal fun KSType.source(imports: Imports): String {
    val declaration = declaration
    val annotations = typeAnnotations(imports)
    val source = when {
        declaration is KSTypeParameter -> annotations + declaration.name.asString().escaped()
        declaration is KSTypeAlias ->
            annotations + imports.nameOf(declaration) + arguments.source(imports)
        isFunctionType || isSuspendFunctionType -> (annotations + functionSource(imports)).let {
            // within the parentheses, where an annotation is the function type's own
            if (isMarkedNullable) "($it)" else it
        }
        else -> annotations + imports.nameOf(declaration) + arguments.source(imports)
    }
    return if (isMarkedNullable) "$source?" else source
}

/** The packages of the annotations the compiler puts on a type itself, to describe it. */
private val COMPILER_ANNOTATION_PACKAGES = setOf("kotlin", "kotlin.internal", "kotlin.jvm.internal")

/**
 * The annotations of this type as source, each followed by a space, or empty.
 *
 * Left out are the ones the compiler writes to describe a type — `@ExtensionFunctionType`,
 * `@ParameterName` — which the rest of the type's source already spells out, and any annotation
 * taking arguments, an argument's source being as out of reach of a symbol processor as a
 * default value's.
 */
private fun KSType.typeAnnotations(imports: Imports): String = annotations
    .filter { it.arguments.isEmpty() }
    .map { it.annotationType.resolve() }
    // `@ExtensionFunctionType` is not a class KSP resolves on every platform
    .filterNot { it.isError }
    .map { it.declaration }
    .filter { it.packageName.asString() !in COMPILER_ANNOTATION_PACKAGES }
    .joinToString("") { "@${imports.nameOf(it)} " }

private fun List<KSTypeArgument>.source(imports: Imports): String =
    if (isEmpty()) "" else joinToString(prefix = "<", postfix = ">") { argument ->
        val type = argument.type?.resolve()
        when {
            argument.variance == Variance.STAR || type == null -> "*"
            argument.variance == Variance.COVARIANT -> "out ${type.source(imports)}"
            argument.variance == Variance.CONTRAVARIANT -> "in ${type.source(imports)}"
            else -> type.source(imports)
        }
    }

private fun KSType.functionSource(imports: Imports): String {
    val types = arguments.map { it.type!!.resolve().source(imports) }
    val hasReceiver = annotations.any { it.shortName.asString() == "ExtensionFunctionType" }
    val parameters = types.subList(if (hasReceiver) 1 else 0, types.size - 1)
    return buildString {
        if (isSuspendFunctionType) +"suspend "
        if (hasReceiver) {
            val receiver = types.first()
            // an annotation in front of a bare receiver would be read as the function type's
            +(if ("->" in receiver || receiver.startsWith("@")) "($receiver)" else receiver); +'.'
        }
        +parameters.joinToString(prefix = "(", postfix = ")")
        +" -> "; +types.last()
    }
}

/** Whether this is the implicit `Any?` bound of a type parameter declared without one. */
internal fun KSType.isImplicitBound(): Boolean =
    isMarkedNullable && declaration.qualifiedName?.asString() == "kotlin.Any"
