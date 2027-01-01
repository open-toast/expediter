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

import com.toasttab.expediter.types.FieldAccessType
import com.toasttab.expediter.types.MemberAccess
import com.toasttab.expediter.types.MemberSymbolicReference
import com.toasttab.expediter.types.MethodAccessType
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.containsExactly
import strikt.assertions.hasSize
import strikt.assertions.isEqualTo

class IssueOrderTest {
    private fun method(target: String, name: String, accessType: MethodAccessType = MethodAccessType.VIRTUAL, declaringType: String? = null) =
        MemberAccess.MethodAccess(target, declaringType, MemberSymbolicReference(name, "()V"), accessType)

    private fun missing(caller: String, target: String, name: String) = Issue.MissingMember(caller, method(target, name))

    private val a = missing("app/Caller", "lib/Target", "a")
    private val b = missing("app/Caller", "lib/Target", "b")
    private val c = missing("app/Caller", "lib/Target", "c")
    private val other = missing("app/Another", "lib/Target", "z")

    private fun expectOrder(order: Comparator<Issue>, vararg sorted: Issue) {
        expectThat(sorted.reversed().sortedWith(order)).containsExactly(*sorted)
        expectThat((sorted.drop(1) + sorted.first()).sortedWith(order)).containsExactly(*sorted)
    }

    @Test
    fun `caller order is total for issues with the same caller and target`() {
        expectOrder(IssueOrder.CALLER, other, a, b, c)
    }

    @Test
    fun `type order is total for issues with the same caller and target`() {
        expectOrder(IssueOrder.TYPE, other, a, b, c)
    }

    @Test
    fun `members that differ only in access type are ordered`() {
        val viaInterface = Issue.MissingMember("app/Caller", method("lib/Target", "a", MethodAccessType.INTERFACE))
        val special = Issue.MissingMember("app/Caller", method("lib/Target", "a", MethodAccessType.SPECIAL))

        // the string forms are identical, so only the access type can tell these apart
        expectThat(setOf(viaInterface, special, a).map { it.toString() }.toSet()).hasSize(1)

        expectOrder(IssueOrder.CALLER, viaInterface, special, a)
        expectOrder(IssueOrder.TYPE, viaInterface, special, a)
    }

    @Test
    fun `members that differ only in declaring type are ordered`() {
        val declaredInBase = Issue.MissingMember("app/Caller", method("lib/Target", "a", declaringType = "lib/Base"))
        val declaredInOther = Issue.MissingMember("app/Caller", method("lib/Target", "a", declaringType = "lib/Other"))

        expectOrder(IssueOrder.CALLER, a, declaredInBase, declaredInOther)
    }

    @Test
    fun `fields are ordered after methods with the same reference`() {
        val ref = MemberSymbolicReference("a", "I")
        val asMethod = Issue.MissingMember("app/Caller", MemberAccess.MethodAccess("lib/Target", null, ref, MethodAccessType.STATIC))
        val asField = Issue.MissingMember("app/Caller", MemberAccess.FieldAccess("lib/Target", null, ref, FieldAccessType.STATIC))

        expectOrder(IssueOrder.CALLER, asMethod, asField)
    }

    @Test
    fun `different kinds of issues with the same caller and member are ordered`() {
        val inaccessible = Issue.AccessInaccessibleMember("app/Caller", a.member)
        val missingType = Issue.MissingType("app/Caller", "lib/Target")

        expectOrder(IssueOrder.CALLER, inaccessible, a, missingType)
        expectOrder(IssueOrder.TYPE, inaccessible, a, missingType)
    }

    @Test
    fun `issues that differ only in a set of types are ordered regardless of set iteration order`() {
        val x = Issue.MissingSuperType("app/Caller", "lib/Target", linkedSetOf("lib/B", "lib/A"))
        val y = Issue.MissingSuperType("app/Caller", "lib/Target", linkedSetOf("lib/C", "lib/A"))
        val z = Issue.MissingSuperType("app/Caller", "lib/Target", linkedSetOf("lib/A", "lib/B", "lib/C"))

        expectOrder(IssueOrder.CALLER, x, z, y)
        expectThat(IssueOrder.CALLER.compare(x, Issue.MissingSuperType("app/Caller", "lib/Target", linkedSetOf("lib/A", "lib/B")))).isEqualTo(0)
    }

    @Test
    fun `duplicate types that differ only in sources are ordered`() {
        val x = Issue.DuplicateType("lib/Target", listOf("a.jar", "b.jar"))
        val y = Issue.DuplicateType("lib/Target", listOf("a.jar", "c.jar"))

        expectOrder(IssueOrder.CALLER, x, y)
        expectOrder(IssueOrder.TYPE, x, y)
    }
}
