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

package com.xemantic.kotlin.data.api.compiler.fir

import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.descriptors.Visibilities
import org.jetbrains.kotlin.descriptors.Visibility
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.unwrapLValue
import org.jetbrains.kotlin.descriptors.java.JavaVisibilities
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.containingClassLookupTag
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.hasAnnotation
import org.jetbrains.kotlin.fir.declarations.utils.isCompanion
import org.jetbrains.kotlin.fir.expressions.FirCallableReferenceAccess
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirGetClassCall
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.expressions.FirThisReceiverExpression
import org.jetbrains.kotlin.fir.resolve.isSubclassOf
import org.jetbrains.kotlin.fir.resolve.toRegularClassSymbol
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.JvmStandardClassIds
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.utils.isConst
import org.jetbrains.kotlin.fir.declarations.utils.isLocal
import org.jetbrains.kotlin.fir.declarations.utils.modality
import org.jetbrains.kotlin.fir.declarations.utils.visibility
import org.jetbrains.kotlin.fir.expressions.FirResolvable
import org.jetbrains.kotlin.fir.references.toResolvedCallableSymbol
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.resolve.getSuperClassSymbolOrAny
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.fir.resolve.toSymbol
import org.jetbrains.kotlin.fir.scopes.getFunctions
import org.jetbrains.kotlin.fir.scopes.unsubstitutedScope
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.types.ConeFlexibleType
import org.jetbrains.kotlin.fir.types.isNullableAny
import org.jetbrains.kotlin.fir.unwrapFakeOverrides
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * The reason `@DataApi` cannot generate for this class that only a **resolved** class can tell —
 * `null` when there is none.
 *
 * [dataApiViolation] is read as early as supertype resolution, so it sees unresolved syntax and
 * nothing else. The rules here need a supertype's members or a resolved default expression, and
 * are therefore the checker's alone: the generator and the status transformer run long before
 * either exists. That costs nothing, since a class these reject is still generated for
 * consistently, and the one diagnostic stops the compilation before the backend that would have
 * crashed on it, or emitted a class failing to load.
 */
internal fun FirClassSymbol<*>.resolvedDataApiViolation(
    context: CheckerContext,
    requireBuilder: Boolean
): String? = finalDataMemberViolation(context)
    ?: inaccessibleDefaultViolation(context.session)
    ?: if (requireBuilder) missingBuilderViolation(context.session) else null

/**
 * The symbol processor generated no builder for this class, which leaves it with constructors
 * lowered out of reach and nothing to call instead — and the call site with an "Argument type
 * mismatch" against the constructor for an explanation.
 *
 * It happens to a class the processor never saw: one declared outside `commonMain` in a
 * multiplatform project, where generation is a single pass over the common code, or anywhere
 * at all when the processor is not applied.
 */
private fun FirClassSymbol<*>.missingBuilderViolation(session: FirSession): String? {
    val className = classId.shortClassName
    // named as the processor names it: the names of the enclosing classes run together
    val builderName = classId.relativeClassName.pathSegments().joinToString("") + "Builder"
    val builderId = ClassId(classId.packageFqName, Name.identifier(builderName))
    if (session.symbolProvider.getClassLikeSymbolByClassId(builderId) != null) return null
    return "'@DataApi' generates the builder DSL of '$className' with a symbol processor, but " +
        "there is no '$builderName' — the processor did not run over the source set declaring " +
        "'$className'; in a multiplatform project it runs over 'commonMain' alone"
}

/**
 * A generated `equals`, `hashCode` or `toString` would override one a superclass declares
 * `final`. Nothing reports that for a plugin-generated override, and the class compiles into one
 * the JVM refuses to load.
 *
 * The member is looked up in the superclass's **scope**, never among its raw declarations: the
 * scope answers for the whole hierarchy at once, and it is the only place a Java class has
 * resolved parameter types — a Java declaration read directly still carries the type reference
 * of the Java model, and asking for its resolved type is a `ClassCastException`.
 */
private fun FirClassSymbol<*>.finalDataMemberViolation(context: CheckerContext): String? {
    val session = context.session
    val scope = (getSuperClassSymbolOrAny(session) ?: return null).unsubstitutedScope(
        session,
        context.scopeSession,
        withForcedTypeCalculator = false,
        memberRequiredPhase = null
    )
    generatedDataMemberNames(this).forEach { name ->
        val member = scope.getFunctions(name).firstOrNull { it.isDataMember(name, session) }
            ?: return@forEach
        if (member.modality == Modality.FINAL) {
            // the scope of a generic superclass hands out a substituted copy of the member
            val declaring = member.unwrapFakeOverrides().containingClassLookupTag()
            return "'@DataApi' generates '$name' for '${classId.shortClassName}', but its " +
                "superclass '${declaring?.classId?.shortClassName}' declares '$name' final"
        }
    }
    return null
}

/**
 * Whether this function is the `Any` member called [name]. Matched by its full signature, which
 * a resolved class allows: a superclass may be a Java one, where nothing says `override` — and
 * where the parameter of `equals` is the flexible `Any!`, and not `Any?`.
 *
 * The full signature is more than the value parameters: a member extension (`fun Int.toString()`),
 * or an overload with context parameters, shares the name and their number without overriding
 * anything — and, being final by default, would be reported as the final member.
 */
private fun FirNamedFunctionSymbol.isDataMember(name: Name, session: FirSession): Boolean {
    if (receiverParameterSymbol != null || contextParameterSymbols.isNotEmpty()) return false
    val parameters = valueParameterSymbols
    if (name != EQUALS_NAME) return parameters.isEmpty()
    val type = parameters.singleOrNull()?.resolvedReturnType?.fullyExpandedType(session)
        ?: return false
    return type.isNullableAny || (type is ConeFlexibleType && type.upperBound.isNullableAny)
}

/**
 * A default value refers to a declaration that is out of reach of the generated builder.
 *
 * `build()` evaluates a copy of each default expression, from the builder's own file — so a
 * `private` top-level or companion member it refers to needs an accessor synthesized across
 * files, which the JVM backend cannot do and crashes over. A `const` is exempt, being inlined
 * into the expression before that, and so is whatever the default declares itself — a member of
 * an anonymous object, say — which is copied along with the expression referring to it.
 */
@OptIn(DirectDeclarationsAccess::class, SymbolInternals::class)
private fun FirClassSymbol<*>.inaccessibleDefaultViolation(session: FirSession): String? {
    val constructor = declarationSymbols
        .filterIsInstance<FirConstructorSymbol>()
        .firstOrNull { it.isPrimary }
        ?: return null
    constructor.valueParameterSymbols.forEach { parameter ->
        val default = parameter.fir.defaultValue ?: return@forEach
        val finder = InaccessibleReferenceFinder(session, builderPackage = classId.packageFqName)
        default.accept(finder)
        finder.found?.let { (visibility, reference, remedy) ->
            return "'@DataApi' does not support a default value referring to a " +
                "'$visibility' declaration, but the default of '${parameter.name}' refers to " +
                "$reference — the builder evaluates the default from a file of its own; " +
                "make $reference $remedy"
        }
    }
    return null
}

private val JAVA_VISIBILITIES = setOf(
    JavaVisibilities.PackageVisibility,
    JavaVisibilities.ProtectedAndPackage,
    JavaVisibilities.ProtectedStaticVisibility
)

/** What a default refers to and cannot: how it is hidden, what it is, and what would unhide it. */
private data class InaccessibleReference(
    val visibility: String,
    val reference: String,
    val remedy: String
)

/**
 * Finds the first reference a file of [builderPackage] other than the one declaring it cannot
 * make.
 */
private class InaccessibleReferenceFinder(
    private val session: FirSession,
    private val builderPackage: FqName
) : FirVisitorVoid() {

    var found: InaccessibleReference? = null

    // the anonymous objects and local classes the default declares, around the element visited
    private val declaredClasses = ArrayDeque<FirClassSymbol<*>>()

    // the receivers that are there in name only, no instance being read through them
    private val nominalReceivers = HashSet<FirExpression>()

    override fun visitElement(element: FirElement) {
        if (found != null) return
        if (element is FirResolvable) {
            // a member inherited from a generic class is a substituted copy filed under the
            // class inheriting it, and under that class's package: reach is a question of the
            // declaration the copy stands for
            val symbol = element.calleeReference.toResolvedCallableSymbol()?.unwrapFakeOverrides()
            if (symbol != null) {
                // read, a constant is inlined into the expression before reach is a question,
                // and nothing is left of the access but a receiver that is more than a name,
                // which is still evaluated; referred to (`::LIMIT`), it is a property like the
                // next one, bound to the instance it is a member of
                if (symbol is FirPropertySymbol && symbol.isConst &&
                    element !is FirCallableReferenceAccess
                ) {
                    (element as? FirQualifiedAccessExpression)
                        ?.explicitReceiver
                        ?.takeUnless { it is FirResolvedQualifier }
                        ?.accept(this)
                    return
                }
                if (symbol.isInaccessible()) {
                    found = symbol.inaccessibleReference()
                    return
                }
                if (element is FirQualifiedAccessExpression) {
                    element.findNominalReceivers(symbol)
                }
            }
        }
        // the name a longer one begins with: `Config` in `Config.Mode`, or in `Config.Companion`
        if (element is FirResolvedQualifier) {
            element.explicitParent?.let { nominalReceivers += it }
        }
        // a class literal names the class, and reads no instance of it
        if (element is FirGetClassCall) {
            (element.argument as? FirResolvedQualifier)?.let { nominalReceivers += it }
        }
        // a property within reach may still keep its setter out of it — and a reference to the
        // property, which is a mutable one where the property is declared, calls the setter
        // just as an assignment does
        if (element is FirVariableAssignment || element is FirCallableReferenceAccess) {
            val reference = when (element) {
                is FirVariableAssignment -> element.unwrapLValue()?.calleeReference
                else -> (element as FirCallableReferenceAccess).calleeReference
            }
            val property = (reference?.toResolvedCallableSymbol() as? FirPropertySymbol)
                ?.unwrapFakeOverrides()
            val setter = property?.setterSymbol?.visibility
            if (setter != null && property.isInaccessible(setter)) {
                found = property.inaccessibleReference(setter, setter = true)
                return
            }
        }
        if (element is FirExpression && element.isPrivateCompanion()) return
        if (element is FirClass) {
            declaredClasses.addLast(element.symbol)
            element.acceptChildren(this)
            declaredClasses.removeLast()
        } else {
            element.acceptChildren(this)
        }
    }

    // decided by what *is* within reach rather than by a list of what is not: Java has
    // visibilities of its own, and one this did not think of should be reported, not crash
    private fun FirCallableSymbol<*>.isInaccessible(
        visibility: Visibility = this.visibility
    ): Boolean = when {
        // no declaration at all, but the conversion of a lambda into a `fun interface`, which
        // takes the visibility of the interface — and a class out of reach by name is not out
        // of reach of a copied expression, as the constructor of a private class shows
        origin == FirDeclarationOrigin.SamConstructor -> false
        else -> isInaccessible(visibility, callableId?.packageName)
    }

    private fun FirCallableSymbol<*>.isInaccessible(
        visibility: Visibility,
        declaringPackage: FqName?
    ): Boolean = when (visibility) {
        Visibilities.Public, Visibilities.Internal, Visibilities.Local -> false
        // the builder is no subclass, so of `protected` it only has the package half, which
        // is the JVM's to give: Kotlin's own `protected` is compiled into the very same thing
        JavaVisibilities.PackageVisibility -> declaringPackage != builderPackage
        Visibilities.Protected, in JAVA_VISIBILITIES ->
            declaringPackage != builderPackage && !isInheritedByTheDefault()
        else -> !isDeclaredByTheDefault()
    }

    /**
     * Tells the receivers of this access to [symbol] that no instance is read through.
     *
     * One is a qualifier that only names what follows it: `Config` in `Config.Mode.FAST` or in
     * `Config.Nested()` is typed as the companion object of a class that has one, and still
     * stands for nothing but the class — as does the companion itself in front of a class
     * nested in it. The other is the companion a `@JvmField` is declared
     * in — such a property is a static field of the class the companion belongs to, read
     * without the companion's instance. That is true of a companion alone: any other receiver
     * of a `@JvmField` is an instance like the next one, and is visited as such. And it is
     * true of a read alone: a reference to the property (`Companion::FIELD`) is bound to the
     * companion's instance, which it captures.
     */
    private fun FirQualifiedAccessExpression.findNominalReceivers(symbol: FirCallableSymbol<*>) {
        val qualifier = explicitReceiver
        if (qualifier is FirResolvedQualifier &&
            qualifier !== dispatchReceiver &&
            qualifier !== extensionReceiver
        ) {
            nominalReceivers += qualifier
        }
        if (symbol is FirPropertySymbol && symbol.isJvmField() &&
            this !is FirCallableReferenceAccess
        ) {
            dispatchReceiver?.let { nominalReceivers += it }
        }
    }

    private fun FirPropertySymbol.isJvmField(): Boolean {
        val jvmField = JvmStandardClassIds.Annotations.JvmField
        // the annotation is the field's, which is where the compiler files it
        return hasAnnotation(jvmField, session) ||
            backingFieldSymbol?.hasAnnotation(jvmField, session) == true
    }

    /**
     * A member of an anonymous object or a local class. A default cannot refer to a local
     * declaration other than its own, so such a member is one the builder gets a copy of.
     */
    private fun FirCallableSymbol<*>.isDeclaredByTheDefault(): Boolean =
        containingClassLookupTag()?.toSymbol(session)?.isLocal == true

    /**
     * A `protected` member referred to from inside an anonymous object or a local class that
     * extends the class declaring it — the constructor that object calls as its supertype's,
     * first of all. The object is copied into the builder's file whole, and is as much of a
     * subclass there.
     */
    private fun FirCallableSymbol<*>.isInheritedByTheDefault(): Boolean {
        val owner = containingClassLookupTag() ?: return false
        return declaredClasses.any {
            it.isSubclassOf(owner, session, isStrict = true, lookupInterfaces = true)
        }
    }

    private fun FirCallableSymbol<*>.inaccessibleReference(
        visibility: Visibility = this.visibility,
        setter: Boolean = false
    ): InaccessibleReference {
        val declaringClass = containingClassLookupTag()?.classId?.shortClassName
        return InaccessibleReference(
            visibility = when (visibility) {
                Visibilities.Private, Visibilities.PrivateToThis -> "private"
                JavaVisibilities.PackageVisibility -> "package-private"
                else -> "protected"
            },
            // a constructor has no name of its own to print, only `<init>`
            reference = when {
                this is FirConstructorSymbol -> "the constructor of '$declaringClass'"
                setter -> "the setter of '$name'"
                else -> "'$name'"
            },
            // a Java declaration has no `internal` to be made
            remedy = if (visibility in JAVA_VISIBILITIES) "public" else "internal"
        )
    }

    /**
     * Whether this expression is the instance of a `private` companion object, named or implied
     * as a receiver — reporting it when it is. Named in any way: by the class it belongs to, as
     * `Companion`, or by a name of its own.
     *
     * The members of such a companion may well be public, and still none of them is within
     * reach: the instance is held in a private static field of the class the companion belongs
     * to, on the JVM, so that reading it from another file takes the very accessor a private
     * member does. A `protected` companion is no such problem, nor is a private `object` or
     * class that is not a companion, whose instance is its own to hold.
     */
    private fun FirExpression.isPrivateCompanion(): Boolean {
        if (this !is FirResolvedQualifier && this !is FirThisReceiverExpression) return false
        if (this in nominalReceivers) return false
        val companion = resolvedType.toRegularClassSymbol(session) ?: return false
        if (!companion.isCompanion || companion.isLocal) return false
        if (companion.visibility != Visibilities.Private) return false
        val owner = companion.classId.outerClassId?.shortClassName
        found = InaccessibleReference(
            visibility = "private",
            reference = "the companion object of '$owner'",
            remedy = "internal"
        )
        return true
    }

}
