import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.21"
    `java-library`
}

group = "eu.ncoreutils"
version = "0.1.0-SNAPSHOT"

java {
    // Compiled by JDK 17 (see gradle/gradle-daemon-jvm.properties), but for Java 11 bytecode and API, so the library
    // also works for apps (and Android projects) that target Java 11.
    toolchain.languageVersion = JavaLanguageVersion.of(17)
    withSourcesJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 11
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
        freeCompilerArgs.add("-Xjdk-release=11")
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
