// P053-E3078 N03 compatibility-matrix fixture -- Gradle, Current row. Standalone: not included
// from the root Appbase build (see ../../../ISOLATION.md section 5 -- registered in
// excluded_trees). Pins PROTOCOL.md section 6's frozen Current row EXACTLY: Kotlin 2.5.0, same
// kotlinx-coroutines-reactor/reactor-core/JDK as the gradle-min sibling (PROTOCOL.md section 6's
// documented real gap: no newer coroutines-reactor build exists yet for either Kotlin line).
// Gradle itself pinned via gradle/wrapper/gradle-wrapper.properties to 9.1.0.
//
// CompatConsumer.kt here is byte-for-byte identical to every other n03-compat-matrix fixture.
// Structural scaffold only -- see ../README.md for what still needs real execution.

plugins {
    kotlin("jvm") version "2.5.0"
}

group = "com.viveworks.appbase.spike"
version = "0.0.0-spike"

repositories {
    mavenLocal()
    mavenCentral()
}

val appbaseVersion = "2.0.0-SNAPSHOT"
val coroutinesVersion = "1.11.0"
val reactorVersion = "3.6.8"

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor:$coroutinesVersion")
    implementation("io.projectreactor:reactor-core:$reactorVersion")

    implementation("com.viveworks.appbase:appbase-client-r2dbc:$appbaseVersion")
    implementation("com.viveworks.appbase:appbase-client-redis:$appbaseVersion")
    implementation("com.viveworks.appbase:appbase-client-zookeeper:$appbaseVersion")
    implementation("com.viveworks.appbase:appbase-bootstrap-reactor-netty:$appbaseVersion")
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25)
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}
