plugins {
    java
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(24)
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

// JavaExec tasks don't pick up the `java.toolchain` block automatically — without an explicit
// launcher they run on whatever JVM launched Gradle, which breaks as soon as that JVM is older
// than the toolchain the classes were compiled with.
val javaToolchains = extensions.getByType<JavaToolchainService>()

// CLAUDE.md "Rule-ID traceability" / architecture.md §9: the progress dashboard cross-checking
// reference/rules.md against the RuleId registry and how much of it is implemented/tested.
// Not wired into `build` (kept separate so `build` stays fast); `verify` and CI call it explicitly.
val ruleCoverage = tasks.register<JavaExec>("ruleCoverage") {
    group = "verification"
    description = "Prints the rule-ID coverage dashboard and writes build/reports/rule-coverage/coverage.md"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("engine.rules.RuleCoverageReport")
    systemProperty("sc.rules.reference", rootProject.file("reference/rules.md").absolutePath)
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
}

// architecture.md §11: the client-facing Catalog -> JSON export, generic/reflection-based so it
// costs nothing extra as the catalog grows across M6/M9/M10/M12. Golden-file drift is checked by
// a test, not by this task; this task only produces the artifact.
val catalogExport = tasks.register<JavaExec>("catalogExport") {
    group = "verification"
    description = "Writes build/generated/catalog/catalog.json from the engine's Catalog instance."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("engine.catalog.CatalogExporter")
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
}

// The one local "CI" entry point: compile + all tests + the rule-coverage dashboard.
// Run manually (`./gradlew verify`) and automatically by the git pre-push hook (.githooks/).
// This project has no cloud CI by design — verification runs on the machine.
tasks.register("verify") {
    group = "verification"
    description = "Local verification gate: full build (compile + tests) plus the rule-coverage dashboard."
    dependsOn("build", ruleCoverage, catalogExport)
}
