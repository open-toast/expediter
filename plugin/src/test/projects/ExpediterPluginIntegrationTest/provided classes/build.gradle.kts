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

plugins {
    java
    id("com.toasttab.expediter")
    id("com.toasttab.testkit.coverage")
}

repositories {
    mavenCentral()
}

val json by configurations.creating
val descriptors by configurations.creating
val signatures by configurations.creating

dependencies {
    compileOnly("org.json:json:20231013")
    json("org.json:json:20231013")
    descriptors("com.toasttab.android:gummy-bears-api-21:0.17.0@expediter")
    signatures("com.toasttab.android:gummy-bears-api-21:0.17.0@signature")
}

expediter {
    // org.json is not a runtime dependency, so it is neither an application nor a boot class
    check("missing") { }

    check("jars") {
        provided {
            configuration("json")
        }
    }

    check("descriptors") {
        provided {
            expediterConfiguration("descriptors")
        }
    }

    check("signatures") {
        provided {
            animalSnifferConfiguration("signatures")
        }
    }

    check("bootJars") {
        boot {
            jvmVersion = 11
            configuration("json")
        }
    }
}
