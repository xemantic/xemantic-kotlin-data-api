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
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.containingClassLookupTag
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.utils.modality
import org.jetbrains.kotlin.fir.declarations.utils.visibility
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.resolve.getSuperClassSymbolOrAny
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.fir.scopes.getFunctions
import org.jetbrains.kotlin.fir.scopes.unsubstitutedScope
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.fir.types.ConeFlexibleType
import org.jetbrains.kotlin.fir.types.functionTypeKind
import org.jetbrains.kotlin.fir.types.isNullableAny
import org.jetbrains.kotlin.fir.unwrapFakeOverrides
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.Name

/**
 * The reason `@DataApi` cannot generate for this class that only a **resolved** class can tell —
 * `null` when there is none.
 *
 * [dataApiViolation] is read as early as supertype resolution, so it sees unresolved syntax and
 * nothing else. The rules here need a supertype's members or a resolved type, and are
 * therefore the checker's alone: the generator and the status transformer run long before
 * either exists. That costs nothing, since a class these reject is still generated for
 * consistently, and the one diagnostic stops the compilation before the backend that would have
 * crashed on it, or emitted a class failing to load.
 */
internal fun FirClassSymbol<*>.resolvedDataApiViolation(
    context: CheckerContext,
    requireBuilder: Boolean
): String? = finalDataMemberViolation(context)
    ?: typedEqualsViolation(context.session)
    ?: lambdaConstructorViolation(context.session)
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
 * The class overrides an `equals` that is not `Any`'s — one an interface declares with a typed
 * parameter, `fun equals(other: Money): Boolean`.
 *
 * The generator leaves `equals` to a class overriding it, and has to tell by the `override`
 * modifier alone, types being out of its reach. So such a class gets no generated `equals`, and
 * would be left with identity equality next to a structural `hashCode`. Overriding the `equals`
 * of `Any` as well settles it: the class then declares the member the generator stood back for.
 */
@OptIn(DirectDeclarationsAccess::class)
private fun FirClassSymbol<*>.typedEqualsViolation(session: FirSession): String? {
    val overridden = declarationSymbols
        .filterIsInstance<FirNamedFunctionSymbol>()
        .filter {
            it.name == EQUALS_NAME && it.rawStatus.isOverride && it.valueParameterSymbols.size == 1
        }
    if (overridden.isEmpty() || overridden.any { it.isDataMember(EQUALS_NAME, session) }) {
        return null
    }
    return "'@DataApi' leaves 'equals' to a class overriding it, but the 'equals' that " +
        "'${classId.shortClassName}' overrides is not the one of 'Any' — the class would keep " +
        "identity equality next to a generated 'hashCode'; override 'equals(other: Any?)' as well"
}

/**
 * A constructor can be called with nothing but a lambda: its last parameter is a function, and
 * no other is required.
 *
 * Inside its module the constructor is as visible as the generated factory, and
 * `Handler { … }` fits both — an "Overload resolution ambiguity" at every call site. Whether a
 * type is a function is a question for a resolved type, a type alias being one too, so this
 * cannot be among the rules the generator shares.
 *
 * That is as true of a secondary constructor as of the primary one, every constructor being
 * lowered to `internal` — but for one declared `private` or `protected`, which stays out of
 * reach of a call site.
 */
@OptIn(DirectDeclarationsAccess::class)
private fun FirClassSymbol<*>.lambdaConstructorViolation(session: FirSession): String? {
    val constructors = declarationSymbols.filterIsInstance<FirConstructorSymbol>()
    val name = classId.shortClassName
    constructors.firstOrNull { it.isPrimary }?.lambdaParameter(session)?.let { last ->
        return "'@DataApi' does not support a primary constructor that a single lambda can " +
            "call, but the last property of '$name', '${last.name}', is a function and no other " +
            "property is required — inside its module '$name { … }' would be ambiguous between " +
            "that constructor and the generated factory; declare '${last.name}' ahead of another " +
            "property"
    }
    constructors
        .filter { !it.isPrimary && it.visibility !in OUT_OF_REACH }
        .firstNotNullOfOrNull { it.lambdaParameter(session) }
        ?.let { last ->
            return "'@DataApi' does not support a constructor that a single lambda can call, " +
                "but a secondary constructor of '$name' takes a function as its last " +
                "parameter, '${last.name}', and requires no other — inside its module " +
                "'$name { … }' would be ambiguous between that constructor and the generated " +
                "factory"
        }
    return null
}

private val OUT_OF_REACH = setOf(Visibilities.Private, Visibilities.Protected)

/**
 * The last parameter of this constructor, when a call passing nothing but a trailing lambda fits
 * it — `null` otherwise.
 */
private fun FirConstructorSymbol.lambdaParameter(session: FirSession): FirValueParameterSymbol? {
    val parameters = valueParameterSymbols
    val last = parameters.lastOrNull() ?: return null
    if (!parameters.dropLast(1).all { it.hasDefaultValue }) return null
    // a reflection type — `KFunction` — takes a callable reference, never a lambda
    val kind = last.resolvedReturnType.functionTypeKind(session) ?: return null
    return if (kind.isReflectType) null else last
}
