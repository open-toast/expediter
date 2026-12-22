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

package com.toasttab.expediter.issue

import com.toasttab.expediter.types.MemberAccess
import com.toasttab.expediter.types.MemberSymbolicReference
import com.toasttab.expediter.types.MethodAccessType
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.containsExactly

class IssueOrderTest {
    private fun missing(caller: String, target: String, method: String) = Issue.MissingMember(
        caller,
        MemberAccess.MethodAccess(target, null, MemberSymbolicReference(method, "()V"), MethodAccessType.VIRTUAL)
    )

    private val a = missing("app/Caller", "lib/Target", "a")
    private val b = missing("app/Caller", "lib/Target", "b")
    private val c = missing("app/Caller", "lib/Target", "c")
    private val other = missing("app/Another", "lib/Target", "z")

    @Test
    fun `caller order is total for issues with the same caller and target`() {
        expectThat(listOf(c, a, b, other).sortedWith(IssueOrder.CALLER)).containsExactly(other, a, b, c)
        expectThat(listOf(b, other, c, a).sortedWith(IssueOrder.CALLER)).containsExactly(other, a, b, c)
    }

    @Test
    fun `type order is total for issues with the same caller and target`() {
        expectThat(listOf(c, a, b, other).sortedWith(IssueOrder.TYPE)).containsExactly(other, a, b, c)
        expectThat(listOf(b, other, c, a).sortedWith(IssueOrder.TYPE)).containsExactly(other, a, b, c)
    }
}
