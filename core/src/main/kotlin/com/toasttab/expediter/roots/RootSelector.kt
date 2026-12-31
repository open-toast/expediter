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

package com.toasttab.expediter.roots

import com.toasttab.expediter.types.ApplicationType
import com.toasttab.expediter.types.ClassfileSource
import com.toasttab.expediter.types.ClassfileSourceType

interface RootSelector {
    fun isRoot(type: ApplicationType): Boolean

    /**
     * Tells whether all types of a source are roots, or none of them is, which lets the types that are not reachable
     * from the roots remain unparsed.
     *
     * @return null if roots cannot be told by their source, in which case all types are parsed and passed
     * to [isRoot] one by one
     */
    fun isRoot(source: ClassfileSource): Boolean? = null

    object All : RootSelector {
        override fun isRoot(type: ApplicationType) = true
        override fun isRoot(source: ClassfileSource) = true
    }

    object ProjectClasses : RootSelector {
        override fun isRoot(type: ApplicationType) = isRoot(type.source)
        override fun isRoot(source: ClassfileSource) = source.type == ClassfileSourceType.PROJECT || source.type == ClassfileSourceType.SUBPROJECT_DEPENDENCY
    }
}
