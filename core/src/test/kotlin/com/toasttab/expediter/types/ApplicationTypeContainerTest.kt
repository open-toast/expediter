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

import com.toasttab.expediter.issue.Issue
import org.junit.jupiter.api.Test
import protokt.v1.toasttab.expediter.v1.TypeDescriptor
import strikt.api.expectThat
import strikt.assertions.containsExactly
import strikt.assertions.isEqualTo
import java.io.File

class ApplicationTypeContainerTest {
    private fun type(name: String, source: String, sourceType: ClassfileSourceType = ClassfileSourceType.UNKNOWN) = ApplicationType(
        TypeDescriptor { this.name = name },
        emptySet(),
        emptySet(),
        ClassfileSource(File(source), sourceType)
    )

    @Test
    fun `duplicates are described by file names`() {
        val container = ApplicationTypeContainer.create(
            listOf(type("a/A", "/libs/lib1.jar"), type("a/A", "/libs/lib2.jar"), type("a/B", "/libs/lib1.jar"))
        )

        expectThat(container.duplicates).containsExactly(Issue.DuplicateType("a/A", listOf("lib2.jar", "lib1.jar")))
    }

    @Test
    fun `ambiguous file names are qualified with parent directories`() {
        val container = ApplicationTypeContainer.create(
            listOf(type("a/A", "/project/build/classes/java/main"), type("a/A", "/project/build/classes/kotlin/main"))
        )

        expectThat(container.duplicates).containsExactly(Issue.DuplicateType("a/A", listOf("kotlin/main", "java/main")))
    }

    @Test
    fun `files that cannot be told apart are described by their paths`() {
        val container = ApplicationTypeContainer.create(
            listOf(type("a/A", "/libs/lib.jar"), type("a/A", "/libs/lib.jar"))
        )

        expectThat(container.duplicates).containsExactly(Issue.DuplicateType("a/A", listOf("/libs/lib.jar", "/libs/lib.jar")))
    }

    @Test
    fun `first occurrence of a duplicated type wins`() {
        val container = ApplicationTypeContainer.create(
            listOf(
                type("a/A", "/project/build/classes/java/main", ClassfileSourceType.PROJECT),
                type("a/A", "/libs/lib.jar", ClassfileSourceType.EXTERNAL_DEPENDENCY)
            )
        )

        expectThat(container.appTypes.getValue("a/A").source.type).isEqualTo(ClassfileSourceType.PROJECT)
    }
}
