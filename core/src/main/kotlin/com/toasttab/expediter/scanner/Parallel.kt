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

package com.toasttab.expediter.scanner

import java.util.concurrent.Callable
import java.util.concurrent.ForkJoinPool

/**
 * The number of threads that parse class files, unless specified otherwise.
 */
fun defaultParallelism(): Int = Runtime.getRuntime().availableProcessors()

/**
 * Transforms the elements on up to [parallelism] threads. The results are in the order of the elements.
 * The transformation must be safe to call from multiple threads, unless [parallelism] is 1, in which case
 * the elements are transformed one by one on the calling thread.
 *
 * A failure of a transformation is rethrown as is, once all the transformations are complete.
 */
fun <T, R> Collection<T>.mapInParallel(parallelism: Int = defaultParallelism(), transform: (T) -> R): List<R> {
    require(parallelism > 0) { "parallelism must be positive, was $parallelism" }

    val threads = minOf(parallelism, size)

    if (threads < 2) {
        return map(transform)
    }

    val pool = ForkJoinPool(threads)

    try {
        // failures are carried as results, because the pool rethrows them wrapped in copies of themselves
        return pool.invokeAll(map { Callable { runCatching { transform(it) } } }).map { it.get().getOrThrow() }
    } finally {
        pool.shutdown()
    }
}
