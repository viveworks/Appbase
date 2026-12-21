// P053-E3078 N01 baseline fixture (Gradle Kotlin DSL). Standalone: not included from the root
// Appbase build (no root settings.gradle* references this path -- see ../../ISOLATION.md), not
// published. group is intentionally com.viveworks.appbase.spike, never com.viveworks.appbase,
// so it can never collide with a real release coordinate. Answers N01's question only (does a
// representative Kotlin consumer compile against the real Java API, and what friction shows up)
// -- not the N03 min/current compatibility matrix, which pins the frozen toolchain rows from
// ../../PROTOCOL.md §6 once those close.

plugins {
    kotlin("jvm") version "2.2.21"
}

group = "com.viveworks.appbase.spike"
version = "0.0.0-spike"

repositories {
    // The real Appbase SNAPSHOT artifacts are not published to any remote repo; this fixture
    // only resolves them once a hosted CI job has run `mvn install` against the root reactor
    // first, per ../../README.md's prerequisite -- never built against on this host.
    mavenLocal()
    mavenCentral()
}

val appbaseVersion = "2.0.0-SNAPSHOT"

dependencies {
    // The 4 named real Appbase API groups, PROTOCOL.md §2 -- same 4 modules as the Maven fixture.
    implementation("com.viveworks.appbase:appbase-client-r2dbc:$appbaseVersion")
    implementation("com.viveworks.appbase:appbase-client-redis:$appbaseVersion")
    implementation("com.viveworks.appbase:appbase-client-zookeeper:$appbaseVersion")
    implementation("com.viveworks.appbase:appbase-bootstrap-reactor-netty:$appbaseVersion")
}

kotlin {
    // Baseline-only JVM target; N03's own fixture pins PROTOCOL.md §6's min/current rows.
    jvmToolchain(25)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        // Matches the Maven fixture's -Xjsr305=strict: treats Appbase's javax.annotation.Nullable
        // as JSR-305, so FRICTION-LEDGER.md F002's platform-type hazard is surfaced, not hidden.
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

// Without this, the Java plugin's own compileJava task defaults its target to the toolchain
// version (25), which the Kotlin Gradle plugin now rejects as an "Inconsistent JVM Target
// Compatibility" error against compileKotlin's explicit target of 21 above -- first real hosted
// run of this fixture (2026-12-21) surfaced this; never caught before because this fixture had
// never actually been built. Matches the Maven sibling's same jvmTarget 21 / JDK 25 intent.
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}
