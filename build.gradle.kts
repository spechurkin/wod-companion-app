group = "io.github.spechurkin"
version = providers.gradleProperty("appVersion").get()

tasks.register<Exec>("lintFrontend") {
    group = "verification"
    description = "Check TypeScript, React, CSS and SCSS."
    workingDir("frontend")
    val npm = if (System.getProperty("os.name").startsWith("Windows")) "npm.cmd" else "npm"
    commandLine(npm, "run", "lint")
}

tasks.register("lint") {
    group = "verification"
    description = "Run backend and frontend linters."
    dependsOn(":backend:checkstyleMain", ":backend:checkstyleTest", "lintFrontend")
}

tasks.register("jpackageImage") {
    group = "distribution"
    description = "Build a self-contained jpackage app-image for the current OS."
    dependsOn(":backend:jpackageImage")
}

tasks.register("jpackage") {
    group = "distribution"
    description = "Build native jpackage installer(s) for the current OS."
    dependsOn(":backend:jpackage")
}

subprojects {
    group = rootProject.group
    version = rootProject.version

    repositories {
        mavenCentral()
    }
}
