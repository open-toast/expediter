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
import com.toasttab.expediter.test.RemovedCastTarget;
import com.toasttab.expediter.test.RemovedClass;
import com.toasttab.expediter.test.RemovedFunctionalInterface;
import com.toasttab.expediter.test.RemovedException;
import com.toasttab.expediter.test.RemovedInstanceofTarget;

public class MissingTypeCaller {
    MethodAccessChange methodAccessChange;

    void referenceMissingTypeInLocalVar() {
        RemovedClass v = new RemovedClass();
    }

    void referenceMissingFunctionalInterface() {
        RemovedFunctionalInterface l = () -> { };
    }

    void catchMissingExceptionType() {
        try {
            new Object();
        } catch (RemovedException e) {

        }
    }

    void callMethodWithMissingParamType() {
        methodAccessChange.usesRemovedParamType(null);
    }

    boolean instanceofMissingType(Object o) {
        return o instanceof RemovedInstanceofTarget[];
    }

    Object castToMissingType(Object o) {
        return (RemovedCastTarget) o;
    }
}
