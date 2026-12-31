# Expediter

[![Github Actions](https://github.com/open-toast/expediter/actions/workflows/ci.yml/badge.svg)](https://github.com/open-toast/expediter/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/com.toasttab.expediter/core)](https://search.maven.org/artifact/com.toasttab.expediter/core)
[![Gradle Portal](https://img.shields.io/maven-metadata/v/https/plugins.gradle.org/m2/com/toasttab/expediter/core/maven-metadata.xml.svg?label=gradle-portal&color=yellowgreen)](https://plugins.gradle.org/plugin/com.toasttab.expediter)
[![codecov](https://codecov.io/gh/open-toast/expediter/graph/badge.svg?token=XYNHV3RVX0)](https://codecov.io/gh/open-toast/expediter)

Checks for binary incompatibilities between your application classes, application dependencies, and the APIs of the runtime at build time.

## Before you use it

This project is under active development. All API contracts are subject to change.

## Background

A typical Java-based application, server-side or Android, is composed of application code and a bunch of interdependent
libraries. One day, you bump the version of library `libX` in your application, which transitively bumps the version 
of library `libY`. This new version of `libY` changes the signature of a method which another library, `libZ`, happens 
to be using. 

In the ideal world, this would never happen, because you are enforcing version ranges, and every library vendor is using semver correctly. But in the real world, you have a runtime error on your hands and you won't catch it until 
you exercise a specific code path in production or, hopefully, tests.

This tool can detect certain binary incompatibilities at build time. Specifically, it will report

* Missing classes
* Duplicate classes
* Classes with missing superclasses and interfaces
* Classes extending final classes
* Missing methods and fields
* Static methods and fields accessed non-statically and vice-versa
* Inaccessible methods and fields

## Application, boot, and provided classes

Conceptually, the inputs for running the tool are three sets of classes.

* _Application classes_ are the classes that need to be validated. Typically, these are the classes compiled directly
by the project and the classes from the project's runtime dependencies that they reference.
* The _boot classpath_ is the APIs of the runtime itself, e.g. the JVM or the Android SDK. It can be specified by the JVM,
serialized type descriptors, or a set of dependencies.
* _Provided classes_ are the classes of the libraries that the runtime environment supplies in addition to the boot classpath,
e.g. the APIs of a container. They are optional.

Only application classes are validated. Boot and provided classes are what application classes are validated against.

A class name is resolved the way the runtime resolves it, in the order of class loader delegation: the boot classpath first,
then provided classes, then application classes. An application class that has the same name as a boot or a provided class
is never loaded, so it is not validated, and references to it are validated against the class that takes precedence.
For example, a copy of `org.json` bundled with an Android application is ignored in favor of the one in the Android framework.

## Basic Gradle setup

The preferred mechanism to run Expediter is the provided Gradle plugin.

```kotlin
plugins {
    id("com.toasttab.expediter") version <<version>>
}
```

## Application classes

### Plain Kotlin/Java projects

By default, the application classes are selected from the main source set and the runtime dependencies of the project.
The classes compiled from the main source set and subproject dependencies are treated as _roots_. The roots and all
classes from the external runtime dependencies reachable from the roots then form the set of application classes.

The concept of roots makes it easier to filter out unused classes from third-party dependencies, which would otherwise
produce noise.

You can customize this behavior, e.g. change the Gradle configuration that describes the dependencies.

```kotlin
expediter {
    application {
        sourceSet("<< something other than main >>")
        configuration("<< something other than runtimeClasspath >>")
    }
}
```

### Android projects

Expediter provides experimental support for Android library and application projects, but the application class configuration
is different and relies on variant selection.

```kotlin
expediter {
    application {
        android {
            variant("release")
        }
    }
}
```

The above will include the project classes from the source sets associated with the variants and the runtime 
dependencies of said variants. Runtime dependencies can be excluded from the application classes like below.

```kotlin
expediter {
    application {
        android {
            variant("release")
            withoutRuntimeConfiguration()
        }
    }
}
```

Note that Expediter does not understand `Build.VERSION.SDK_INT` conditionals or `@RequiredApi`, so application classes
that use them will likely produce false positives.

### Roots

You can also customize how the roots are chosen. This is the implicit default setup, where the roots are the classes
compiled from the current project and other subprojects of the same project.

```kotlin
expediter {
    application {
        roots {
            project()
        }
    }
}
```

This is a different setup, where the roots are all classes compiled from the current project and all classes in its
runtime dependencies. Beware that with this setup, there will likely be a lot of noise from unused classes providing
optional functionality.

```kotlin
expediter {
    application {
        roots {
            all()
        }
    }
}
```

## Boot classpath

The boot classpath can be provided by the JVM or specified as published type descriptors in the
native [Expediter](proto/src/main/proto/toasttab/expediter/v1) or [Animal Sniffer](https://www.mojohaus.org/animal-sniffer/)
format or as a set of dependencies.

### JVM APIs

To use the APIs of a specific version of the JVM, use the `jvmVersion` property. You need to run the build
on a JVM version that is at least the specified `jvmVersion`.

```
expediter {
    boot {
        jvmVersion = 11
    }
}
```

### Serialized type descriptors

You can use published type descriptors instead of, or in addition to, the JVM to describe the boot classpath. 

This is useful, for example, when checking compatibility with a specific Android SDK.

For Android compatibility, you may use a shorthand, which will set up the [Gummy Bears](https://github.com/open-toast/gummy-bears)-powered Android type descriptors.

```kotlin
expediter {
    boot {
        android {
            sdk = 21
        }
    }
}
```

If the application is built with [core library desugaring](https://developer.android.com/studio/write/java8-support#library-desugaring),
set the flavor of `desugar_jdk_libs` to check against. The flavor is one of `MINIMAL`, `DEFAULT`, or `NIO`.

```kotlin
import com.toasttab.expediter.gradle.config.CoreLibraryDesugaring

expediter {
    boot {
        android {
            sdk = 21
            coreLibraryDesugaring = CoreLibraryDesugaring.NIO
        }
    }
}
```

The shorthand uses the version of Gummy Bears that this version of Expediter was built against. To use a different
version, set `gummyBearsVersion`.

```kotlin
expediter {
    boot {
        android {
            sdk = 21
            gummyBearsVersion = "0.17.0"
        }
    }
}
```

Alternatively, configure the type descriptors explicitly.

```kotlin
expediter {
    boot {
        expediterConfiguration("_descriptors_")
    }
}

configurations.create("_descriptors_")

dependencies {
    add("_descriptors_", "com.toasttab.android:gummy-bears-api-21:0.8.0@expediter")
}
```

Expediter can also consume Animal Sniffer signatures.

```kotlin
expediter {
    boot {
        animalSnifferConfiguration("_animal_sniffer_descriptors_")
    }
}

configurations.create("_animal_sniffer_descriptors_")

dependencies {
    add("_animal_sniffer_descriptors_", "com.toasttab.android:gummy-bears-api-21:0.8.0@signature")
}
```

### Libraries built into Android

Android ships its own, old copies of a few libraries, such as `org.json`, commons-codec, and the Apache HTTP client.
Up to API 27, they are on the boot classpath and take precedence over the copies that the application bundles.
A call to a method that only exists in the bundled copy, e.g. `Hex.encodeHexString`, fails with `NoSuchMethodError`.

The `android` shorthand accounts for that. Some of these libraries are not APIs: they are _hidden_ on the boot classpath
and are gone from it in API 28. Such classes take precedence over the bundled classes of the same name,
but they do not make a reference to a class that the application does not bundle valid.

The hidden classes are described by Gummy Bears 0.18.1 and later. With an older `gummyBearsVersion`,
they are not accounted for, and a warning is logged.

From API 28, commons-codec and the Apache HTTP client are in the `org.apache.http.legacy` library, which is only available
to applications that request it with `<uses-library>` in the manifest. Declare the library to have its classes provided.

```kotlin
expediter {
    boot {
        android {
            sdk = 28
            usesLibrary("org.apache.http.legacy")
        }
    }
}
```

### Dependencies as the boot classpath

The boot classpath can also be a set of plain dependencies, e.g. a configuration that resolves to `android.jar`.

```kotlin
expediter {
    boot {
        configuration("_android_jar_")
    }
}
```

### Default boot classpath

If no boot classpath is explicitly specified, the Gradle plugin checks the application against the APIs
of the Java version that the project is compiled for. The version is the `--release` flag of the `compileJava` task,
if set, or else the target compatibility of the `java` extension, which follows the toolchain.

```kotlin
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(11)
    }
}

// equivalent to expediter { boot { jvmVersion = 11 } }
```

In projects without the `java` extension, the plugin falls back to the Java version of the JVM running the build
and emits a warning.

## Provided classes

Provided classes are the classes that the runtime environment supplies in addition to the boot classpath.
They are not validated, but application classes are validated against them. Like the boot classpath, they can be specified
as dependencies or type descriptors in the Expediter or Animal Sniffer format.

```kotlin
expediter {
    provided {
        configuration("compileOnly")
        expediterConfiguration("_descriptors_")
        animalSnifferConfiguration("_animal_sniffer_descriptors_")
    }
}
```

### Animal Sniffer mode

Animal Sniffer only validates the classes of the project itself and not its dependencies. To do the same,
declare the dependencies of the project as provided.

```kotlin
expediter {
    boot {
        android {
            sdk = 21
        }
    }
    provided {
        dependencies()
    }
}
```

With `dependencies()`, the application classes default to the classes of the project, and the runtime dependencies
that would otherwise be application classes are provided.

This makes migrating from Animal Sniffer straightforward, since the existing signatures can be reused.

```kotlin
expediter {
    boot {
        animalSnifferConfiguration("signature")
    }
    provided {
        dependencies()
    }
}
```

Unlike Animal Sniffer, Expediter still validates how the classes of the project use their dependencies,
and it does not support annotations like `@IgnoreJRERequirement`; use [ignores](#ignores) instead.

## Migrating from `platform`

Earlier versions had a single `platform` block, which did not tell the boot classpath from provided classes.
It still works but is deprecated.

* `jvmVersion`, `android`, `expediterConfiguration`, and `animalSnifferConfiguration` now belong in `boot`.
* `configuration` now belongs in `provided` or, if the configuration is the boot classpath, e.g. `android.jar`, in `boot`.
Within `platform`, it is treated as provided.

## Run the task

Now you can run

```shell
./gradlew expedite
```

which will generate a report of binary incompatibilities under `build/expediter.json`.

## Ignores

Typically, there is a lot of noise in the report from unused parts of libraries and missing optional dependencies.

You can filter out issues using the `Ignore` API or by checking in a file with known issues.

```kotlin
expediter {
    ignore {
        targetStartsWith("some/unused/Type")
        file("knownIssues.json")
    }
}
```

## Failing the build

Once you tune the ignores, you can make the plugin fail the build if any issues are still found.

```kotlin
expediter {
    failOnIssues = true
}
```

## Parallelism

Class files are parsed in parallel. The number of threads defaults to the maximum number of Gradle workers and can
be changed for the whole build with the `expediter.parallelism` Gradle property, e.g. in `gradle.properties`.

```properties
expediter.parallelism=4
```

## Caching

The parsed classes of dependencies are kept in `caches/expediter` in the Gradle user home, so that later builds do
not parse the same jars again. Entries that have not been used for 30 days are deleted. The directory can be changed
with the `expediter.cache.dir` Gradle property, and the cache can be turned off with `expediter.cache=false`.

## Executing multiple checks

Expediter can execute checks for multiple combinations of application, boot, and provided classes within the same 
project.

For example, to check application classes against Java 11 and Android SDK 21.

```kotlin
expediter {
    check("jvm") {
        boot {
            jvmVersion = 11
        }
    }
    
    check("android") {
        boot {
            android {
                sdk = 21
            }
        }
    }
}
```

The output of the `jvm` check will be written into `build/expediter-jvm.json`, and the output of the
`android` check will be written into `build/expediter-android.json`.

## CLI

Expediter ships a simple CLI packaged as an uberjar. It exposes three subcommands: `check`, `describe`, and `print`.

### `check`

Scan application classes and report binary incompatibilities against a boot classpath, writing the issue report to `--output` as JSON.

```
java -jar cli-<version>-all.jar check \
  --project-classes=classes/ \
  --libraries=lib/lib1.jar \
  --libraries=lib/lib2.jar \
  --boot-jvm-version=17 \
  --output=expediter.json
```

The boot classpath is `--boot-jvm-version=<version>`, `--boot-descriptors=<file>` pointing to a gzipped `TypeDescriptors` proto file (the same format produced by `describe`), `--boot-libraries=<jar>`, or a combination of them. Provided classes, which are not inspected, can be added with `--provided-libraries=<jar>` and `--provided-descriptors=<file>`. The older `--jvm-platform` and `--platform-descriptors` options are deprecated in favor of `--boot-jvm-version` and `--boot-descriptors`. Known issues can be suppressed with one or more `--ignores-files` arguments. Class files are parsed on as many threads as there are processors, which can be changed with `--parallelism=<threads>`. With `--cache-dir=<directory>`, the parsed classes of libraries are kept in the directory between runs.

### `describe`

Scan application classes and write their signatures to a gzipped `TypeDescriptors` proto file that is format-compatible with `--boot-descriptors` and `--provided-descriptors` in `check`. Useful for publishing custom descriptors.

```
java -jar cli-<version>-all.jar describe \
  --project-classes=classes/ \
  --libraries=lib/lib1.jar \
  --output=descriptors.pb.gz
```

### `print`

Read a gzipped `TypeDescriptors` proto file and emit a human-readable signature listing to stdout.

```
java -jar cli-<version>-all.jar print \
  --descriptors=descriptors.pb.gz
```
