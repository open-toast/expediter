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

/**
 * Total orders of issues: two issues compare as equal only if they are equal, so a sorted report
 * does not depend on the order in which the issues were found.
 */
object IssueOrder {
    private val KIND: Comparator<Issue> = compareBy { it::class.java.name }

    // Distinguishes issues of the same kind that share a caller and a target, e.g. two missing methods of one type.
    private val DETAILS: Comparator<Issue> = compareBy<Issue> { it.member }.thenBy(LEXICOGRAPHIC) { it.qualifiers }

    val CALLER: Comparator<Issue> = compareBy<Issue>({ it.caller }, { it.target }).then(KIND).then(DETAILS)

    val TYPE: Comparator<Issue> = KIND.thenBy({ it.target }).thenBy({ it.caller }).then(DETAILS)
}

private val Issue.member: MemberAccess? get() = (this as? Issue.WithMemberAccess)?.member

/**
 * The properties of an issue other than its caller, target and member.
 * The `when` is exhaustive so that a new kind of issue cannot be left out of the order.
 */
private val Issue.qualifiers: List<String> get() = when (this) {
    is Issue.DuplicateType -> sources
    is Issue.MissingApplicationSuperType -> missing.sorted()
    is Issue.FinalApplicationSuperType -> final.sorted()
    is Issue.CircularApplicationSuperType -> circular.sorted()
    is Issue.MissingSuperType -> missing.sorted()
    is Issue.UnknownIssue -> listOf(type)
    is Issue.MissingType,
    is Issue.MissingMember,
    is Issue.AccessStaticMemberNonStatically,
    is Issue.AccessInstanceMemberStatically,
    is Issue.AccessInaccessibleMember,
    is Issue.VirtualCallToInterface,
    is Issue.InterfaceCallToClass,
    is Issue.SpecialCallOutOfHierarchy -> emptyList()
}

private val LEXICOGRAPHIC = Comparator<List<String>> { a, b ->
    a.zip(b).firstNotNullOfOrNull { (x, y) -> x.compareTo(y).takeIf { it != 0 } } ?: a.size.compareTo(b.size)
}
