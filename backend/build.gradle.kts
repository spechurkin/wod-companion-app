plugins {
    java
    application
    checkstyle
}

val appVersion = project.version.toString()
val javaTargetVersion = providers.gradleProperty("javaVersion").get().toInt()
val sqliteJdbcVersion = providers.gradleProperty("sqliteJdbcVersion").get()
val jacksonVersion = providers.gradleProperty("jacksonVersion").get()
val icu4jVersion = providers.gradleProperty("icu4jVersion").get()
val slf4jVersion = providers.gradleProperty("slf4jVersion").get()
val junitBomVersion = providers.gradleProperty("junitBomVersion").get()
val kremaVersion = providers.gradleProperty("kremaVersion").get()
val kremaRepoUrl = providers.gradleProperty("kremaRepoUrl").orNull?.takeIf { it.isNotBlank() }

if (kremaRepoUrl != null) {
    repositories {
        maven {
            name = "krema"
            url = uri(kremaRepoUrl)
        }
    }
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(javaTargetVersion))
    }
}

application {
    mainClass.set("io.github.spechurkin.app.Main")
    // Required on Java 25 for native access (sqlite-jdbc JNI and Krema FFM/Panama).
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

distributions {
    main {
        contents {
            from(rootProject.layout.projectDirectory.dir("frontend/dist")) {
                into("frontend")
            }
        }
    }
}

val buildFrontend = tasks.register<Exec>("buildFrontend") {
    val frontendDir = rootProject.layout.projectDirectory.dir("frontend")
    workingDir(frontendDir)
    commandLine(
        if (System.getProperty("os.name").startsWith("Windows")) "npm.cmd" else "npm",
        "run",
        "build"
    )
    inputs.dir(frontendDir.dir("src"))
    inputs.files(
        frontendDir.file("index.html"), frontendDir.file("package.json"),
        frontendDir.file("package-lock.json"), frontendDir.file("tsconfig.json"),
        frontendDir.file("vite.config.ts")
    )
    inputs.dir(layout.projectDirectory.dir("src/main/resources/systems"))
    inputs.files(fileTree(frontendDir) { include("public/**", ".env", ".env.*") })
    outputs.dir(frontendDir.dir("dist"))
}

listOf("installDist", "distZip", "distTar").forEach { taskName ->
    tasks.named(taskName) {
        dependsOn(buildFrontend)
    }
}

dependencies {
    implementation("org.xerial:sqlite-jdbc:$sqliteJdbcVersion")
    implementation("com.fasterxml.jackson.core:jackson-databind:$jacksonVersion")
    implementation("com.ibm.icu:icu4j:$icu4jVersion")
    implementation("org.slf4j:slf4j-api:$slf4jVersion")
    runtimeOnly("org.slf4j:slf4j-simple:$slf4jVersion")

    implementation("build.krema:krema-core:$kremaVersion")
    annotationProcessor("build.krema:krema-processor:$kremaVersion")

    testImplementation(platform("org.junit:junit-bom:$junitBomVersion"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

checkstyle {
    toolVersion = providers.gradleProperty("checkstyleVersion").get()
    maxWarnings = 0
}

tasks.processResources {
    inputs.property("appVersion", appVersion)
    filesMatching("interop/vtmcl.json") {
        filter { line -> line.replace("@appVersion@", appVersion) }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing", "-Werror"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("app.version", appVersion)
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
