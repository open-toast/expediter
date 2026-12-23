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

import com.toasttab.expediter.test.RemovedArrayClassLiteral;
import com.toasttab.expediter.test.RemovedClassLiteral;
import com.toasttab.expediter.test.RemovedMultiArrayElement;

public class TypeConstantCaller {
    Class<?> missingClassLiteral() {
        return RemovedClassLiteral.class;
    }

    Class<?> missingArrayClassLiteral() {
        return RemovedArrayClassLiteral[].class;
    }

    Object missingMultiDimensionalArrayElement() {
        return new RemovedMultiArrayElement[1][2];
    }

    // none of these should be reported
    Object[] presentTypes() {
        return new Object[] { String.class, int[].class, new int[1][2], new String[1][2] };
    }
}
