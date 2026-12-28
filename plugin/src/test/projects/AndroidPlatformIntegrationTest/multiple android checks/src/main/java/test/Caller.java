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

package test;

import java.io.File;
import java.time.LocalDate;
import java.util.concurrent.ConcurrentHashMap;
import javax.management.Descriptor;

public class Caller {
    boolean fun1(String s) {
        return s.isBlank();
    }

    void fun2(Descriptor d) {
        
    }

    // available with the default and nio flavors of core library desugaring
    Object fun3() {
        return LocalDate.now();
    }

    // available with the nio flavor of core library desugaring
    Object fun4(File f) {
        return f.toPath();
    }
}