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

package com.toasttab.expediter.access

import com.toasttab.expediter.types.PlatformType
import com.toasttab.expediter.types.ResolvedTypeHierarchy
import org.junit.jupiter.api.Test
import protokt.v1.toasttab.expediter.v1.AccessDeclaration
import protokt.v1.toasttab.expediter.v1.AccessProtection
import protokt.v1.toasttab.expediter.v1.MemberDescriptor
import protokt.v1.toasttab.expediter.v1.SymbolicReference
import protokt.v1.toasttab.expediter.v1.TypeDescriptor
import protokt.v1.toasttab.expediter.v1.TypeExtensibility
import protokt.v1.toasttab.expediter.v1.TypeFlavor
import strikt.api.expectThat
import strikt.assertions.isFalse
import strikt.assertions.isTrue

class AccessCheckTest {
    private fun type(name: String, protection: AccessProtection = AccessProtection.PUBLIC) = PlatformType(
        TypeDescriptor {
            this.name = name
            superName = "java/lang/Object"
            this.protection = protection
            flavor = TypeFlavor.CLASS
            extensibility = TypeExtensibility.NOT_FINAL
        }
    )

    private fun hierarchy(type: PlatformType) = ResolvedTypeHierarchy.CompleteTypeHierarchy(type, emptyList())

    private val packagePrivateMethod = MemberDescriptor {
        ref = SymbolicReference {
            name = "method"
            signature = "()V"
        }
        protection = AccessProtection.PACKAGE_PRIVATE
        declaration = AccessDeclaration.STATIC
    }

    private fun allowed(caller: String, target: PlatformType) =
        AccessCheck.allowedAccess(hierarchy(type(caller)), hierarchy(target), packagePrivateMethod, target)

    @Test
    fun `package-private member is accessible within the default package`() {
        expectThat(allowed("Caller", type("Target"))).isTrue()
    }

    @Test
    fun `package-private class is accessible within the default package`() {
        expectThat(allowed("Caller", type("Target", AccessProtection.PACKAGE_PRIVATE))).isTrue()
    }

    @Test
    fun `package-private member is accessible within the same package`() {
        expectThat(allowed("com/foo/Caller", type("com/foo/Target"))).isTrue()
    }

    @Test
    fun `package-private member is not accessible from a different package`() {
        expectThat(allowed("com/bar/Caller", type("com/foo/Target"))).isFalse()
    }

    @Test
    fun `package-private member in the default package is not accessible from a named package`() {
        expectThat(allowed("com/foo/Caller", type("Target"))).isFalse()
    }
}
