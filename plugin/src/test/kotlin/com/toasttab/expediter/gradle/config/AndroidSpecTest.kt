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
import org.junit.jupiter.api.Test
import strikt.api.expectThat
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
}
