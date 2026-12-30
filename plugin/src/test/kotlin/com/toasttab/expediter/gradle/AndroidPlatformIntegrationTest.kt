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
import org.junit.jupiter.api.Disabled
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.containsExactlyInAnyOrder
import strikt.assertions.isEmpty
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

        fun report(check: String) = IssueReport.fromJson(project.dir.resolve("build/expediter-$check.json").readText()).issues

        val missingDescriptor = Issue.MissingType("test/Caller", "javax/management/Descriptor")
        val missingLocalDate = Issue.MissingType("test/Caller", "java/time/LocalDate")
        val missingPath = Issue.MissingType("test/Caller", "java/nio/file/Path")
        val missingToPath = Issue.MissingMember(
            "test/Caller",
            MemberAccess.MethodAccess(
                "java/io/File",
                null,
                MemberSymbolicReference("toPath", "()Ljava/nio/file/Path;"),
                MethodAccessType.VIRTUAL
            )
        )

        val withoutCoreLibraryDesugaring = arrayOf(missingDescriptor, missingLocalDate, missingPath, missingToPath)

        expectThat(report("plain")).containsExactlyInAnyOrder(*withoutCoreLibraryDesugaring)

        // the minimal flavor desugars neither java.time nor java.nio.file
        expectThat(report("minimal")).containsExactlyInAnyOrder(*withoutCoreLibraryDesugaring)

        // the default flavor desugars java.time, but not java.nio.file
        expectThat(report("desugared")).containsExactlyInAnyOrder(missingDescriptor, missingPath, missingToPath)

        // the nio flavor desugars both java.time and java.nio.file
        expectThat(report("nio")).containsExactlyInAnyOrder(missingDescriptor)

        // an explicit version of the descriptors overrides the default one; 0.16.0 does not backport String.isBlank
        val missingIsBlank = Issue.MissingMember(
            "test/Caller",
            MemberAccess.MethodAccess(
                "java/lang/String",
                null,
                MemberSymbolicReference("isBlank", "()Z"),
                MethodAccessType.VIRTUAL
            )
        )

        expectThat(report("pinned")).containsExactlyInAnyOrder(*withoutCoreLibraryDesugaring, missingIsBlank)

        // descriptors can also come from a configuration which is declared by the build
        expectThat(report("explicit")).containsExactlyInAnyOrder(*withoutCoreLibraryDesugaring)
    }

    @Disabled("requires a version of Gummy Bears that describes the libraries built into Android, see open-toast/gummy-bears#277")
    @ParameterizedWithGradleVersions
    fun `built-in libraries`(project: TestProject) {
        val result = project.build("check")

        fun report(check: String) = IssueReport.fromJson(project.dir.resolve("build/expediter-$check.json").readText()).issues

        val missingEncodeHexString = Issue.MissingMember(
            "test/Caller",
            MemberAccess.MethodAccess(
                "org/apache/commons/codec/binary/Hex",
                null,
                MemberSymbolicReference("encodeHexString", "([B)Ljava/lang/String;"),
                MethodAccessType.STATIC
            )
        )

        expectThat(report("api21")).containsExactlyInAnyOrder(missingEncodeHexString)
        expectThat(report("api28")).isEmpty()
        expectThat(report("api28Library")).containsExactlyInAnyOrder(missingEncodeHexString)
        expectThat(report("api21Library")).containsExactlyInAnyOrder(missingEncodeHexString)

        expectThat(report("pinned")).isEmpty()
        expectThat(result.output).contains("com.toasttab.android:gummy-bears-api-21:0.17.0:hidden@expediter is not available")
    }
}
