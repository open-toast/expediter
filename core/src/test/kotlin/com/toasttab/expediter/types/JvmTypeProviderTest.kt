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

import com.toasttab.expediter.provider.JvmTypeProvider
import org.junit.jupiter.api.Test
import protokt.v1.toasttab.expediter.v1.SymbolicReference
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isNotNull
import strikt.assertions.isNull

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
class JvmTypeProviderTest {
    @Test
    fun `java 8 has no Files#readString`() {
        val type = JvmTypeProvider.forTarget(8).lookupPlatformType("java/nio/file/Files")

        expectThat(type).isNotNull().and {
            get {
                members.find {
                    it.ref == SymbolicReference {
                        name = "readString"
                        signature = "(Ljava/nio/file/Path;)Ljava/lang/String;"
                    }
                }
            }.isNull()
        }
    }

    @Test
    fun `java 11 has Files#readString`() {
        val type = JvmTypeProvider.forTarget(11).lookupPlatformType("java/nio/file/Files")

        expectThat(type).isNotNull().and {
            get {
                members.find {
                    it.ref == SymbolicReference {
                        name = "readString"
                        signature = "(Ljava/nio/file/Path;)Ljava/lang/String;"
                    }
                }
            }.isNotNull()
        }
    }

    @Test
    fun `java 9 has no List#copyOf`() {
        val type = JvmTypeProvider.forTarget(9).lookupPlatformType("java/util/List")

        expectThat(type).isNotNull().and {
            get {
                members.find {
                    it.ref == SymbolicReference {
                        name = "copyOf"
                        signature = "(Ljava/util/Collection;)Ljava/util/List;"
                    }
                }
            }.isNull()
        }
    }

    @Test
    fun `java 10 has List#copyOf`() {
        val type = JvmTypeProvider.forTarget(10).lookupPlatformType("java/util/List")

        expectThat(type).isNotNull().and {
            get {
                methods.find {
                    it.ref == SymbolicReference {
                        name = "copyOf"
                        signature = "(Ljava/util/Collection;)Ljava/util/List;"
                    }
                }
            }.isNotNull()
        }
    }

    @Test
    fun `java 10 has no HttpClient`() {
        val type = JvmTypeProvider.forTarget(10).lookupPlatformType("java/net/http/HttpClient")

        expectThat(type).isNull()
    }

    @Test
    fun `fails for a version newer than the current JVM`() {
        val unsupported = Runtime.version().feature() + 1

        expectThrows<IllegalArgumentException> {
            JvmTypeProvider.forTarget(unsupported)
        }.get { message }.isNotNull().contains("Java $unsupported")
    }

    @Test
    fun `provider can be closed`() {
        val provider = JvmTypeProvider.forTarget(8)

        expectThat(provider.lookupPlatformType("java/lang/Object")).isNotNull()

        provider.close()

        expectThrows<IllegalStateException> {
            provider.lookupPlatformType("java/lang/Object")
        }
    }

    @Test
    fun `java 11 has HttpClient`() {
        val type = JvmTypeProvider.forTarget(11).lookupPlatformType("java/net/http/HttpClient")

        expectThat(type).isNotNull()
    }

    @Test
    fun `current JVM exposes its public APIs only`() {
        JvmTypeProvider.forCurrentJvm().use { provider ->
            expectThat(provider.lookupPlatformType("java/lang/Object")).isNotNull()

            // jdk.compiler is defined to the application class loader and not to the platform class loader
            expectThat(provider.lookupPlatformType("com/sun/source/tree/Tree")).isNotNull()

            // not exported
            expectThat(provider.lookupPlatformType("jdk/internal/misc/Unsafe")).isNull()
        }
    }

    @Test
    fun `provider for the current JVM can be closed`() {
        val provider = JvmTypeProvider.forCurrentJvm()

        expectThat(provider.lookupPlatformType("java/lang/Object")).isNotNull()

        provider.close()

        expectThrows<IllegalStateException> {
            provider.lookupPlatformType("java/lang/Object")
        }
    }
}
