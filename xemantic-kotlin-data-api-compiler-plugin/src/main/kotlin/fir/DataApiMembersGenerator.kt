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

import com.xemantic.kotlin.data.api.compiler.DATA_API_ANNOTATION_FQ_NAME
import com.xemantic.kotlin.data.api.compiler.DataApiPluginKey
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.extensions.FirDeclarationGenerationExtension
import org.jetbrains.kotlin.fir.extensions.FirDeclarationPredicateRegistrar
import org.jetbrains.kotlin.fir.extensions.MemberGenerationContext
import org.jetbrains.kotlin.fir.extensions.predicate.DeclarationPredicate
import org.jetbrains.kotlin.fir.extensions.predicateBasedProvider
import org.jetbrains.kotlin.fir.plugin.createMemberFunction
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name

/**
 * Declares `equals`, `hashCode` and `toString` on every `@DataApi` class, from its primary
 * constructor properties — the members a `data` class would have had.
 *
 * They are all this plugin generates in FIR, and they have to come from here: they are members of
 * the annotated class, which the symbol processor writing the builder DSL cannot add to it.
 * Everything that introduces a *name* — the builder, the factory function, `copy` — is that
 * processor's, written as source an IDE resolves with no plugin of its own.
 *
 * Only the declarations are produced here; the bodies are filled in by the IR backend (see
 * `DataApiIrGenerationExtension`).
 */
class DataApiMembersGenerator(
    session: FirSession
) : FirDeclarationGenerationExtension(session) {

    private companion object {
        val OTHER_NAME: Name = Name.identifier("other")
        val PREDICATE: DeclarationPredicate =
            DeclarationPredicate.create { annotated(DATA_API_ANNOTATION_FQ_NAME) }
    }

    /**
     * Whether [symbol] is a `@DataApi` class the plugin can generate for. A class the annotation
     * does not fit — see [dataApiViolation] — is left entirely untouched, so that the error
     * reported on it is the only thing the user has to read.
     */
    private fun isDataApiClass(symbol: FirClassSymbol<*>): Boolean =
        session.predicateBasedProvider.matches(PREDICATE, symbol) &&
            symbol.dataApiViolation(session) == null

    override fun getCallableNamesForClass(
        classSymbol: FirClassSymbol<*>,
        context: MemberGenerationContext
    ): Set<Name> =
        if (isDataApiClass(classSymbol)) {
            generatedDataMemberNames(classSymbol)
        } else emptySet()

    override fun generateFunctions(
        callableId: CallableId,
        context: MemberGenerationContext?
    ): List<FirNamedFunctionSymbol> {
        val owner = context?.owner ?: return emptyList()
        if (!isDataApiClass(owner)) return emptyList()
        return dataMemberFunctions(owner, callableId.callableName)
    }

    /**
     * `equals`, `hashCode` and `toString`, declared as bodiless **overrides** for the IR pass to
     * fill in from the compiler's own `data` class code path.
     *
     * Being overrides is what makes them safe to generate here at all: a call site resolves `==`
     * against `Any.equals` whether or not the plugin ran in the analyzer, so unlike a new name they
     * cost a consumer's IDE nothing.
     */
    private fun dataMemberFunctions(
        owner: FirClassSymbol<*>,
        name: Name
    ): List<FirNamedFunctionSymbol> = when (name) {
        EQUALS_NAME -> listOf(
            createMemberFunction(
                owner, DataApiPluginKey, EQUALS_NAME, session.builtinTypes.booleanType.coneType
            ) {
                status { isOverride = true }
                valueParameter(OTHER_NAME, session.builtinTypes.nullableAnyType.coneType)
            }.symbol
        )
        HASHCODE_NAME -> listOf(
            createMemberFunction(
                owner, DataApiPluginKey, HASHCODE_NAME, session.builtinTypes.intType.coneType
            ) {
                status { isOverride = true }
            }.symbol
        )
        TO_STRING_NAME -> listOf(
            createMemberFunction(
                owner, DataApiPluginKey, TO_STRING_NAME, session.builtinTypes.stringType.coneType
            ) {
                status { isOverride = true }
            }.symbol
        )
        else -> emptyList()
    }

    override fun FirDeclarationPredicateRegistrar.registerPredicates() {
        register(PREDICATE)
    }

}

internal val EQUALS_NAME: Name = Name.identifier("equals")
internal val HASHCODE_NAME: Name = Name.identifier("hashCode")
internal val TO_STRING_NAME: Name = Name.identifier("toString")
private val DATA_MEMBER_NAMES: Set<Name> = setOf(EQUALS_NAME, HASHCODE_NAME, TO_STRING_NAME)

/**
 * The names among `equals`/`hashCode`/`toString` the plugin generates for [classSymbol]: all
 * three, less those the class declares itself.
 */
internal fun generatedDataMemberNames(classSymbol: FirClassSymbol<*>): Set<Name> =
    DATA_MEMBER_NAMES - userDeclaredDataMemberNames(classSymbol)

/**
 * The `equals`/`hashCode`/`toString` names already declared by the user on [classSymbol], which
 * the plugin must leave untouched instead of generating a clashing member (as the Kotlin
 * compiler does for `data` classes).
 *
 * Recognised by the `override` modifier rather than by the parameter type: overriding is the
 * only way to declare the `equals(Any?)`/`hashCode()`/`toString()` that these generated members
 * would clash with, while an unrelated overload such as `fun equals(other: Money): Boolean` —
 * which does *not* override `Any.equals`, and would leave the class with identity equality if it
 * were mistaken for one — cannot carry it, unless it overrides an `equals` an interface declares
 * that way. That one case is mistaken for `Any`'s here, and rejected by the checker, which has
 * the resolved type to tell — see `typedEqualsViolation`. Reading the modifier also keeps this free of any type
 * access, which the phase this can be called from — as early as supertype resolution — does not
 * allow; matching the parameter type by name instead would miss a type alias for `Any?` and would
 * falsely match an unrelated user type called `Any`.
 */
@OptIn(DirectDeclarationsAccess::class)
private fun userDeclaredDataMemberNames(classSymbol: FirClassSymbol<*>): Set<Name> =
    classSymbol.declarationSymbols
        .filterIsInstance<FirNamedFunctionSymbol>()
        .filterTo(mutableSetOf()) { function ->
            function.rawStatus.isOverride && when (function.name) {
                EQUALS_NAME -> function.valueParameterSymbols.size == 1
                HASHCODE_NAME, TO_STRING_NAME -> function.valueParameterSymbols.isEmpty()
                else -> false
            }
        }
        .mapTo(mutableSetOf()) { it.name }
