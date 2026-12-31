plugins {
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
}

group = "ru.pult"
version = "1.0.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

javafx {
    version = "25.0.5"
    modules = listOf("javafx.controls", "javafx.graphics")
}

dependencies {
    implementation("org.java-websocket:Java-WebSocket:1.6.1")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.23.1")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.23.1")
    implementation("net.java.dev.jna:jna:5.19.1")
    implementation("net.java.dev.jna:jna-platform:5.19.1")
    implementation("com.google.zxing:core:3.6.0")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass = "ru.pult.pc.Main"
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

tasks.test {
    useJUnitPlatform()
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}
