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

package com.toasttab.expediter.gradle.config

import com.toasttab.expediter.gradle.BuildConfig
import org.gradle.api.GradleException
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.containsExactly
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo

class AndroidSpecTest {
    private val default = BuildConfig.GUMMY_BEARS_VERSION

    private fun spec(configure: AndroidSpec.() -> Unit) = AndroidSpec().apply {
        sdk = 21
        configure()
    }

    @Test
    fun `falls back onto the default gummy bears version`() {
        expectThat(spec { }.artifact()).isEqualTo("com.toasttab.android:gummy-bears-api-21:$default@expediter")
    }

    @Test
    fun `uses the configured gummy bears version`() {
        expectThat(spec { gummyBearsVersion = "0.16.0" }.artifact())
            .isEqualTo("com.toasttab.android:gummy-bears-api-21:0.16.0@expediter")
    }

    @Test
    fun `uses the configured gummy bears version with a desugaring flavor`() {
        expectThat(
            spec {
                gummyBearsVersion = "0.16.0"
                coreLibraryDesugaring = CoreLibraryDesugaring.NIO
            }.artifact()
        ).isEqualTo("com.toasttab.android:gummy-bears-api-21:0.16.0:coreLib2Nio@expediter")
    }

    @Test
    fun `maps desugaring flavors to classifiers`() {
        expectThat(spec { coreLibraryDesugaring = CoreLibraryDesugaring.MINIMAL }.artifact())
            .isEqualTo("com.toasttab.android:gummy-bears-api-21:$default:coreLib2Minimal@expediter")

        expectThat(spec { coreLibraryDesugaring = CoreLibraryDesugaring.DEFAULT }.artifact())
            .isEqualTo("com.toasttab.android:gummy-bears-api-21:$default:coreLib2@expediter")
    }

    @Test
    fun `hidden boot classpath classes are described up to api 27`() {
        expectThat(spec { sdk = 27 }.hiddenArtifact()).isEqualTo("com.toasttab.android:gummy-bears-api-27:$default:hidden@expediter")
        expectThat(spec { sdk = 28 }.hiddenArtifact()).isEqualTo(null)
    }

    @Test
    fun `hidden boot classpath classes do not depend on the desugaring flavor`() {
        expectThat(spec { coreLibraryDesugaring = CoreLibraryDesugaring.NIO }.hiddenArtifact())
            .isEqualTo("com.toasttab.android:gummy-bears-api-21:$default:hidden@expediter")
    }

    @Test
    fun `shared libraries are described from api 28`() {
        expectThat(
            spec {
                sdk = 28
                usesLibrary("org.apache.http.legacy")
            }.libraryArtifacts()
        ).containsExactly("com.toasttab.android:gummy-bears-api-28:$default:httpLegacy@expediter")

        expectThat(spec { sdk = 28 }.libraryArtifacts()).isEmpty()

        // up to api 27, the library is a part of the boot classpath
        expectThat(spec { usesLibrary("org.apache.http.legacy") }.libraryArtifacts()).isEmpty()
    }

    @Test
    fun `unknown shared libraries are rejected`() {
        expectThrows<GradleException> { spec { usesLibrary("android.test.runner") } }
    }

    @Test
    fun `uses the descriptors of all api levels to account for RequiresApi`() {
        expectThat(spec { requiresApi = true }.artifact()).isEqualTo("com.toasttab.android:gummy-bears-api:$default@expediter")

        expectThat(
            spec {
                requiresApi = true
                coreLibraryDesugaring = CoreLibraryDesugaring.NIO
            }.artifact()
        ).isEqualTo("com.toasttab.android:gummy-bears-api:$default:coreLib2Nio@expediter")
    }

    @Test
    fun `descriptors of all api levels describe hidden classes and shared libraries at every api level`() {
        val spec = spec {
            sdk = 30
            requiresApi = true
            usesLibrary("org.apache.http.legacy")
        }

        expectThat(spec.hiddenArtifact()).isEqualTo("com.toasttab.android:gummy-bears-api:$default:hidden@expediter")
        expectThat(spec.libraryArtifacts()).isEqualTo(listOf("com.toasttab.android:gummy-bears-api:$default:httpLegacy@expediter"))
    }
}
