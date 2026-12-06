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
import org.jetbrains.kotlin.descriptors.Visibilities
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirDeclarationStatus
import org.jetbrains.kotlin.fir.extensions.FirDeclarationPredicateRegistrar
import org.jetbrains.kotlin.fir.extensions.FirStatusTransformerExtension
import org.jetbrains.kotlin.fir.extensions.transform
import org.jetbrains.kotlin.fir.extensions.predicate.DeclarationPredicate
import org.jetbrains.kotlin.fir.extensions.predicateBasedProvider
import org.jetbrains.kotlin.fir.symbols.impl.FirClassLikeSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol

/**
 * Lowers the visibility of the constructors of every `@DataApi`-annotated class to `internal`, so
 * that outside its module an instance can only be created through the generated builder DSL.
 * Every constructor is lowered, not just the primary one: a secondary constructor left public
 * would hand callers a construction path bypassing the builder's validation.
 *
 * `internal` rather than `private`, and the JVM backend forces it. The builder is source the
 * symbol processor writes into a file of its own, while `SyntheticAccessorLowering` is a
 * *per-file* phase, able to synthesize the accessor that reaches a `private` constructor only for
 * a caller in the **same file** — left `private`, the backend fails outright with an
 * `AssertionError` in `SyntheticAccessorTransformer.save`. The price is that `internal` is a
 * Kotlin-only boundary: the JVM emits an internal constructor as `ACC_PUBLIC` (unlike an internal
 * *function*, a constructor cannot be name-mangled), so Java code can still call it positionally.
 *
 * A class whose shape the plugin cannot generate for keeps its constructors as declared — see
 * [dataApiViolation] — so that the diagnostic explaining what is wrong is not joined by one for
 * every call site of a constructor that stopped being accessible.
 */
class DataApiStatusTransformer(
    session: FirSession
) : FirStatusTransformerExtension(session) {

    override fun needTransformStatus(declaration: FirDeclaration): Boolean =
        declaration is FirConstructor

    override fun transformStatus(
        status: FirDeclarationStatus,
        constructor: FirConstructor,
        containingClass: FirClassLikeSymbol<*>?,
        isLocal: Boolean
    ): FirDeclarationStatus {
        if (containingClass !is FirClassSymbol<*>) return status
        if (!session.predicateBasedProvider.matches(PREDICATE, containingClass)) return status
        if (containingClass.dataApiViolation(session) != null) return status
        // Never *raised*: a constructor declared `private` or `protected` stays what it was.
        // Tested by what it must not be rather than by `Public`, because a constructor declaring
        // no modifier has no visibility at all yet at the point statuses are transformed
        return if (status.visibility in ALREADY_LOWERED) status
        else status.transform(visibility = Visibilities.Internal)
    }

    override fun FirDeclarationPredicateRegistrar.registerPredicates() {
        register(PREDICATE)
    }

    private companion object {
        val ALREADY_LOWERED = setOf(
            Visibilities.Internal, Visibilities.Protected, Visibilities.Private
        )
        val PREDICATE: DeclarationPredicate =
            DeclarationPredicate.create { annotated(DATA_API_ANNOTATION_FQ_NAME) }
    }

}
