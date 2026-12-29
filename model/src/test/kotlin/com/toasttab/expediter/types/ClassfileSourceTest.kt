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

import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import java.io.File

class ClassfileSourceTest {
    private fun source(path: String) = ClassfileSource(File(path), ClassfileSourceType.PROJECT)

    @Test
    fun `sources are named by their file names by default`() {
        expectThat(source("/project/app/build/classes/java/main").name).isEqualTo("main")
    }

    @Test
    fun `sources under the root are named by their relative paths`() {
        expectThat(source("/project/app/build/classes/java/main").namedRelativeTo(File("/project")).name)
            .isEqualTo("app/build/classes/java/main")
    }

    @Test
    fun `relative paths are normalized`() {
        expectThat(source("/project/app/../lib/build/libs/lib.jar").namedRelativeTo(File("/project/.")).name)
            .isEqualTo("lib/build/libs/lib.jar")
    }

    @Test
    fun `sources outside of the root keep their file names`() {
        expectThat(source("/caches/lib.jar").namedRelativeTo(File("/project")).name).isEqualTo("lib.jar")
    }
}
