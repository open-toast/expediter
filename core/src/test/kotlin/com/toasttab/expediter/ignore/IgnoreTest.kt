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

package com.toasttab.expediter.ignore

import com.toasttab.expediter.issue.Issue
import com.toasttab.expediter.types.MemberAccess
import com.toasttab.expediter.types.MemberSymbolicReference
import com.toasttab.expediter.types.MethodAccessType
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isFalse
import strikt.assertions.isTrue

class IgnoreTest {
    @Test
    fun `caller starts with exact`() {
        expectThat(
            Ignore.CallerStartsWith("java/lang/String", "com/foo").ignore(
                Issue.MissingType("java/lang/String", "foo/Zz")
            )
        ).isTrue()
    }

    @Test
    fun `caller starts with first`() {
        expectThat(
            Ignore.CallerStartsWith("java/lang", "zzz/foo").ignore(
                Issue.MissingType("java/lang/String", "foo/Zz")
            )
        ).isTrue()
    }

    @Test
    fun `caller starts with last`() {
        expectThat(
            Ignore.CallerStartsWith("java/lang", "aaa/foo").ignore(
                Issue.MissingType("java/lang/String", "foo/Zz")
            )
        ).isTrue()
    }

    @Test
    fun `caller starts with middle`() {
        expectThat(
            Ignore.CallerStartsWith("java/lang", "aaa/foo", "zzz/foo").ignore(
                Issue.MissingType("java/lang/String", "foo/Zz")
            )
        ).isTrue()
    }

    @Test
    fun `caller starts negative first`() {
        expectThat(
            Ignore.CallerStartsWith("zzz/foo").ignore(
                Issue.MissingType("java/lang/String", "foo/Zz")
            )
        ).isFalse()
    }

    @Test
    fun `caller starts negative last`() {
        expectThat(
            Ignore.CallerStartsWith("aaa/foo").ignore(
                Issue.MissingType("java/lang/String", "foo/Zz")
            )
        ).isFalse()
    }

    @Test
    fun `caller starts negative middle`() {
        expectThat(
            Ignore.CallerStartsWith("aaa/foo", "zzz/foo", "java/lang/StringX").ignore(
                Issue.MissingType("java/lang/String", "foo/Zz")
            )
        ).isFalse()
    }

    @Test
    fun `target starts with exact`() {
        expectThat(
            Ignore.TargetStartsWith("java/lang/String", "com/foo").ignore(
                Issue.MissingType("foo/Zz", "java/lang/String")
            )
        ).isTrue()
    }

    @Test
    fun `target starts with first`() {
        expectThat(
            Ignore.TargetStartsWith("java/lang", "zzz/foo").ignore(
                Issue.MissingType("foo/Zz", "java/lang/String")
            )
        ).isTrue()
    }

    @Test
    fun `target starts with last`() {
        expectThat(
            Ignore.TargetStartsWith("java/lang", "aaa/foo").ignore(
                Issue.MissingType("foo/Zz", "java/lang/String")
            )
        ).isTrue()
    }

    @Test
    fun `target starts with middle`() {
        expectThat(
            Ignore.TargetStartsWith("java/lang", "aaa/foo", "zzz/foo").ignore(
                Issue.MissingType("foo/Zz", "java/lang/String")
            )
        ).isTrue()
    }

    @Test
    fun `target starts negative first`() {
        expectThat(
            Ignore.TargetStartsWith("zzz/foo").ignore(
                Issue.MissingType("foo/Zz", "java/lang/String")
            )
        ).isFalse()
    }

    @Test
    fun `target starts negative last`() {
        expectThat(
            Ignore.TargetStartsWith("aaa/foo").ignore(
                Issue.MissingType("foo/Zz", "java/lang/String")
            )
        ).isFalse()
    }

    @Test
    fun `target starts negative middle`() {
        expectThat(
            Ignore.TargetStartsWith("aaa/foo", "zzz/foo", "java/lang/StringX").ignore(
                Issue.MissingType("foo/Zz", "java/lang/String")
            )
        ).isFalse()
    }

    @Test
    fun `target starts with a prefix that has a longer overlapping prefix`() {
        val ignore = Ignore.TargetStartsWith("com/a", "com/a/b/zzz")

        expectThat(ignore.ignore(Issue.MissingType("x/Caller", "com/a/c/Foo"))).isTrue()
        expectThat(ignore.ignore(Issue.MissingType("x/Caller", "com/a/a/Foo"))).isTrue()
        expectThat(ignore.ignore(Issue.MissingType("x/Caller", "com/a/b/zzz/Foo"))).isTrue()
        expectThat(ignore.ignore(Issue.MissingType("x/Caller", "com/b/Foo"))).isFalse()
    }

    @Test
    fun `caller starts with a duplicated prefix`() {
        val ignore = Ignore.CallerStartsWith("com/a", "com/a", "com/ab")

        expectThat(ignore.ignore(Issue.MissingType("com/ac/Caller", "x/Foo"))).isTrue()
        expectThat(ignore.ignore(Issue.MissingType("com/b/Caller", "x/Foo"))).isFalse()
    }

    @Test
    fun `caller starts with null`() {
        expectThat(
            Ignore.CallerStartsWith("com/Foo").ignore(
                Issue.DuplicateType("com/Foo", listOf("lib1.jar", "lib2.jar"))
            )
        ).isFalse()
    }

    @Test
    fun `default constructor`() {
        expectThat(
            Ignore.And(
                Ignore.IsConstructor,
                Ignore.Signature.IS_BLANK
            ).ignore(
                Issue.MissingMember(
                    "com/Foo",
                    MemberAccess.MethodAccess(
                        "java/lang/String",
                        null,
                        MemberSymbolicReference("<init>", "()V"),
                        MethodAccessType.SPECIAL
                    )
                )
            )
        ).isTrue()
    }
}
