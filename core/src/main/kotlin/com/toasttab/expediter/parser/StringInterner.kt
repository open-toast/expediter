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

package com.toasttab.expediter.parser

import java.util.concurrent.ConcurrentHashMap

/**
 * Returns one canonical instance for equal strings. It is safe to use from multiple threads.
 *
 * The names of types and members and their descriptors occur in a great many classes; sharing an interner between
 * the classes that are parsed together shrinks the parsed types considerably. The strings live as long as the interner.
 */
class StringInterner {
    private val strings = ConcurrentHashMap<String, String>()

    fun intern(s: String): String = strings.putIfAbsent(s, s) ?: s
}
