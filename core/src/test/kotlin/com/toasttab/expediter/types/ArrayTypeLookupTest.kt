/*
 * Copyright (c) 2026 Toast Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.toasttab.expediter.types

import com.toasttab.expediter.provider.InMemoryPlatformTypeProvider
import org.junit.jupiter.api.Test
import protokt.v1.toasttab.expediter.v1.AccessProtection
import protokt.v1.toasttab.expediter.v1.TypeDescriptor
import protokt.v1.toasttab.expediter.v1.TypeExtensibility
import protokt.v1.toasttab.expediter.v1.TypeFlavor
import strikt.api.expectThat
import strikt.assertions.isA
import strikt.assertions.isSameInstanceAs

class ArrayTypeLookupTest {
    private val types = InspectedTypes(
        ApplicationTypeContainer.create(emptyList()),
        InMemoryPlatformTypeProvider(
            listOf(
                TypeDescriptor {
                    name = "java/lang/Object"
                    protection = AccessProtection.PUBLIC
                    flavor = TypeFlavor.CLASS
                    extensibility = TypeExtensibility.NOT_FINAL
                }
            )
        )
    )

    @Test
    fun `arrays of missing types are missing`() {
        expectThat(types.resolveHierarchy("[Lmissing/Type;")).isA<OptionalResolvedTypeHierarchy.NoType>()
    }

    @Test
    fun `arrays of primitives and of known types are resolved once`() {
        for (array in listOf("[I", "[[Ljava/lang/Object;")) {
            expectThat(types.resolveHierarchy(array))
                .isA<ResolvedTypeHierarchy>()
                .get { type }
                .isSameInstanceAs((types.resolveHierarchy(array) as ResolvedTypeHierarchy).type)
        }
    }
}
