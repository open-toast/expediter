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
import strikt.assertions.isEqualTo

class IssueOrderTest {
    private fun access(signature: String) = MemberAccess.MethodAccess("lib/Target", null, MemberSymbolicReference("call", signature), MethodAccessType.VIRTUAL)

    // issues of the same caller and the same target
    private val issues = listOf(
        Issue.MissingMember("app/Caller", access("()V")),
        Issue.MissingMember("app/Caller", access("(I)V")),
        Issue.MissingType("app/Caller", "lib/Target"),
        Issue.MissingType("app/Other", "lib/Target")
    )

    @Test
    fun `sorted issues do not depend on the order in which they were found`() {
        for (order in listOf(IssueOrder.CALLER, IssueOrder.TYPE)) {
            val sorted = issues.sortedWith(order)

            expectThat(issues.reversed().sortedWith(order)).isEqualTo(sorted)
            expectThat(issues.shuffled().sortedWith(order)).isEqualTo(sorted)
        }
    }
}
