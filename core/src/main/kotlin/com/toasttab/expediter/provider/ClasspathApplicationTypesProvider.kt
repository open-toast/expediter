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

package com.toasttab.expediter.provider

import com.toasttab.expediter.parser.StringInterner
import com.toasttab.expediter.parser.TypeParsers
import com.toasttab.expediter.scanner.ClasspathScanner
import com.toasttab.expediter.scanner.defaultParallelism
import com.toasttab.expediter.types.ClassfileSource

class ClasspathApplicationTypesProvider @JvmOverloads constructor(
    elements: Iterable<ClassfileSource>,
    parallelism: Int = defaultParallelism(),
    /**
     * Shares the strings of the parsed types. Providers whose types are held at the same time should share an interner.
     */
    private val interner: StringInterner = StringInterner()
) : ApplicationTypesProvider {
    private val scanner = ClasspathScanner(elements, parallelism)

    override fun types() = scanner.scan { stream, source -> TypeParsers.applicationType(stream, source, interner) }
}
