import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.2.20"
    id("org.jetbrains.compose") version "1.13.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20"
}

group = "com.openminis"
version = "0.2.0"

kotlin {
    jvmToolchain(17)
}

/**
 * The UI is not re-drawn: files listed in port/upstream-files.txt are copied
 * verbatim out of the Android source tree and compiled as desktop code. The
 * list grows package by package; everything else in src/main is the Windows
 * platform layer and the Android API shims.
 */
val upstreamRoot = rootProject.file("../android/app/src/main/java")
val portListFile = file("port/upstream-files.txt")

val upstreamFiles = providers.fileContents(portListFile).asText.map { text ->
    text.lineSequence().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
}

val syncUpstream = tasks.register<Sync>("syncUpstream") {
    from(upstreamRoot) { include(upstreamFiles) }
    into(layout.buildDirectory.dir("upstream-src"))
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    // Icons are the only Compose multiplatform artifact JetBrains stopped
    // publishing after 1.7.3; the API it exposes (ImageVector) has not changed.
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
}

kotlin.sourceSets["main"].kotlin.srcDir(syncUpstream)

compose.desktop {
    application {
        mainClass = "com.openminis.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Minis"
            packageVersion = "0.2.0"
            description = "Minis for Windows"
            vendor = "OpenMinis (GPLv3)"
            windows {
                menuGroup = "Minis"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "6E2C1C1E-6A3F-4C55-9E9B-6A2C0B7E4D11"
            }
        }
    }
}
