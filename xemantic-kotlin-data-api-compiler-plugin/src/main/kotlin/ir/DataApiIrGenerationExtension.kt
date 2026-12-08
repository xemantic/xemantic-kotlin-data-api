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

package com.xemantic.kotlin.data.api.compiler.ir

import com.xemantic.kotlin.data.api.compiler.DATA_API_ANNOTATION_FQ_NAME
import com.xemantic.kotlin.data.api.compiler.DATA_API_BUILDER_ANNOTATION_FQ_NAME
import com.xemantic.kotlin.data.api.compiler.DATA_API_CONSTRUCTOR_MARKER_CLASS_ID
import com.xemantic.kotlin.data.api.compiler.DATA_API_CONSTRUCTOR_MARKER_FQ_NAME
import com.xemantic.kotlin.data.api.compiler.GENERATED_BY_COMPILER_PLUGIN_FQ_NAME
import com.xemantic.kotlin.data.api.compiler.DataApiPluginKey
import com.xemantic.kotlin.data.api.compiler.assignedFlagName
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.ObsoleteDescriptorBasedAPI
import org.jetbrains.kotlin.ir.builders.IrBlockBodyBuilder
import org.jetbrains.kotlin.ir.builders.declarations.addBackingField
import org.jetbrains.kotlin.ir.builders.declarations.addConstructor
import org.jetbrains.kotlin.ir.builders.declarations.addValueParameter
import org.jetbrains.kotlin.ir.builders.declarations.addProperty
import org.jetbrains.kotlin.ir.builders.irBlockBody
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irCallConstructor
import org.jetbrains.kotlin.ir.builders.irConcat
import org.jetbrains.kotlin.ir.builders.irDelegatingConstructorCall
import org.jetbrains.kotlin.ir.builders.irEquals
import org.jetbrains.kotlin.ir.builders.irEqualsNull
import org.jetbrains.kotlin.ir.builders.irExprBody
import org.jetbrains.kotlin.ir.builders.irFalse
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irGetField
import org.jetbrains.kotlin.ir.builders.irIfThen
import org.jetbrains.kotlin.ir.builders.irImplicitCast
import org.jetbrains.kotlin.ir.builders.irIfThenElse
import org.jetbrains.kotlin.ir.builders.irNull
import org.jetbrains.kotlin.ir.builders.irReturn
import org.jetbrains.kotlin.ir.builders.irSetField
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.builders.irTrue
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrConstructor
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrProperty
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.IrValueDeclaration
import org.jetbrains.kotlin.ir.declarations.IrValueParameter
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrExpressionBody
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrMemberAccessExpression
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.expressions.impl.IrGetValueImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrThrowImpl
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.IrTypeParameterSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.SimpleTypeNullability
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.classifierOrNull
import org.jetbrains.kotlin.ir.types.defaultType
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.types.typeWith
import org.jetbrains.kotlin.ir.util.IrBasedDataClassMembersGenerator
import org.jetbrains.kotlin.ir.util.IrTypeParameterRemapper
import org.jetbrains.kotlin.ir.util.TypeRemapper
import org.jetbrains.kotlin.ir.util.deepCopyWithSymbols
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.hasAnnotation
import org.jetbrains.kotlin.ir.types.isMarkedNullable
import org.jetbrains.kotlin.ir.types.makeNotNull
import org.jetbrains.kotlin.ir.types.makeNullable
import org.jetbrains.kotlin.ir.util.constructors
import org.jetbrains.kotlin.ir.util.file
import org.jetbrains.kotlin.ir.util.fileOrNull
import org.jetbrains.kotlin.ir.util.isNullable
import org.jetbrains.kotlin.ir.util.kotlinFqName
import org.jetbrains.kotlin.ir.util.parentAsClass
import org.jetbrains.kotlin.ir.util.primaryConstructor
import org.jetbrains.kotlin.ir.util.properties
import org.jetbrains.kotlin.ir.visitors.IrElementTransformerVoid
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * Writes the bodies that the two generators upstream could only declare.
 *
 * The symbol processor declares the builder DSL as source, leaving `build()` and `copy` as stubs:
 * a primary constructor's default value expressions are invisible to it. `DataApiMembersGenerator`
 * declares `equals`/`hashCode`/`toString` in FIR, bodiless. This pass completes all of them, and
 * adds to each builder the assignment tracking its source does not show.
 */
class DataApiIrGenerationExtension : IrGenerationExtension {

    override fun generate(
        moduleFragment: IrModuleFragment,
        pluginContext: IrPluginContext
    ) {
        val visitor = DataApiIrVisitor(pluginContext)
        // ahead of everything else: a builder may well be visited before the class it builds,
        // and its `build()` calls the constructor declared here
        moduleFragment.dataApiClasses().forEach { visitor.defaultsConstructorOf(it) }
        moduleFragment.accept(visitor, null)
    }

}

/** Every `@DataApi` class of this module, collected before any of them is added to. */
private fun IrModuleFragment.dataApiClasses(): List<IrClass> {
    val classes = mutableListOf<IrClass>()
    accept(
        object : IrVisitorVoid() {
            override fun visitElement(element: IrElement) {
                element.acceptChildren(this, null)
            }

            override fun visitClass(declaration: IrClass) {
                if (declaration.hasAnnotation(DATA_API_ANNOTATION_FQ_NAME)) classes += declaration
                declaration.acceptChildren(this, null)
            }
        },
        null
    )
    return classes
}

private val BUILD_NAME = Name.identifier("build")
private val COPY_NAME = Name.identifier("copy")
private val INVOKE_NAME = Name.identifier("invoke")
private val EQUALS_NAME = Name.identifier("equals")
private val HASHCODE_NAME = Name.identifier("hashCode")
private val TO_STRING_NAME = Name.identifier("toString")
private val ADD_NAME = Name.identifier("add")
private val DATA_MEMBER_NAMES = setOf(EQUALS_NAME, HASHCODE_NAME, TO_STRING_NAME)
private val IS_EMPTY_NAME = Name.identifier("isEmpty")
private val MARKER_NAME = Name.identifier("marker")

@OptIn(UnsafeDuringIrConstructionAPI::class, ObsoleteDescriptorBasedAPI::class)
private class DataApiIrVisitor(
    private val context: IrPluginContext
) : IrVisitorVoid() {

    /** Finder for stdlib declarations the generated bodies reference. */
    private val builtins = context.finderForBuiltins()

    private val requireNotNull = builtins.findFunctions(
        CallableId(FqName("kotlin"), Name.identifier("requireNotNull"))
    ).first { it.owner.parameters.size == 1 }

    private val anyHashCode: IrSimpleFunctionSymbol =
        context.irBuiltIns.anyClass.owner.functions.single { it.name == HASHCODE_NAME }.symbol

    private val stringType: IrType get() = context.irBuiltIns.stringType

    private val mutableListClass = context.irBuiltIns.mutableListClass

    /** `mutableListOf<E>()` — the no-argument overload returning an empty `MutableList`. */
    private val mutableListOf: IrSimpleFunctionSymbol = builtins.findFunctions(
        CallableId(FqName("kotlin.collections"), Name.identifier("mutableListOf"))
    ).first { function ->
        function.owner.parameters.none { it.kind == IrParameterKind.Regular }
    }

    /** `MutableList<E>.add(element: E): Boolean`. */
    private val mutableListAdd: IrSimpleFunctionSymbol =
        mutableListClass.owner.functions.single { function ->
            function.name == ADD_NAME &&
                function.parameters.count { it.kind == IrParameterKind.Regular } == 1
        }.symbol

    /** `Collection<E>.isEmpty(): Boolean`. */
    private val collectionIsEmpty: IrSimpleFunctionSymbol =
        context.irBuiltIns.collectionClass.owner.functions.single { function ->
            function.name == IS_EMPTY_NAME &&
                function.parameters.none { it.kind == IrParameterKind.Regular }
        }.symbol

    /** `IllegalArgumentException(message: String?)`. */
    private val illegalArgumentExceptionConstructor = builtins.findConstructors(
        ClassId(FqName("kotlin"), Name.identifier("IllegalArgumentException"))
    ).single { constructor ->
        val regular = constructor.owner.parameters.filter { it.kind == IrParameterKind.Regular }
        regular.size == 1 && regular.single().type.classOrNull == context.irBuiltIns.stringClass
    }

    override fun visitElement(element: IrElement) {
        element.acceptChildren(this, null)
    }

    /**
     * A builder the symbol processor wrote as source, recognised by the `@DataApiBuilder` marker.
     *
     * The processor declares everything a call site can *name* — the documented properties and
     * `build()` — and nothing else. What is added here is invisible to name resolution, which is
     * the rule that keeps the IDE honest without a compiler plugin of its own: private assignment
     * flags, setters that raise them, and the body of `build()`, declared in source as a stub.
     * The target class is read off `build()`'s return type, the builder being its sibling rather
     * than nested in it.
     */
    override fun visitClass(declaration: IrClass) {
        declaration.acceptChildren(this, null)
        if (!declaration.hasAnnotation(DATA_API_BUILDER_ANNOTATION_FQ_NAME)) return
        val build = declaration.functions.firstOrNull { function ->
            function.name == BUILD_NAME &&
                function.parameters.none { it.kind == IrParameterKind.Regular }
        } ?: return
        if (!build.isStub()) return
        val targetClass = build.returnType.classOrNull?.owner ?: return
        val constructor = targetClass.primaryConstructor ?: return
        val parameters = constructor.parameters.filter { it.kind == IrParameterKind.Regular }
        // a class carrying the marker by hand, without the shape the processor gives it
        if (parameters.any { parameter ->
                declaration.properties.none { it.name == parameter.name && it.setter != null }
            }
        ) return
        declareAssignmentFlags(declaration, parameters)
        generateAssignmentTracking(declaration, targetClass)
        generateBuildBody(build, targetClass)
    }

    /**
     * Declares, in IR only, the private `<property>$isAssigned` flag of every property whose value
     * alone cannot say whether it was assigned — one with a default value, and one typed as a bare
     * type parameter. They are declared here rather than in FIR, where a declaration is a name: a
     * builder's source shows everything a call site can resolve, so they exist only from the
     * backend on.
     */
    private fun declareAssignmentFlags(builderClass: IrClass, parameters: List<IrValueParameter>) {
        parameters
            .filter { it.defaultValue != null || isBareTypeParameter(it) }
            .forEach { parameter ->
                builderClass.addProperty {
                    name = assignedFlagName(parameter.name)
                    visibility = DescriptorVisibilities.PRIVATE
                    isVar = true
                    origin = IrDeclarationOrigin.GeneratedByPlugin(DataApiPluginKey)
                }.apply {
                    addBackingField {
                        type = context.irBuiltIns.booleanType
                        visibility = DescriptorVisibilities.PRIVATE
                    }
                }
            }
    }

    /**
     * Whether this function was declared in source for call sites to resolve and left for this pass
     * to write: its whole body is a call to `generatedByCompilerPlugin()`.
     */
    private fun IrSimpleFunction.isStub(): Boolean {
        val expression = when (val body = body) {
            is IrExpressionBody -> body.expression
            is IrBlockBody -> (body.statements.singleOrNull() as? IrReturn)?.value
            else -> null
        }
        return (expression as? IrCall)?.symbol?.owner?.kotlinFqName == GENERATED_BY_COMPILER_PLUGIN_FQ_NAME
    }

    /**
     * The `copy` extension the symbol processor declared beside a builder it wrote as source, or
     * `null` when [function] is not one: a stub, extending a `@DataApi` class, taking a block whose
     * receiver is a `@DataApiBuilder` class.
     */
    private fun sourceCopy(function: IrSimpleFunction): SourceCopy? {
        if (function.name != COPY_NAME || function.parent is IrClass || !function.isStub()) return null
        val receiver = function.parameters
            .singleOrNull { it.kind == IrParameterKind.ExtensionReceiver } ?: return null
        val block = function.parameters
            .singleOrNull { it.kind == IrParameterKind.Regular } ?: return null
        val targetClass = receiver.type.classOrNull?.owner
            ?.takeIf { it.isDataApiAnnotated() } ?: return null
        val builderClass = (block.type as? IrSimpleType)?.arguments?.firstOrNull()
            ?.typeOrNull?.classOrNull?.owner
            ?.takeIf { it.hasAnnotation(DATA_API_BUILDER_ANNOTATION_FQ_NAME) } ?: return null
        val members = BuilderMembers(
            builderClass = builderClass,
            constructor = builderClass.primaryConstructor ?: return null,
            buildFunction = builderClass.functions.firstOrNull { it.name == BUILD_NAME } ?: return null
        )
        return SourceCopy(targetClass, members, receiver)
    }

    private class SourceCopy(
        val targetClass: IrClass,
        val members: BuilderMembers,
        val receiver: IrValueParameter
    )

    override fun visitSimpleFunction(declaration: IrSimpleFunction) {
        sourceCopy(declaration)?.let { copy ->
            generateCopyBody(declaration, copy)
            return
        }
        val origin = declaration.origin
        if (origin !is IrDeclarationOrigin.GeneratedByPlugin || origin.pluginKey != DataApiPluginKey) {
            return
        }
        // all that FIR generates: the data members of a `@DataApi` class
        val owner = declaration.parent as? IrClass ?: return
        if (declaration.name in DATA_MEMBER_NAMES && owner.isDataApiAnnotated()) {
            generateDataClassMember(declaration)
        }
    }

    private fun IrClass.isDataApiAnnotated(): Boolean =
        hasAnnotation(DATA_API_ANNOTATION_FQ_NAME)

    /**
     * Fills `equals`/`hashCode`/`toString` by delegating to the compiler's own
     * [IrBasedDataClassMembersGenerator] — the same code path that generates these members for
     * `data` classes — over the `@DataApi` class's primary-constructor properties.
     */
    private fun generateDataClassMember(function: IrSimpleFunction) {
        val dataClass = function.parentAsClass
        val constructor = dataClass.primaryConstructor ?: return
        val properties = constructor.parameters
            .filter { it.kind == IrParameterKind.Regular }
            .map { parameter -> dataClass.properties.first { it.name == parameter.name } }
        val generator = dataClassMembersGenerator(dataClass)
        when (function.name) {
            EQUALS_NAME -> generator.generateEqualsMethod(function, properties)
            HASHCODE_NAME -> generator.generateHashCodeMethod(function, properties)
            TO_STRING_NAME -> generator.generateToStringMethod(function, properties)
        }
    }

    private fun dataClassMembersGenerator(dataClass: IrClass): IrBasedDataClassMembersGenerator =
        object : IrBasedDataClassMembersGenerator(
            context = context,
            symbolTable = context.symbolTable,
            irClass = dataClass,
            fqName = dataClass.kotlinFqName,
            origin = IrDeclarationOrigin.GeneratedByPlugin(DataApiPluginKey),
            forbidDirectFieldAccess = false,
            generateBodies = true
        ) {
            override fun getProperty(irValueParameter: IrValueParameter?): IrProperty =
                dataClass.properties.single { it.name == irValueParameter!!.name }

            override fun generateSyntheticFunctionParameterDeclarations(irFunction: IrFunction) {}

            override fun getHashCodeFunctionInfo(type: IrType): HashCodeFunctionInfo =
                object : HashCodeFunctionInfo {
                    override val symbol: IrSimpleFunctionSymbol =
                        // an array hashes by content, exactly as in a `data` class — its own
                        // `hashCode` is `Any`'s, which would hash by identity
                        if (type.classifierOrNull.isArrayOrPrimitiveArray) {
                            context.irBuiltIns.dataClassArrayMemberHashCodeSymbol
                        } else {
                            type.hashCodeSymbol()
                        }

                    override fun commitSubstituted(
                        irMemberAccessExpression: IrMemberAccessExpression<*>
                    ) {
                    }
                }
        }

    /** The member `hashCode` of [this] type, falling back to `Any.hashCode` (virtual dispatch). */
    private fun IrType.hashCodeSymbol(): IrSimpleFunctionSymbol =
        classOrNull?.owner?.functions?.firstOrNull {
            it.name == HASHCODE_NAME &&
                it.dispatchReceiverParameter != null &&
                it.parameters.none { parameter -> parameter.kind == IrParameterKind.Regular }
        }?.symbol ?: anyHashCode

    /**
     * Makes every property of [builderClass] that carries an `$isAssigned` flag record its own
     * assignment, so that `build()` can tell "left unset" from "explicitly assigned `null`" — a
     * distinction the property value alone cannot carry, since the builder types every property as
     * nullable. The private `<property>$isAssigned` flag declared by [declareAssignmentFlags] is
     * initialized to `false` and flipped by the property's setter, whose body is replaced with:
     *
     * ```
     * set(value) {
     *     field = value
     *     greeting$isAssigned = true
     * }
     * ```
     *
     * `copy` drives the very same setters, so a copied instance carries its nulls over faithfully
     * instead of having them re-defaulted.
     */
    private fun generateAssignmentTracking(builderClass: IrClass, targetClass: IrClass) {
        val constructor = targetClass.primaryConstructor ?: return
        constructor.parameters
            .filter { it.kind == IrParameterKind.Regular }
            .forEach { parameter ->
                val property = builderClass.properties.first { it.name == parameter.name }
                val flagField = builderClass.assignmentFlagOf(parameter)
                    ?.backingField ?: return@forEach
                val field = property.backingField ?: return@forEach
                val setter = property.setter ?: return@forEach
                val value = setter.parameters.first { it.kind == IrParameterKind.Regular }
                val setterReceiver = setter.dispatchReceiverParameter ?: return@forEach
                DeclarationIrBuilder(context, flagField.symbol).run {
                    flagField.initializer = irExprBody(irFalse())
                }
                DeclarationIrBuilder(context, setter.symbol).run {
                    setter.body = irBlockBody {
                        +irSetField(irGet(setterReceiver), field, irGet(value))
                        +irSetField(irGet(setterReceiver), flagField, irTrue())
                    }
                }
            }
    }

    /** The `<property>$isAssigned` flag of [parameter]'s builder property, if it has one. */
    private fun IrClass.assignmentFlagOf(parameter: IrValueParameter): IrProperty? =
        properties.firstOrNull { it.name == assignedFlagName(parameter.name) }

    /**
     * Whether [parameter] is typed as a bare type parameter — `val data: T`, not `T?` or `List<T>`.
     *
     * Such a property is *declared* non-null yet legitimately holds `null` whenever the caller
     * instantiates that type parameter with a nullable type, so neither its declared nullability nor
     * its value can say whether the caller supplied it. Its `$isAssigned` flag can.
     *
     * That is true only of a type parameter a nullable type can instantiate — an unbounded one,
     * or one whose every bound is nullable. A `T : Any` or a `T : Comparable<T>` never holds
     * `null`, and is a required property like any other — and neither does a definitely non-null
     * `T & Any`, whatever the bounds of its `T`.
     */
    private fun isBareTypeParameter(parameter: IrValueParameter): Boolean {
        val typeParameter = (parameter.type.classifierOrNull as? IrTypeParameterSymbol)?.owner
            ?: return false
        val type = parameter.type
        if (type is IrSimpleType && type.nullability == SimpleTypeNullability.DEFINITELY_NOT_NULL) {
            return false
        }
        return !type.isMarkedNullable() && typeParameter.superTypes.all { it.isNullable() }
    }

    /**
     * The constructor `build()` calls for a class whose primary constructor declares default
     * values, or `null` for a class declaring none, which is built through the primary
     * constructor itself.
     *
     * A default value has to be evaluated **in the file declaring it**. A copy of the expression
     * inlined into `build()` lives in the builder's file, and incremental compilation recompiles
     * the two files independently: an edited default left the builder with the old expression,
     * and a builder recompiled alone found only the stub a class loaded from binaries has for
     * one. So the class gets a constructor of its own, e.g. for
     * `class Person(val name: String, val greeting: String = "hi $name")`:
     *
     * ```
     * internal constructor(
     *     name: String,
     *     greeting: String?,
     *     greeting$isAssigned: Boolean,
     *     marker: DataApiConstructorMarker?
     * ) {
     *     val greeting0 = if (greeting$isAssigned) greeting else "hi $name"
     *     this(name, greeting0)
     * }
     * ```
     *
     * Omitting an argument is a structural property of a call, while the builder only learns at
     * runtime which properties were assigned — hence a flag per defaulted property, and the
     * default expressions copied here, resolved in declaration order and rewired to the values
     * resolved before them, so that a default referring to a preceding property observes what
     * the primary constructor would have seen. The trailing marker, always `null`, keeps the
     * signature from clashing with a constructor the class declares.
     *
     * The constructor is declared in IR alone and registered as visible in metadata, which is
     * where a builder compiled without the class's file finds it.
     */
    fun defaultsConstructorOf(targetClass: IrClass): IrConstructor? {
        val primary = targetClass.primaryConstructor ?: return null
        val parameters = primary.parameters.filter { it.kind == IrParameterKind.Regular }
        if (parameters.none { it.defaultValue != null }) return null
        targetClass.constructors.firstOrNull { it.isDefaultsConstructor() }?.let { return it }
        val file = targetClass.fileOrNull ?: error(
            "@DataApi: '${targetClass.kotlinFqName}' was compiled without the constructor its " +
                "builder calls; rebuild the module declaring it"
        )
        val marker = context.finderForSource(file).findClass(DATA_API_CONSTRUCTOR_MARKER_CLASS_ID)
            ?: error(
                "@DataApi: '$DATA_API_CONSTRUCTOR_MARKER_CLASS_ID' is not on the classpath; " +
                    "the xemantic-kotlin-data-api-annotations version has to match the plugin's"
            )
        val constructor = targetClass.addConstructor {
            visibility = DescriptorVisibilities.INTERNAL
            origin = IrDeclarationOrigin.GeneratedByPlugin(DataApiPluginKey)
        }
        val values = parameters.associateWith { parameter ->
            constructor.addValueParameter(
                parameter.name,
                if (parameter.defaultValue != null) parameter.type.makeNullable() else parameter.type
            )
        }
        val flags = parameters
            .filter { it.defaultValue != null }
            .associateWith { parameter ->
                constructor.addValueParameter(
                    assignedFlagName(parameter.name), context.irBuiltIns.booleanType
                )
            }
        constructor.addValueParameter(MARKER_NAME, marker.defaultType.makeNullable())
        constructor.body = DeclarationIrBuilder(context, constructor.symbol).irBlockBody {
            val resolved = mutableMapOf<IrValueParameter, IrValueDeclaration>()
            parameters.forEach { parameter ->
                val value = values.getValue(parameter)
                val default = parameter.defaultValue
                resolved[parameter] = if (default == null) value else irTemporary(
                    irIfThenElse(
                        parameter.type,
                        irGet(flags.getValue(parameter)),
                        // `build()` has already established that an assigned value is one the
                        // parameter takes
                        if (parameter.type.isMarkedNullable()) irGet(value)
                        else irImplicitCast(irGet(value), parameter.type),
                        default.expression
                            .deepCopyWithSymbols(constructor)
                            .bindToResolved(resolved)
                    ),
                    nameHint = parameter.name.asString(),
                    irType = parameter.type
                )
            }
            +irDelegatingConstructorCall(primary).apply {
                targetClass.typeParameters.forEachIndexed { index, typeParameter ->
                    typeArguments[index] = typeParameter.defaultType
                }
                parameters.forEach { parameter ->
                    arguments[parameter] = irGet(resolved.getValue(parameter))
                }
            }
        }
        context.metadataDeclarationRegistrar.registerConstructorAsMetadataVisible(constructor)
        return constructor
    }

    private fun IrConstructor.isDefaultsConstructor(): Boolean =
        parameters.lastOrNull { it.kind == IrParameterKind.Regular }?.type?.classFqName ==
            DATA_API_CONSTRUCTOR_MARKER_FQ_NAME

    /**
     * Rewires references to the primary constructor's parameters, which a copied default
     * expression carries over, to the values already resolved in their place.
     */
    private fun IrExpression.bindToResolved(
        resolved: Map<IrValueParameter, IrValueDeclaration>
    ): IrExpression = transform(
        object : IrElementTransformerVoid() {
            override fun visitGetValue(expression: IrGetValue): IrExpression {
                val value = resolved[expression.symbol.owner as? IrValueParameter]
                    ?: return expression
                return IrGetValueImpl(
                    expression.startOffset, expression.endOffset, value.type, value.symbol
                )
            }
        },
        null
    )

    /**
     * `build()`: validates that every required property was set, collecting **all** missing ones
     * into a single `IllegalArgumentException`, then constructs the instance, e.g. for
     * `class Person(val name: String, val age: Int?, val greeting: String = "hi $name")`:
     *
     * ```
     * fun build(): Person {
     *     val missing = mutableListOf<String>()
     *     if (name == null) missing.add("name")
     *     if (greeting$isAssigned && greeting == null) missing.add("greeting")
     *     if (!missing.isEmpty())
     *         throw IllegalArgumentException("Cannot build Person: missing required properties $missing")
     *     return Person(requireNotNull(name), age, greeting, greeting$isAssigned, null)
     * }
     * ```
     *
     * A property with a default value is handed over as it stands, together with its flag, to
     * the constructor [defaultsConstructorOf] declares in the class, which is where the default
     * is evaluated. A class declaring no default value is built through its primary constructor.
     *
     * Whether a default applies is decided by the `<property>$isAssigned` flag maintained by
     * [generateAssignmentTracking], never by the property being `null` — so an explicit
     * `greeting = null` is honoured as a null rather than silently selecting the default. A
     * defaulted property is therefore *required* only in the narrow sense of being explicitly
     * assigned `null` while its constructor parameter is non-nullable.
     */
    private fun generateBuildBody(function: IrSimpleFunction, targetClass: IrClass) {
        val builderClass = function.parentAsClass
        val constructor = targetClass.primaryConstructor ?: return
        val receiver = function.dispatchReceiverParameter ?: return
        val regularParameters = constructor.parameters.filter { it.kind == IrParameterKind.Regular }
        // everything read off the constructor is typed with the class's type parameters, while this
        // body lives in the builder, which mirrors them onto its own
        val toBuilder = targetClass.typeParameterRemapperTo(builderClass)
        val builderTypeArguments = builderClass.typeParameters.map { it.defaultType }
        val builder = DeclarationIrBuilder(context, function.symbol)
        function.body = builder.irBlockBody {

            fun builderValue(parameter: IrValueParameter): IrExpression {
                val getter = builderClass.properties.first { it.name == parameter.name }.getter!!
                return irCall(getter).apply {
                    arguments[getter.dispatchReceiverParameter!!] = irGet(receiver)
                }
            }

            // read off the backing field rather than through a getter: a flag declared in IR
            // only, for a builder written as source, has none
            fun assignedFlag(parameter: IrValueParameter): IrExpression = irGetField(
                irGet(receiver),
                builderClass.assignmentFlagOf(parameter)!!.backingField!!
            )

            /**
             * What makes [parameter] missing, or `null` when nothing can — it is either optional or
             * always resolvable.
             */
            fun missingCondition(parameter: IrValueParameter): IrExpression? {
                // *declared* nullability, not `isNullable()`: an unbounded type parameter is
                // nullable by its `Any?` bound, yet a property typed `T` rather than `T?` is one the
                // caller is still expected to supply
                if (parameter.type.isMarkedNullable()) return null
                val flagged = builderClass.assignmentFlagOf(parameter) != null
                return when {
                    // a bare type parameter holds `null` legitimately — for `Response<String?, …>`
                    // it is a `String?` — so what makes it missing is not having been assigned at
                    // all, which only its flag can tell. With a default value it can never be
                    // missing: unassigned simply falls back to that default
                    isBareTypeParameter(parameter) && flagged ->
                        if (parameter.defaultValue != null) null
                        else irEquals(assignedFlag(parameter), irFalse())
                    // a defaulted property can only go missing by an explicit `= null`
                    parameter.defaultValue != null && flagged -> irIfThenElse(
                        context.irBuiltIns.booleanType,
                        assignedFlag(parameter),
                        irEqualsNull(builderValue(parameter)),
                        irFalse()
                    )
                    else -> irEqualsNull(builderValue(parameter))
                }
            }

            val requiredParameters = regularParameters.filter { missingCondition(it) != null }
            if (requiredParameters.isNotEmpty()) {
                val missing = irTemporary(
                    irCall(mutableListOf, mutableListClass.typeWith(stringType), listOf(stringType))
                )
                requiredParameters.forEach { parameter ->
                    +irIfThen(
                        context.irBuiltIns.unitType,
                        missingCondition(parameter)!!,
                        irCall(mutableListAdd).apply {
                            arguments[mutableListAdd.owner.dispatchReceiverParameter!!] = irGet(missing)
                            arguments[mutableListAdd.owner.parameters.first { it.kind == IrParameterKind.Regular }] =
                                irString(parameter.name.asString())
                        }
                    )
                }
                +irIfThen(
                    context.irBuiltIns.unitType,
                    // missing.isEmpty() == false  ->  missing.isNotEmpty()
                    irEquals(
                        irCall(collectionIsEmpty).apply {
                            arguments[collectionIsEmpty.owner.dispatchReceiverParameter!!] = irGet(missing)
                        },
                        irFalse()
                    ),
                    IrThrowImpl(
                        startOffset,
                        endOffset,
                        context.irBuiltIns.nothingType,
                        irCallConstructor(illegalArgumentExceptionConstructor, emptyList()).apply {
                            arguments[illegalArgumentExceptionConstructor.owner.parameters.first { it.kind == IrParameterKind.Regular }] =
                                irConcat().apply {
                                    arguments.add(
                                        irString("Cannot build ${targetClass.name.asString()}: missing required properties ")
                                    )
                                    arguments.add(irGet(missing))
                                }
                        }
                    )
                )
            }

            /** `value` for a nullable parameter, `requireNotNull(value)` for a required one. */
            fun asDeclared(parameter: IrValueParameter, value: IrExpression): IrExpression {
                val type = toBuilder.remapType(parameter.type)
                if (type.isMarkedNullable()) return value
                // a bare type parameter must not be asserted non-null: `null` is what a
                // `Response<String?, …>` legitimately holds, and `requireNotNull` would reject it.
                // The flag has already established that the caller assigned this value, so it is
                // taken as the `T` it was assigned as
                if (isBareTypeParameter(parameter) &&
                    builderClass.assignmentFlagOf(parameter) != null
                ) {
                    return irImplicitCast(value, type)
                }
                // `requireNotNull` is bounded by `T : Any`, which a bare type parameter does not
                // satisfy — its definitely-non-null form does
                val notNull = type.makeNotNull()
                return irCall(requireNotNull, notNull, listOf(notNull)).apply {
                    arguments[requireNotNull.owner.parameters.first()] = value
                }
            }

            val defaults = defaultsConstructorOf(targetClass)
            val target = defaults ?: constructor
            // the builder's source names no constructor, so nothing else tells incremental
            // compilation that this file depends on the signature of one
            this@DataApiIrVisitor.context.recordLookup(target, function.file)
            // by position rather than by name: a property may well be called `marker` too
            val targetParameters = target.parameters.filter { it.kind == IrParameterKind.Regular }
            val constructorCall = irCallConstructor(target.symbol, builderTypeArguments)
                .apply { type = function.returnType }
            var flagIndex = regularParameters.size
            regularParameters.forEachIndexed { index, parameter ->
                val defaulted = defaults != null && parameter.defaultValue != null
                constructorCall.arguments[targetParameters[index]] =
                    if (defaulted) builderValue(parameter)
                    else asDeclared(parameter, builderValue(parameter))
                if (defaulted) {
                    constructorCall.arguments[targetParameters[flagIndex++]] = assignedFlag(parameter)
                }
            }
            if (defaults != null) constructorCall.arguments[targetParameters.last()] = irNull()
            +irReturn(constructorCall)
        }
    }

    /** The builder of a `@DataApi` class, together with the two members `copy` drives it through. */
    private class BuilderMembers(
        val builderClass: IrClass,
        val constructor: IrConstructor,
        val buildFunction: IrSimpleFunction
    )

    /**
     * Emits `block(instance); return instance.build()` — the tail of `copy`.
     *
     * `build()` is typed by [resultType] rather than by its own return type, which is written in
     * terms of the builder's type parameters: at this call site the receiver is a builder for the
     * *caller's* `T`, so that is what the call produces.
     */
    private fun IrBlockBodyBuilder.applyBlockAndBuild(
        instance: IrVariable,
        block: IrValueParameter,
        buildFunction: IrSimpleFunction,
        resultType: IrType
    ) {
        val invoke = context.irBuiltIns.functionN(1).functions.first { it.name == INVOKE_NAME }
        +irCall(invoke.symbol, context.irBuiltIns.unitType).apply {
            arguments[invoke.dispatchReceiverParameter!!] = irGet(block)
            arguments[invoke.parameters.first { it.kind == IrParameterKind.Regular }] =
                irGet(instance)
        }
        +irReturn(
            irCall(buildFunction.symbol, resultType).apply {
                arguments[buildFunction.dispatchReceiverParameter!!] = irGet(instance)
            }
        )
    }

    /**
     * `copy(block)`: pre-populates a fresh builder from the receiver's current property values,
     * applies the caller's `block` (which may override any of them), then delegates to `build()` —
     * the `@DataApi` analogue of a `data` class `copy`, but driven by the builder DSL, e.g.
     *
     * ```
     * fun Person.copy(block: PersonBuilder.() -> Unit): Person {
     *     val b = PersonBuilder()
     *     b.name = this.name
     *     b.age = this.age
     *     block(b)
     *     return b.build()
     * }
     * ```
     *
     * Because the result flows through `build()`, the same required-property validation applies: a
     * block that clears a required property (`name = null`) fails exactly as a fresh build would.
     *
     * A non-public property is not carried over, and takes its declared default instead: this
     * function lives in the builder's file, not the class's, and nothing there can read such a
     * property — not even as IR, the JVM's synthetic-accessor lowering being a per-file phase.
     */
    private fun generateCopyBody(function: IrSimpleFunction, copy: SourceCopy) {
        val targetClass = copy.targetClass
        val members = copy.members
        val receiver = copy.receiver
        // an extension declares type parameters of its own, mirroring the class's
        val typeArguments = function.typeParameters.map { it.defaultType }
        val constructor = targetClass.primaryConstructor ?: return
        val regularParameters = constructor.parameters
            .filter { it.kind == IrParameterKind.Regular }
            .filter { parameter ->
                val visibility = targetClass.properties.first { it.name == parameter.name }.visibility
                visibility == DescriptorVisibilities.PUBLIC ||
                    visibility == DescriptorVisibilities.INTERNAL
            }
        val block = function.parameters.first { it.kind == IrParameterKind.Regular }
        val builderType = members.builderClass.symbol.typeWith(typeArguments)
        val builder = DeclarationIrBuilder(context, function.symbol)
        function.body = builder.irBlockBody {
            val instance = irTemporary(
                irCallConstructor(members.constructor.symbol, typeArguments)
                    .apply { type = builderType },
                irType = builderType
            )
            regularParameters.forEach { parameter ->
                val getter = targetClass.properties.first { it.name == parameter.name }.getter!!
                val setter = members.builderClass.properties.first { it.name == parameter.name }.setter!!
                +irCall(setter).apply {
                    arguments[setter.dispatchReceiverParameter!!] = irGet(instance)
                    arguments[setter.parameters.first { it.kind == IrParameterKind.Regular }] =
                        irCall(getter).apply {
                            arguments[getter.dispatchReceiverParameter!!] = irGet(receiver)
                        }
                }
            }
            applyBlockAndBuild(instance, block, members.buildFunction, function.returnType)
        }
    }

    /**
     * Maps the type parameters of [this] class onto the ones [mirror] copied from it, so that a
     * type or an expression lifted out of the class can be re-typed for a body generated into the
     * mirroring class. Empty — and so an identity remapper — for a non-generic class.
     */
    private fun IrClass.typeParameterRemapperTo(mirror: IrClass): TypeRemapper =
        IrTypeParameterRemapper(typeParameters.zip(mirror.typeParameters).toMap())

}
