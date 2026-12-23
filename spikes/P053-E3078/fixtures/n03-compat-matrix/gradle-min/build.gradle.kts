// P053-E3078 N03 compatibility-matrix fixture -- Gradle, Minimum row. Standalone: not included
// from the root Appbase build (see ../../../ISOLATION.md section 5 -- registered in
// excluded_trees). Pins PROTOCOL.md section 6's frozen Minimum row EXACTLY: Kotlin 2.4.0,
// kotlinx-coroutines-reactor 1.11.0, reactor-core 3.6.8, JDK 25. Gradle itself is pinned via
// gradle/wrapper/gradle-wrapper.properties to 9.1.0 (the corrected version from the N01
// gradle-kotlin-dsl fixture's own Freeze 2 -- JDK 25 needs 9.1.0 regardless of Kotlin row).
//
// CompatConsumer.kt here is byte-for-byte identical to every other n03-compat-matrix fixture
// (maven-min, maven-current, gradle-current) -- source-compatibility across BOTH the toolchain-
// row axis and the build-tool axis, all from one unedited file. Structural scaffold only -- see
// ../README.md for what still needs real execution.

plugins {
    kotlin("jvm") version "2.4.0"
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
