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

dependencies {
    implementation("commons-codec:commons-codec:1.15")
}

expediter {
    // the old commons-codec on the boot classpath takes precedence over the one bundled with the application
    check("api21") {
        boot {
            android {
                sdk = 21
            }
        }
    }

    // commons-codec is no longer on the boot classpath
    check("api28") {
        boot {
            android {
                sdk = 28
            }
        }
    }

    // unless the application requests the library that has it
    check("api28Library") {
        boot {
            android {
                sdk = 28
                usesLibrary("org.apache.http.legacy")
            }
        }
    }

    // up to API 27, the library is on the boot classpath, and requesting it makes its classes available at every API level
    check("api21Library") {
        boot {
            android {
                sdk = 21
                usesLibrary("org.apache.http.legacy")
            }
        }
    }

    // older descriptors do not describe the classes that are hidden on the boot classpath
    check("pinned") {
        boot {
            android {
                sdk = 21
                gummyBearsVersion = "0.17.0"
            }
        }
    }
}
