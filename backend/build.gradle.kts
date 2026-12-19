plugins {
    java
    application
}

val javaTargetVersion = providers.gradleProperty("javaVersion").get().toInt()
val sqliteJdbcVersion = providers.gradleProperty("sqliteJdbcVersion").get()
val jacksonVersion = providers.gradleProperty("jacksonVersion").get()
val icu4jVersion = providers.gradleProperty("icu4jVersion").get()
val slf4jVersion = providers.gradleProperty("slf4jVersion").get()
val junitBomVersion = providers.gradleProperty("junitBomVersion").get()
val kremaEnabled = providers.gradleProperty("kremaEnabled").map(String::toBoolean).getOrElse(false)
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

dependencies {
    implementation("org.xerial:sqlite-jdbc:$sqliteJdbcVersion")
    implementation("com.fasterxml.jackson.core:jackson-databind:$jacksonVersion")
    implementation("com.ibm.icu:icu4j:$icu4jVersion")
    implementation("org.slf4j:slf4j-api:$slf4jVersion")
    runtimeOnly("org.slf4j:slf4j-simple:$slf4jVersion")

    // Krema official docs primarily cover Maven (pom.xml) and build.krema artifacts.
    // Enable via -PkremaEnabled=true (and -PkremaRepoUrl=... if not on Maven Central)
    // once exact krema-core/krema-processor coordinates are confirmed.
    if (kremaEnabled) {
        implementation("build.krema:krema-core:$kremaVersion")
        annotationProcessor("build.krema:krema-processor:$kremaVersion")
    }

    testImplementation(platform("org.junit:junit-bom:$junitBomVersion"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
