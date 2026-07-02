plugins {
    java
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    // Persistent (structure-sharing immutable) collections for the normalized state maps.
    // architecture.md §2 / CLAUDE.md tech-stack decision. Not yet used at M0, wired for M1.
    implementation("org.pcollections:pcollections:4.0.2")

    testImplementation(platform("org.junit:junit-bom:5.11.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// architecture.md §10 / CLAUDE.md: Java sources live under gameServer/ (package root there).
// Tests mirror the same package structure under gameServerTest/.
sourceSets {
    main {
        java.setSrcDirs(listOf("gameServer"))
    }
    test {
        java.setSrcDirs(listOf("gameServerTest"))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:all")
}

tasks.test {
    useJUnitPlatform()
    // The coverage tooling and parity test read reference/rules.md relative to the repo root.
    systemProperty("sc.rules.reference", rootProject.file("reference/rules.md").absolutePath)
    testLogging {
        events("passed", "skipped", "failed")
    }
}
