import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.2.20"
    id("org.jetbrains.compose") version "1.13.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20"
    kotlin("plugin.serialization") version "2.2.20"
    id("com.google.devtools.ksp") version "2.2.20-2.0.4"
}

group = "com.openminis"
version = "0.2.0"

// The upstream UI libraries pull kotlin-stdlib 2.4.x, whose metadata a 2.2.20
// compiler refuses to read. Pin the stdlib (and drop the legacy jdk7/jdk8
// modules) so the whole classpath stays on one Kotlin version.
configurations.all {
    resolutionStrategy.force("org.jetbrains.kotlin:kotlin-stdlib:2.2.20")
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk7")
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk8")
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        // The port compiles ~600 upstream files at once; keep the full error list.
        freeCompilerArgs.add("-Xmax-errors=500")
    }
}

/**
 * The UI is not re-drawn: files listed in port/upstream-files.txt are copied
 * verbatim out of the Android source tree and compiled as desktop code. The
 * list grows package by package; everything else in src/main is the Windows
 * platform layer and the Android API shims.
 */
val upstreamRoot = rootProject.file("../android/app/src/main/java")
val portListFile = file("port/upstream-files.txt")

val upstreamFiles: List<String> = portListFile.readLines()
    .map(String::trim)
    .filter { it.isNotEmpty() && !it.startsWith("#") }

val syncUpstream = tasks.register<Sync>("syncUpstream") {
    from(upstreamRoot) { include(upstreamFiles) }
    into(layout.buildDirectory.dir("upstream-src"))
    doLast {
        // Second mechanical rewrite: route arguments.
        // With Compose Multiplatform navigation, `NavBackStackEntry.arguments` is an
        // `androidx.savedstate.SavedState`, not an `android.os.Bundle`, and SavedState
        // carries no typed getters. They are provided as extensions in
        // src/main/kotlin/androidx/savedstate/SavedStateGetters.kt — and an extension
        // only resolves where it is imported, so the import is inserted into any copied
        // file that reads `arguments?.getX(...)`. Nothing else in the file changes, and
        // an unused import is only a warning.
        val savedStateImports = listOf(
            "getString", "getInt", "getLong", "getBoolean", "getFloat",
            "getStringArrayList", "getCharSequence", "containsKey",
        ).joinToString("\n") { "import androidx.savedstate.$it" }
        layout.buildDirectory.dir("upstream-src").get().asFile.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val text = file.readText()
                if (!text.contains("arguments") || text.contains("import androidx.savedstate.")) return@forEach
                val pkgEnd = text.indexOf('\n', text.indexOf("package "))
                if (pkgEnd < 0) return@forEach
                file.writeText(
                    text.substring(0, pkgEnd + 1) + savedStateImports + "\n" + text.substring(pkgEnd + 1),
                )
            }

        // Third rewrite: ChatDao.
        // ChatDao declares three `@RawQuery` methods taking Android's
        // SupportSQLiteQuery; Room's multiplatform runtime takes
        // androidx.room.RoomRawQuery instead. Same shape (sql + bind args),
        // so the substitution is mechanical and visible here.
        val chatDao = layout.buildDirectory
            .file("upstream-src/com/openminis/app/data/db/ChatDao.kt").get().asFile
        if (chatDao.exists()) {
            chatDao.writeText(
                chatDao.readText()
                    .replace("import androidx.sqlite.db.SupportSQLiteQuery", "import androidx.room.RoomRawQuery")
                    .replace("SupportSQLiteQuery", "RoomRawQuery"),
            )
        }

        // Everything below this point is the same kind of mechanical, documented
        // rewrite: a construct that cannot mean the same thing off Android, expressed
        // in the API the multiplatform artifacts actually expose. Nothing else in the
        // copied files changes, and each rewrite reports nothing when a file has no
        // such construct.
        val upstreamSrc = layout.buildDirectory.dir("upstream-src").get().asFile
        fun rewriteAll(name: String, transform: (String) -> String) {
            upstreamSrc.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    val text = file.readText()
                    val out = transform(text)
                    if (out != text) file.writeText(out)
                    logger.info("syncUpstream[$name]: rewrote ${file.path}")
                }
        }

        // Fourth rewrite: ViewModel factories.
        // lifecycle-viewmodel 2.9.4 is the multiplatform artifact, whose
        // `ViewModelProvider.Factory` has ONE method:
        //     fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T
        // Upstream overrides Android's `create(modelClass: Class<T>)`, and reads the
        // result with `provider[Foo::class.java]`. Both spellings are rewritten to the
        // KMP ones — `::class.java]` only ever appears in that index-access position
        // (`Intent(context, Foo::class.java)` is untouched).
        rewriteAll("viewmodel-factory") { text ->
            text
                .replace(
                    "create(modelClass: Class<T>): T",
                    "create(modelClass: kotlin.reflect.KClass<T>, extras: androidx.lifecycle.viewmodel.CreationExtras): T",
                )
                .replace("::class.java]", "::class]")
        }

        // Fifth rewrite: PlatformTextStyle.
        // `includeFontPadding` exists only in the Android actual of PlatformTextStyle;
        // the desktop actual takes span/paragraph platform styles, and has no concept of
        // font padding at all. `includeFontPadding = false` therefore becomes the
        // desktop default style — the same visual intent (no extra leading).
        rewriteAll("platform-text-style") { text ->
            text.replace("includeFontPadding = false", "spanStyle = null, paragraphStyle = null")
        }

        // Sixth rewrite: DialogProperties.
        // `decorFitsSystemWindows` is an Android-only DialogProperties argument (it maps
        // to the dialog window's insets behaviour); Compose Desktop's dialog is a window
        // with no system bars. The named argument is dropped.
        rewriteAll("dialog-properties") { text ->
            text.replace(Regex("""\n[ \t]*decorFitsSystemWindows = false,?"""), "")
        }

        // Seventh rewrite: the loading comet's sweep shader.
        // Compose Desktop's `Shader` is a final Skia-backed class, so an
        // `android.graphics.SweepGradient` cannot be one; the equivalent Compose brush
        // is used instead and the rotation is applied by the draw scope. Two bits of the
        // block are rewritten: the shader construction and the matrix-rotated draw.
        rewriteAll("sweep-gradient") { text ->
            if (!text.contains("android.graphics.SweepGradient")) return@rewriteAll text
            text
                .replace(
                    """val shader = android.graphics.SweepGradient(
                    cx, cy,
                    intArrayOf(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                        color.toArgb(),
                    ),
                    floatArrayOf(0f, 0.35f, 1f),
                )
                val comet = ShaderBrush(shader)
                val matrix = android.graphics.Matrix()""",
                    """// [desktop] Compose Desktop's Shader is a final Skia type, so the sweep is
                // built as a Compose brush and rotated by the draw scope below.
                val comet = androidx.compose.ui.graphics.Brush.sweepGradient(
                    0f to androidx.compose.ui.graphics.Color.Transparent,
                    0.35f to androidx.compose.ui.graphics.Color.Transparent,
                    1f to color,
                )""",
                )
                .replace(
                    """                    matrix.setRotate(decorativePhase(tick.value, GROUP_LOADING_PERIOD_MS) * 360f, cx, cy)
                    shader.setLocalMatrix(matrix)
                    drawPath(outline, comet, style = stroke)""",
                    """                    androidx.compose.ui.graphics.drawscope.rotate(
                        degrees = decorativePhase(tick.value, GROUP_LOADING_PERIOD_MS) * 360f,
                        pivot = androidx.compose.ui.geometry.Offset(cx, cy),
                    ) {
                        drawPath(outline, comet, style = stroke)
                    }""",
                )
        }

        // Eighth rewrite: the Skia bridge imports.
        // Two glow/shadow passes draw with the port's `android.graphics.Path`/`Paint`
        // straight onto `canvas.nativeCanvas` (a Skia canvas). Those overloads live in
        // com.openminis.desktop.graphics, and an extension only resolves where it is
        // imported — so the imports are inserted into the copied files that combine a
        // native canvas with android graphics types. Same mechanism as the SavedState
        // imports above.
        val skiaImports = listOf("clipPath", "drawPath", "drawRoundRect")
            .joinToString("\n") { "import com.openminis.desktop.graphics.$it" }
        rewriteAll("skia-bridge-imports") { text ->
            if (!text.contains("nativeCanvas")) return@rewriteAll text
            if (!text.contains("android.graphics.Paint") && !text.contains("android.graphics.Path")) {
                return@rewriteAll text
            }
            if (text.contains("import com.openminis.desktop.graphics.")) return@rewriteAll text
            val pkgEnd = text.indexOf('\n', text.indexOf("package "))
            if (pkgEnd < 0) text else text.substring(0, pkgEnd + 1) + skiaImports + "\n" + text.substring(pkgEnd + 1)
        }
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    // Icons are the only Compose multiplatform artifact JetBrains stopped
    // publishing after 1.7.3; the API it exposes (ImageVector) has not changed.
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    // Android ships org.json in the framework; the JVM does not.
    implementation("org.json:json:20240303")
    // HTTP stack for the provider layer (Android ships OkHttp via Gradle too).
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-sse:4.12.0")

    // Navigation + ViewModel for Compose Desktop (same androidx.* packages).
    implementation("org.jetbrains.androidx.navigation:navigation-compose:2.9.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.9.4")

    // UI libraries the upstream screens use.
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.38.0")


    // Room's multiplatform runtime: upstream's entities and DAOs are compiled
    // unchanged, the desktop declarations live in desktop/data/MinDatabase.kt.
    implementation("androidx.room:room-runtime:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.sqlite:sqlite-bundled:2.7.1")

    testImplementation(kotlin("test"))
}

tasks.test { useJUnitPlatform() }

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
