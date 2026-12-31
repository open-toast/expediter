/*
 * Copyright (c) 2023 Toast Inc.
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
package com.toasttab.expediter.test.requiresapi;

import androidx.annotation.RequiresApi;

import java.time.Instant;
import java.util.function.Supplier;

public class UnguardedLambda {
    @RequiresApi(26)
    Supplier<Object> now(int ignored) {
        return () -> "guarded";
    }

    // an overload that is not guarded, so the lambda may run on any version
    Supplier<Object> now() {
        return () -> Instant.now();
    }
}
