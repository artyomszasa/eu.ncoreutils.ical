import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinJvm
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.21"
    `java-library`
    id("com.vanniktech.maven.publish") version "0.37.0"
}

group = "eu.ncoreutils"
version = "0.1.0"

java {
    // Compiled by JDK 17 (see gradle/gradle-daemon-jvm.properties), but for Java 11 bytecode and API, so the library
    // also works for apps (and Android projects) that target Java 11.
    toolchain.languageVersion = JavaLanguageVersion.of(17)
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

mavenPublishing {
    // Sources jar from src/main; Maven Central also requires a javadoc jar, an empty placeholder is accepted.
    configure(KotlinJvm(javadocJar = JavadocJar.Empty(), sourcesJar = SourcesJar.Sources()))

    // Uploads to the Central Portal; the deployment is released by hand on central.sonatype.com
    // (use `./gradlew publishAndReleaseToMavenCentral` to release it right away).
    publishToMavenCentral()

    // Required by Maven Central for releases (snapshots may be unsigned).
    signAllPublications()

    coordinates(group.toString(), "ical", version.toString())

    pom {
        name.set("eu.ncoreutils.ical")
        description.set("Allocation-conscious streaming reader and value parsers for the iCalendar (RFC 5545) format.")
        inceptionYear.set("2026")
        url.set("https://github.com/artyomszasa/eu.ncoreutils.ical")
        licenses {
            license {
                name.set("The Apache License, Version 2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("artyomszasa")
                name.set("ncoreutils")
                url.set("https://github.com/artyomszasa")
            }
        }
        scm {
            url.set("https://github.com/artyomszasa/eu.ncoreutils.ical")
            connection.set("scm:git:https://github.com/artyomszasa/eu.ncoreutils.ical.git")
            developerConnection.set("scm:git:ssh://git@github.com/artyomszasa/eu.ncoreutils.ical.git")
        }
    }
}
