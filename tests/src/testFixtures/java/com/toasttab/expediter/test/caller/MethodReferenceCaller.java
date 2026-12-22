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

package com.toasttab.expediter.test.caller;

import com.toasttab.expediter.test.MethodAccessChange;

import java.util.function.Consumer;
import java.util.function.Supplier;

public class MethodReferenceCaller {
    MethodAccessChange methodAccessChange;

    Consumer<String> referenceMethodWithChangedReturnType() {
        return methodAccessChange::voidToNonVoidReturnType;
    }

    Runnable referenceStaticMethodChangedToInstance() {
        return MethodAccessChange::staticToInstance;
    }

    // references to unchanged methods and constructors, private lambda bodies; none of these should be reported
    Supplier<MethodAccessChange> referenceConstructor() {
        return MethodAccessChange::new;
    }

    Supplier<int[]> referenceArrayClone(int[] array) {
        return array::clone;
    }

    Runnable lambda() {
        return () -> methodAccessChange.hashCode();
    }
}
