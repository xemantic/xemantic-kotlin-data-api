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

import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.extensions.FirAdditionalCheckersExtension
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrar

/**
 * Wires the FIR (frontend) extensions of the `@DataApi` plugin.
 *
 * All three consult [dataApiViolation], and have to: a class whose constructors were lowered but
 * which nothing generated for — or the other way round — buries the one diagnostic the user is
 * meant to read under whatever follows from the half that did run.
 */
class DataApiFirExtensionRegistrar(
    private val requireBuilder: Boolean = true
) : FirExtensionRegistrar() {

    override fun ExtensionRegistrarContext.configurePlugin() {
        +::DataApiStatusTransformer
        +::DataApiMembersGenerator
        val checkers: (FirSession) -> FirAdditionalCheckersExtension = {
            DataApiCheckersExtension(it, requireBuilder)
        }
        +checkers
        registerDiagnosticContainers(DataApiErrors)
    }

}
