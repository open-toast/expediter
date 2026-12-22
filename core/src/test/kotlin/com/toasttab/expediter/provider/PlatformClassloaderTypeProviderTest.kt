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

package com.toasttab.expediter.provider

import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.isNull

class PlatformClassloaderTypeProviderTest {
    private fun lookup(name: String) = PlatformClassloaderTypeProvider.lookupPlatformType(name)

    @Test
    fun `finds types in java base`() {
        expectThat(lookup("java/lang/Object")).isNotNull().get { name }.isEqualTo("java/lang/Object")
    }

    @Test
    fun `finds types in modules defined to the platform class loader`() {
        expectThat(lookup("java/sql/Connection")).isNotNull()
    }

    @Test
    fun `finds types in modules defined to the application class loader`() {
        expectThat(lookup("com/sun/source/tree/Tree")).isNotNull()
    }

    @Test
    fun `finds nested types`() {
        expectThat(lookup("java/util/Map\$Entry")).isNotNull()
    }

    @Test
    fun `does not expose types in packages that are not exported`() {
        expectThat(lookup("jdk/internal/misc/Unsafe")).isNull()
    }

    @Test
    fun `does not find missing types`() {
        expectThat(lookup("java/lang/DoesNotExist")).isNull()
        expectThat(lookup("DoesNotExist")).isNull()
    }
}
