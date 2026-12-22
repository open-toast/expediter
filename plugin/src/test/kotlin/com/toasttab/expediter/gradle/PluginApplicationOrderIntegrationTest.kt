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
import com.toasttab.expediter.types.MemberAccess
import com.toasttab.expediter.types.MemberSymbolicReference
import com.toasttab.expediter.types.MethodAccessType
import com.toasttab.gradle.testkit.GradleVersion
import com.toasttab.gradle.testkit.ParameterizedWithGradleVersions
import com.toasttab.gradle.testkit.Property
import com.toasttab.gradle.testkit.TestKit
import com.toasttab.gradle.testkit.TestProject
import strikt.api.expectThat
import strikt.assertions.containsExactlyInAnyOrder
import kotlin.io.path.readText

private const val KOTLIN_FOR_GRADLE_8 = "2.2.21"

private val IS_BLANK = Issue.MissingMember(
    "test/Caller",
    MemberAccess.MethodAccess(
        "java/lang/String",
        null,
        MemberSymbolicReference("isBlank", "()Z"),
        MethodAccessType.VIRTUAL
    )
)

@TestKit(
    versions = [
        GradleVersion("8.6", properties = [Property("KOTLIN_VERSION", KOTLIN_FOR_GRADLE_8)]),
        GradleVersion("8.14.1", properties = [Property("KOTLIN_VERSION", KOTLIN_FOR_GRADLE_8)]),
        GradleVersion("9.8.0")
    ]
)
class PluginApplicationOrderIntegrationTest {
    @ParameterizedWithGradleVersions
    fun `applied before java plugin`(project: TestProject) {
        project.build("check")

        val report = IssueReport.fromJson(project.dir.resolve("build/expediter.json").readText())

        expectThat(report.issues).containsExactlyInAnyOrder(IS_BLANK)
    }

    @ParameterizedWithGradleVersions
    fun `applied without lifecycle plugin`(project: TestProject) {
        project.build("expedite")
    }
}
