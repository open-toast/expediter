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

package com.toasttab.expediter.gradle

import com.toasttab.expediter.issue.Issue
import com.toasttab.expediter.issue.IssueReport
import com.toasttab.gradle.testkit.GradleVersion
import com.toasttab.gradle.testkit.ParameterizedWithGradleVersions
import com.toasttab.gradle.testkit.Property
import com.toasttab.gradle.testkit.TestKit
import com.toasttab.gradle.testkit.TestProject
import strikt.api.expectThat
import strikt.assertions.containsExactlyInAnyOrder
import kotlin.io.path.readText

private const val KOTLIN_FOR_GRADLE_8 = "2.2.21"

@TestKit(
    versions = [
        GradleVersion("8.6", properties = [Property("KOTLIN_VERSION", KOTLIN_FOR_GRADLE_8)]),
        GradleVersion("8.14.1", properties = [Property("KOTLIN_VERSION", KOTLIN_FOR_GRADLE_8)]),
        GradleVersion("9.8.0")
    ]
)
class AndroidPlatformIntegrationTest {
    @ParameterizedWithGradleVersions
    fun `multiple android checks`(project: TestProject) {
        project.build("check")

        val plain = IssueReport.fromJson(project.dir.resolve("build/expediter-plain.json").readText())
        val desugared = IssueReport.fromJson(project.dir.resolve("build/expediter-desugared.json").readText())

        // descriptors can also come from a configuration which is declared by the build
        val explicit = IssueReport.fromJson(project.dir.resolve("build/expediter-explicit.json").readText())

        expectThat(plain.issues).containsExactlyInAnyOrder(
            Issue.MissingType("test/Caller", "javax/management/Descriptor")
        )

        expectThat(desugared.issues).containsExactlyInAnyOrder(
            Issue.MissingType("test/Caller", "javax/management/Descriptor")
        )

        expectThat(explicit.issues).containsExactlyInAnyOrder(
            Issue.MissingType("test/Caller", "javax/management/Descriptor")
        )
    }
}
