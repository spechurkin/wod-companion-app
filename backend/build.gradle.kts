import java.io.File
import org.gradle.process.ExecOperations
import javax.inject.Inject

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
    from(layout.projectDirectory.file("packaging/icon.ico")) {
        into("icons")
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

interface ExecOps {
    @get:Inject
    val execOperations: ExecOperations
}

val execOps = objects.newInstance<ExecOps>()

val hostOsName = System.getProperty("os.name").lowercase()
val hostOs = when {
    hostOsName.contains("win") -> "windows"
    hostOsName.contains("mac") || hostOsName.contains("darwin") -> "macos"
    else -> "linux"
}
val rawHostArch = System.getProperty("os.arch").lowercase()
val kremaArch = when {
    rawHostArch.contains("aarch64") || rawHostArch.contains("arm64") -> "aarch64"
    rawHostArch.contains("amd64") || rawHostArch.contains("x86_64") || rawHostArch == "x64" -> "x86_64"
    else -> rawHostArch
}
val artifactArch = when (kremaArch) {
    "x86_64" -> "x64"
    "aarch64" -> "arm64"
    else -> kremaArch
}

val jpackageAppName = "WoD Desktop"
val jpackageArtifactPrefix = "wod-companion-app"
val jpackageVendor = "Svyatoslav Pechurkin"
val jpackageDescription = "Desktop character sheet manager for World of Darkness"
val jpackageCopyright = "Copyright (c) 2026 Svyatoslav Pechurkin"
val jpackageAboutUrl = "https://github.com/spechurkin/wod-companion-app"
val jpackageWinUpgradeUuid = "6b56f0d8-3d7a-4b4e-9f25-3c1a8d7e4b19"
val jpackageMacIdentifier = "io.github.spechurkin.woddesktop"
val jpackageModules = "java.base,java.desktop,java.logging,java.net.http,java.sql,jdk.httpserver"

val numericAppVersion = appVersion.substringBefore('-')
// shortcut: JDK 25 jpackage rejects 0.x.y on macOS (JDK-8380634); drop once appVersion >= 1.0.0 or JDK 27+.
val jpackageVersion = if (hostOs == "macos" && numericAppVersion.startsWith("0.")) {
    "1.0.0"
} else {
    numericAppVersion
}

val javaToolchainHome = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(javaTargetVersion))
}.map { it.metadata.installationPath }
val toolExeSuffix = if (hostOs == "windows") ".exe" else ""
val jlinkExecutable = javaToolchainHome.map { it.file("bin/jlink$toolExeSuffix").asFile.absolutePath }
val jpackageExecutable = javaToolchainHome.map {
    it.file("bin/jpackage$toolExeSuffix").asFile.absolutePath
}

val jpackageRootDir = layout.buildDirectory.dir("jpackage")
val jpackageRuntimeDir = jpackageRootDir.map { it.dir("runtime") }
val jpackageInputDir = jpackageRootDir.map { it.dir("input") }
val jpackageAppContentDir = jpackageRootDir.map { it.dir("app-content") }
val jpackageImageDir = jpackageRootDir.map { it.dir("image") }
val jpackageResourcesDir = jpackageRootDir.map { it.dir("resources") }
val jpackageInstallersDir = jpackageRootDir.map { it.dir("installers") }
val jpackageTmpDir = jpackageRootDir.map { it.dir("tmp") }

val kremaCoreJar = configurations.runtimeClasspath.flatMap { it.elements }.map { elements ->
    elements.map { it.asFile }.firstOrNull { it.name.startsWith("krema-core-") }
        ?: throw GradleException("krema-core JAR not found on runtimeClasspath")
}

val nativeLibGlob = when (hostOs) {
    "windows" -> "*.dll"
    "macos" -> "*.dylib"
    else -> "*.so"
}

fun deleteTree(dir: File) {
    if (!dir.exists()) {
        return
    }
    dir.walkBottomUp().forEach { file ->
        file.setWritable(true)
        if (!file.delete() && file.exists()) {
            throw GradleException("Failed to delete ${file.absolutePath}")
        }
    }
}

val createRuntimeImage = tasks.register("createRuntimeImage") {
    group = "distribution"
    description = "Build minimal Java $javaTargetVersion runtime image via jlink."
    inputs.property("javaVersion", javaTargetVersion)
    inputs.property("modules", jpackageModules)
    inputs.property("hostOs", hostOs)
    inputs.property("hostArch", kremaArch)
    outputs.dir(jpackageRuntimeDir)
    doLast {
        val outputDir = jpackageRuntimeDir.get().asFile
        deleteTree(outputDir)
        outputDir.parentFile.mkdirs()
        execOps.execOperations.exec {
            commandLine(
                jlinkExecutable.get(),
                "--add-modules", jpackageModules,
                "--strip-debug",
                "--no-header-files",
                "--no-man-pages",
                "--strip-native-commands",
                "--compress=zip-6",
                "--output", outputDir.absolutePath
            )
        }
    }
}

val prepareJpackageInput = tasks.register<Sync>("prepareJpackageInput") {
    group = "distribution"
    description = "Stage backend JARs, frontend dist, and non-Windows native libs for jpackage."
    dependsOn(tasks.jar, buildFrontend)
    into(jpackageInputDir)
    from(tasks.jar)
    from(configurations.runtimeClasspath)
    from(rootProject.layout.projectDirectory.dir("frontend/dist")) {
        into("frontend")
    }
    if (hostOs != "windows") {
        from(kremaCoreJar.map { zipTree(it) }) {
            include("native/$hostOs/$kremaArch/$nativeLibGlob")
            eachFile { path = "native/$name" }
            includeEmptyDirs = false
        }
    }
}

val prepareJpackageAppContent = tasks.register<Sync>("prepareJpackageAppContent") {
    group = "distribution"
    description = "Stage Windows WebView DLLs alongside the jpackage executable."
    into(jpackageAppContentDir)
    if (hostOs == "windows") {
        from(kremaCoreJar.map { zipTree(it) }) {
            include("native/windows/$kremaArch/$nativeLibGlob")
            eachFile { path = name }
            includeEmptyDirs = false
        }
    }
}

val jpackageIconFile = layout.projectDirectory.file(
    "packaging/icon." + when (hostOs) {
        "windows" -> "ico"
        "macos" -> "icns"
        else -> "png"
    }
).asFile

val prepareJpackageResources = tasks.register<Sync>("prepareJpackageResources") {
    group = "distribution"
    description = "Stage platform-specific jpackage installer branding resources."
    into(jpackageResourcesDir)
    when (hostOs) {
        "windows" -> {
            val winDir = layout.projectDirectory.dir("packaging/windows")
            val escapedOutDir = jpackageResourcesDir.get().asFile.absolutePath
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
            from(winDir) {
                include("*.bmp")
            }
            from(winDir) {
                include("main.wxs")
                filter { line -> line.replace("@RESOURCE_DIR@", escapedOutDir) }
            }
        }
        "macos" -> {
            from(layout.projectDirectory.dir("packaging/macos"))
            if (jpackageIconFile.isFile) {
                from(jpackageIconFile) {
                    rename { "$jpackageAppName-volume.icns" }
                }
            }
        }
    }
}

val jpackageImage = tasks.register("jpackageImage") {
    group = "distribution"
    description = "Build a self-contained jpackage app-image for the current OS."
    dependsOn(createRuntimeImage, prepareJpackageInput)
    if (hostOs == "windows") {
        dependsOn(prepareJpackageAppContent)
    }
    inputs.dir(jpackageRuntimeDir)
    inputs.dir(jpackageInputDir)
    if (hostOs == "windows") {
        inputs.dir(jpackageAppContentDir)
    }
    inputs.property("appName", jpackageAppName)
    inputs.property("appVersion", appVersion)
    inputs.property("jpackageVersion", jpackageVersion)
    inputs.property("hostOs", hostOs)
    inputs.property("hostArch", kremaArch)
    if (jpackageIconFile.isFile) {
        inputs.file(jpackageIconFile)
    }
    outputs.dir(jpackageImageDir)
    doLast {
        val outputDir = jpackageImageDir.get().asFile
        deleteTree(outputDir)
        outputDir.mkdirs()

        val mainJarName = tasks.jar.get().archiveFileName.get()
        val args = mutableListOf(
            jpackageExecutable.get(),
            "--type", "app-image",
            "--dest", outputDir.absolutePath,
            "--name", jpackageAppName,
            "--app-version", jpackageVersion,
            "--vendor", jpackageVendor,
            "--description", jpackageDescription,
            "--copyright", jpackageCopyright,
            "--input", jpackageInputDir.get().asFile.absolutePath,
            "--main-jar", mainJarName,
            "--main-class", application.mainClass.get(),
            "--runtime-image", jpackageRuntimeDir.get().asFile.absolutePath,
            "--java-options", "--enable-native-access=ALL-UNNAMED",
            "--java-options", "-Dapp.version=$appVersion",
            "--java-options", "-Dwod.frontendDir=\$APPDIR/frontend"
        )
        if (jpackageIconFile.isFile) {
            args.addAll(listOf("--icon", jpackageIconFile.absolutePath))
        }
        when (hostOs) {
            "windows" -> {
                val nativeDlls = jpackageAppContentDir.get().asFile.listFiles()
                    ?.filter { it.isFile }
                    ?.sortedBy { it.name }
                    .orEmpty()
                if (nativeDlls.isEmpty()) {
                    throw GradleException("Missing staged Windows WebView DLLs")
                }
                args.addAll(
                    listOf(
                        "--app-content", nativeDlls.joinToString(",") { it.absolutePath },
                        "--java-options", "-Djava.library.path=\$ROOTDIR"
                    )
                )
            }
            "macos" -> {
                args.addAll(
                    listOf(
                        "--java-options", "-Djava.library.path=\$APPDIR/native",
                        "--java-options", "-XstartOnFirstThread",
                        "--mac-package-identifier", jpackageMacIdentifier,
                        "--mac-package-name", jpackageAppName,
                        "--mac-app-category", "public.app-category.role-playing-games"
                    )
                )
            }
            else -> {
                args.addAll(
                    listOf(
                        "--java-options", "-Djava.library.path=\$APPDIR/native"
                    )
                )
            }
        }
        execOps.execOperations.exec {
            commandLine(args)
        }
    }
}

fun hasCommand(name: String): Boolean {
    val pathEnv = System.getenv("PATH") ?: return false
    return pathEnv.split(File.pathSeparator).any { dir ->
        dir.isNotBlank() && File(dir, name).let { it.isFile && it.canExecute() }
    }
}

val requestedJpackageTypes = providers.gradleProperty("jpackageTypes")

tasks.register("jpackage") {
    group = "distribution"
    description = "Build native jpackage installer(s) for the current OS " +
        "(override with -PjpackageTypes=exe,msi|dmg,pkg|deb,rpm)."
    dependsOn(jpackageImage, prepareJpackageResources)
    inputs.dir(jpackageImageDir)
    inputs.files(prepareJpackageResources)
    inputs.property("appVersion", appVersion)
    inputs.property("jpackageVersion", jpackageVersion)
    inputs.property("hostOs", hostOs)
    inputs.property("hostArch", artifactArch)
    inputs.property("jpackageTypes", requestedJpackageTypes.orElse("default"))
    if (jpackageIconFile.isFile) {
        inputs.file(jpackageIconFile)
    }
    outputs.dir(jpackageInstallersDir)
    doLast {
        val supportedTypes = when (hostOs) {
            "windows" -> listOf("exe", "msi", "app-image")
            "macos" -> listOf("dmg", "pkg", "app-image")
            else -> listOf("deb", "rpm", "app-image")
        }
        val selectedTypes = requestedJpackageTypes.orNull
            ?.split(',')
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            ?: when (hostOs) {
                "windows" -> listOf("exe", "msi")
                "macos" -> listOf("dmg")
                else -> buildList {
                    if (hasCommand("dpkg-deb") && hasCommand("fakeroot")) {
                        add("deb")
                    }
                    if (hasCommand("rpmbuild")) {
                        add("rpm")
                    }
                    if (isEmpty()) {
                        throw GradleException(
                            "No Linux installer packager found (need fakeroot+dpkg-deb for .deb " +
                                "or rpmbuild for .rpm). Install them or run :backend:jpackageImage."
                        )
                    }
                }
            }

        val invalid = selectedTypes.filterNot { it in supportedTypes }
        if (invalid.isNotEmpty()) {
            throw GradleException(
                "Unsupported jpackage type(s) $invalid on $hostOs; supported: $supportedTypes"
            )
        }

        val outDir = jpackageInstallersDir.get().asFile
        deleteTree(outDir)
        outDir.mkdirs()

        val builtAppImage = if (hostOs == "macos") {
            jpackageImageDir.get().asFile.resolve("$jpackageAppName.app")
        } else {
            jpackageImageDir.get().asFile.resolve(jpackageAppName)
        }
        if (!builtAppImage.exists()) {
            throw GradleException("Expected jpackage app-image at ${builtAppImage.absolutePath}")
        }

        for (pkgType in selectedTypes) {
            if (pkgType == "app-image") {
                continue
            }
            val stageOut = jpackageTmpDir.get().asFile.resolve("out-$pkgType")
            val stageTemp = jpackageTmpDir.get().asFile.resolve("work-$pkgType")
            deleteTree(stageOut)
            deleteTree(stageTemp)
            stageOut.mkdirs()

            val args = mutableListOf(
                jpackageExecutable.get(),
                "--type", pkgType,
                "--dest", stageOut.absolutePath,
                "--temp", stageTemp.absolutePath,
                "--app-image", builtAppImage.absolutePath,
                "--name", jpackageAppName,
                "--app-version", jpackageVersion,
                "--vendor", jpackageVendor,
                "--description", jpackageDescription,
                "--copyright", jpackageCopyright,
                "--about-url", jpackageAboutUrl
            )
            if (jpackageIconFile.isFile) {
                args.addAll(listOf("--icon", jpackageIconFile.absolutePath))
            }
            val resourceDir = jpackageResourcesDir.get().asFile
            if (resourceDir.isDirectory && !resourceDir.listFiles().isNullOrEmpty()) {
                args.addAll(listOf("--resource-dir", resourceDir.absolutePath))
            }
            when (hostOs) {
                "windows" -> {
                    args.addAll(
                        listOf(
                            "--win-dir-chooser",
                            "--win-menu",
                            "--win-menu-group", jpackageAppName,
                            "--win-shortcut",
                            "--win-shortcut-prompt",
                            "--win-per-user-install",
                            "--win-upgrade-uuid", jpackageWinUpgradeUuid
                        )
                    )
                }
                "macos" -> {
                    args.addAll(
                        listOf(
                            "--mac-package-identifier", jpackageMacIdentifier,
                            "--mac-package-name", jpackageAppName,
                            "--mac-app-category", "public.app-category.role-playing-games"
                        )
                    )
                }
                else -> {
                    args.addAll(
                        listOf(
                            "--linux-package-name", jpackageArtifactPrefix,
                            "--linux-shortcut",
                            "--linux-menu-group", "Game;RolePlaying;"
                        )
                    )
                    if (pkgType == "deb") {
                        args.addAll(
                            listOf(
                                "--linux-deb-maintainer",
                                "Svyatoslav Pechurkin <spechurkin@users.noreply.github.com>",
                                "--linux-app-category", "games",
                                "--linux-package-deps",
                                "libwebkit2gtk-4.1-0, libgtk-3-0t64 | libgtk-3-0"
                            )
                        )
                    } else if (pkgType == "rpm") {
                        args.addAll(
                            listOf(
                                "--linux-rpm-license-type", "MIT",
                                "--linux-app-category", "Amusements/Games",
                                "--linux-package-deps",
                                "libwebkit2gtk-4.1.so.0()(64bit), libgtk-3.so.0()(64bit)"
                            )
                        )
                    }
                }
            }

            execOps.execOperations.exec {
                commandLine(args)
            }

            val produced = stageOut.listFiles()
                ?.firstOrNull { it.isFile && it.name.endsWith(".$pkgType", ignoreCase = true) }
                ?: throw GradleException(
                    "jpackage ($pkgType) did not produce a .$pkgType file in ${stageOut.absolutePath}"
                )
            val targetName = "$jpackageArtifactPrefix-$appVersion-$hostOs-$artifactArch.$pkgType"
            val targetFile = outDir.resolve(targetName)
            if (!produced.renameTo(targetFile)) {
                produced.copyTo(targetFile, overwrite = true)
                produced.delete()
            }
            deleteTree(stageTemp)
            deleteTree(stageOut)
        }
    }
}
