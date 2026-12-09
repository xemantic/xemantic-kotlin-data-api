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

import com.xemantic.kotlin.core.text.unaryPlus

internal const val ANNOTATIONS_PACKAGE = "com.xemantic.kotlin.data.api"

/**
 * The KSP option saying whether the module being processed is in explicit API mode, `true` or
 * `false`; set by the Gradle plugin from the Kotlin extension, and `false` when absent.
 *
 * It decides whether `public` is spelled out. A builder is compiled inside the consumer's module,
 * so under explicit API mode a declaration without a visibility modifier is an error in a file its
 * author cannot edit — and everywhere else the modifier is noise in source generated to be read.
 */
internal const val EXPLICIT_API_OPTION = "com.xemantic.kotlin.data.api.explicitApi"

/**
 * The whole generated file.
 *
 * Everything below is written as the text it produces, one function per part of the file, so that
 * the generator reads like its output. The declarations are rendered *before* the header: which
 * imports the file needs is only known once every type in it has been named.
 */
internal fun DataApiClass.source(): String {
    val declarations = buildString {
        builder(this@source)
        +"\n"
        factory(this@source)
        +"\n"
        copy(this@source)
    }
    return buildString {
        if (usesDeprecated) {
            +"@file:${imports.nameOf("kotlin", "Suppress")}"
            +"(\"DEPRECATION\", \"DEPRECATION_ERROR\")\n\n"
        }
        if (packageName.isNotEmpty()) +"package ${packageName.escapedQualified()}\n\n"
        imports.lines.forEach { +"$it\n" }
        +"\n"
        +declarations
    }
}

/**
 * The builder: every primary constructor property mirrored as a nullable `var` carrying its
 * documentation, and `build()`.
 *
 * That is the builder's whole API, and all the source declares. How it tells a property left alone
 * from one assigned `null`, the validation, and the constructor call with its default values are
 * the compiler plugin's, which finds the class by `@DataApiBuilder` — none of it is a name a call
 * site resolves, so none of it has to be source for the IDE to see.
 */
private fun Appendable.builder(model: DataApiClass) {
    kdoc(
        listOfNotNull(
            model.kdoc?.description,
            "The properties of a [${model.relativeName}] under construction. Every property is optional" +
                " here; the required ones left unassigned are reported once the block completes."
        ).joinToString("\n\n")
    )
    +model.deprecation
    +model.classOptIns
    +"@DataApiBuilder\n"
    +"@DataApiDsl\n"
    +"${model.visibility}class ${model.builderName.escaped()}${model.typeParameters}"
    +" internal constructor()${model.whereClause} {\n"
    model.properties.forEach {
        +"\n"
        property(model, it)
    }
    +"\n"
    build(model)
    +"\n"
    +"}\n"
}

private fun Appendable.property(model: DataApiClass, property: DataApiProperty) {
    kdoc(model.docOf(property), indent = "    ")
    +model.annotationsOf(property, indent = "    ")
    +"    ${model.visibilityOf(property)}var ${property.name.escaped()}:"
    +" ${property.nullableType} = null\n"
}

/**
 * `build()`, declared for the factory below to call and left as a stub for the compiler plugin to
 * fill: a primary constructor's default value expressions are invisible to a symbol processor,
 * and the constructor itself is lowered out of reach of a sibling class written as source.
 *
 * `internal`, like the builder's constructor: the way in is the factory function, and a builder
 * exists only as the receiver of its block. Both callers are generated into this very module.
 */
private fun Appendable.build(model: DataApiClass) {
    kdoc(
        "Creates a [${model.relativeName}] from the assigned properties. A property left unassigned" +
            " takes its declared default value, while one assigned `null` stays `null`.",
        indent = "    "
    )
    +"    internal fun build(): ${model.classType} = generatedByCompilerPlugin()\n"
}

/**
 * The DSL entry point, a top-level function named after the class — `Person { }` rather than a
 * companion `invoke`, so that a `@DataApi` class needs no companion object of its own, and reached
 * by the very `import` that brings in the class, Kotlin importing by name.
 *
 * For a nested class it is an *extension* of the enclosing class's companion object, or of the
 * enclosing object, which is what keeps `Outer.Inner { }` reading like the constructor it
 * replaces: a qualified call falls through to it once the constructor — lowered, and taking no
 * block — turns out inapplicable. Like `copy`, an extension has to be imported by its own name at
 * a call site in another package.
 */
private fun Appendable.factory(model: DataApiClass) {
    kdoc(
        listOfNotNull(
            model.kdoc?.description?.let { description ->
                qualifyPropertyLinks(
                    description, model.relativeName, model.properties.map { it.name }
                )
            },
            "Builds a [${model.relativeName}] from the properties assigned in [block]. A property left" +
                " unassigned takes its declared default value, while one assigned `null` stays" +
                " `null`.",
            REQUIRED_PROPERTY_TAG
        ).joinToString("\n\n")
    )
    +model.deprecation
    +model.functionOptIns
    +"${model.factoryVisibility}fun ${model.functionTypeParameters}"
    +"${model.factoryReceiver}${model.name.escaped()}"
    +"(block: ${model.builderType}.() -> Unit${model.blockDefault}):"
    +" ${model.classType}${model.whereClause} =\n"
    +"    ${model.builderType}().apply(block).build()\n"
}

/**
 * `copy`, as an extension rather than a member, a processor being unable to add one, and with a
 * body the compiler plugin writes — seeding a builder from this instance, applying the block,
 * building. It is declared here because a call site has to resolve it.
 *
 * The cost of an extension is an import: Kotlin imports by name, so `import pkg.Person` reaches
 * the class and the factory named after it, while this one needs `import pkg.copy` of its own at a
 * call site in another package.
 */
private fun Appendable.copy(model: DataApiClass) {
    kdoc(
        "Creates a copy of this [${model.relativeName}], with everything [block] does not change carried" +
            " over.\n\nUnlike a `data` class `copy`, this signature does not mention the" +
            " properties, so it does not change when they do.\n\n$REQUIRED_PROPERTY_TAG"
    )
    // the stub uses neither its receiver nor its block; the body the compiler plugin writes does
    +model.deprecation
    +model.functionOptIns
    +"@Suppress(\"UNUSED_PARAMETER\", \"UnusedReceiverParameter\")\n"
    +"${model.visibility}fun ${model.functionTypeParameters}${model.classType}.copy"
    +"(block: ${model.builderType}.() -> Unit): ${model.classType}${model.whereClause} =\n"
    +"    generatedByCompilerPlugin()\n"
}

private const val REQUIRED_PROPERTY_TAG =
    "@throws IllegalArgumentException when a required property was left unassigned."

/** The type parameters where a function declares them: before its name, followed by a space. */
private val DataApiClass.functionTypeParameters: String
    get() = if (typeParameters.isEmpty()) "" else "$typeParameters "

/** A KDoc block on a line of its own, or nothing when there is no [text]. */
private fun Appendable.kdoc(text: String?, indent: String = "") {
    val kdoc = renderKDoc(text, indent)
    if (kdoc.isNotEmpty()) +"$kdoc\n"
}
