import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URI

plugins {
    kotlin("jvm") version "2.2.20"
    id("org.jetbrains.compose") version "1.13.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20"
    kotlin("plugin.serialization") version "2.2.20"
    id("com.google.devtools.ksp") version "2.2.20-2.0.4"
}

group = "com.openminis"
version = "0.9.2"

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

/**
 * M5: the KaTeX bundle the Android build ships with (`src/android/app/src/main/
 * assets/katex` — katex.min.js/.css, mhchem, the woff2 fonts) is what the desktop
 * formula renderer typesets with. It is copied into the app's resources at build
 * time rather than vendored a second time in this tree, and served to the hidden
 * renderer browser as `minis://app/katex/…` (see `MinisScheme`).
 */
val katexAssetsDir = rootProject.file("../android/app/src/main/assets/katex")

val copyKatexAssets = tasks.register<Sync>("copyKatexAssets") {
    group = "katex"
    description = "Copy the Android KaTeX bundle into the desktop app resources."
    from(katexAssetsDir)
    into(layout.buildDirectory.dir("generated/katex"))
}

tasks.named<org.gradle.language.jvm.tasks.ProcessResources>("processResources") {
    dependsOn(copyKatexAssets)
    from(layout.buildDirectory.dir("generated/katex")) { into("katex") }
}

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

        // Fourth-and-a-half rewrite: ViewModels that are built with no factory.
        //
        // `viewModel()` without a factory uses the owner's default factory — for
        // a nav destination that is the back stack entry's own, which on this
        // platform is *not* one of the factories rewritten above. Its
        // `create(modelClass, extras)` is the default body of
        // `ViewModelProvider.Factory` and throws
        //   "`Factory.create(String, CreationExtras)` is not implemented. …"
        // (lifecycle-viewmodel-desktop 2.9.x; the message text is shared with the
        // platforms that have a String overload, this one has not). The result in
        // a live app: tapping "Restore from backup" killed the composition and the
        // screen never worked again.
        //
        // The four upstream call sites that pass no factory now pass ours, which
        // implements the KClass overload for real (Application → Context → no-arg
        // constructors). The 22 sites that already pass a factory are untouched.
        //
        // 0.9.0 still crashed on "Restore from backup" because this rewrite used
        // to be a literal replacement of "= viewModel()": it missed the
        // fully-qualified `androidx.lifecycle.viewmodel.compose.viewModel()` calls
        // (three of them, in AppNavigation.kt) and the one that passes the nav
        // entry positionally (`viewModel(parent)`). It is now a SHAPE pass over
        // every `viewModel(…)` call in the copied files, and — see the assertion
        // after the rewrites — the build FAILS if a factory-less call survives.
        // A human should never have to find this class of bug again.
        val vmCall = Regex("""\bviewModel\b(<[^<>()]*>)?\s*\(""")

        // A file that declares its own `fun viewModel(…)` (debug/HeadlessChatRunner.kt
        // has one) is talking to ITSELF, not to the lifecycle helper — its calls must
        // not be rewritten. The whole file is skipped in that case.
        val declaresOwnViewModel = Regex("""\bfun\s+viewModel\s*\(""")

        /** Rewrites every factory-less `viewModel(…)` call in [text]. */
        fun addVmFactory(text: String): String {
            if (declaresOwnViewModel.containsMatchIn(text)) return text
            val out = StringBuilder()
            var last = 0
            for (m in vmCall.findAll(text)) {
                val lineStart = text.lastIndexOf('\n', m.range.first).let { if (it < 0) 0 else it + 1 }
                val line = text.substring(lineStart, m.range.first).trim()
                // Skip comments and declarations (`fun viewModel(`).
                if (line.startsWith("//") || line.startsWith("*") || line.startsWith("/*")) continue
                val before = text.substring(maxOf(0, m.range.first - 24), m.range.first)
                if (Regex("""\bfun\s+$""").containsMatchIn(before)) continue
                var i = m.range.last + 1
                var depth = 1
                while (i < text.length && depth > 0) {
                    when (text[i]) {
                        '(' -> depth++
                        ')' -> depth--
                    }
                    i++
                }
                val args = text.substring(m.range.last + 1, i - 1)
                if (args.contains("factory")) continue
                val newArgs = if (args.isBlank()) {
                    "factory = com.openminis.desktop.compat.DesktopVmFactory"
                } else {
                    "$args, factory = com.openminis.desktop.compat.DesktopVmFactory"
                }
                out.append(text, last, m.range.last + 1).append(newArgs)
                last = i - 1
            }
            out.append(text, last, text.length)
            return out.toString()
        }

        rewriteAll("viewmodel-no-factory") { text -> addVmFactory(text) }

        // Assertion: after the rewrites, NO copied file may still call
        // `viewModel(…)` without a factory. That call reaches the nav entry's
        // default factory, whose `create(KClass, extras)` is the throwing default
        // body — the crash the user hit in 0.9.0. Failing the build here is the
        // guarantee that this cannot ship again.
        val leftovers = mutableListOf<String>()
        upstreamSrc.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val text = file.readText()
                if (declaresOwnViewModel.containsMatchIn(text)) return@forEach
                for (m in vmCall.findAll(text)) {
                    val lineStart = text.lastIndexOf('\n', m.range.first).let { if (it < 0) 0 else it + 1 }
                    val line = text.substring(lineStart, m.range.first).trim()
                    if (line.startsWith("//") || line.startsWith("*") || line.startsWith("/*")) continue
                    val before = text.substring(maxOf(0, m.range.first - 24), m.range.first)
                    if (Regex("""\bfun\s+$""").containsMatchIn(before)) continue
                    var i = m.range.last + 1
                    var depth = 1
                    while (i < text.length && depth > 0) {
                        when (text[i]) {
                            '(' -> depth++
                            ')' -> depth--
                        }
                        i++
                    }
                    val args = text.substring(m.range.last + 1, i - 1)
                    if (!args.contains("factory")) {
                        leftovers += "${file.name}:${text.substring(0, m.range.first).count { it == '\n' } + 1}"
                    }
                }
            }
        if (leftovers.isNotEmpty()) {
            throw GradleException(
                "syncUpstream: ${leftovers.size} `viewModel(…)` call(s) still have no factory. " +
                    "On Compose Multiplatform those reach the nav entry's default factory, whose " +
                    "create(KClass, extras) throws \"Factory.create(String, CreationExtras) is not " +
                    "implemented\" and kills the screen.\n  " + leftovers.joinToString("\n  "),
            )
        }

        // Ninth rewrite: the log file's encoding.
        //
        // `AppLogger` opens its daily log with `PrintWriter(FileWriter(file, true))`,
        // and `FileWriter` uses the PLATFORM DEFAULT charset — GBK on a Chinese
        // Windows, UTF-8 on an English one. So the same log file is readable on
        // the machine that wrote it and mojibake everywhere else (observed:
        // "tray=δ��װ����δ��ʼ��" in the file the user was asked to send).
        //
        // The log file is UTF-8 everywhere, always: the writer is replaced with
        // an explicit UTF-8 OutputStreamWriter and the two imports it needs are
        // inserted. Nothing else about the logger changes.
        rewriteAll("logfile-utf8") { text ->
            if (!text.contains("PrintWriter(FileWriter(file, true))")) return@rewriteAll text
            var out = text.replace(
                "PrintWriter(FileWriter(file, true))",
                "PrintWriter(OutputStreamWriter(FileOutputStream(file, true), StandardCharsets.UTF_8))",
            )
            val needed = listOf(
                "import java.io.OutputStreamWriter",
                "import java.io.FileOutputStream",
                "import java.nio.charset.StandardCharsets",
            ).filter { !out.contains(it) }
            if (needed.isNotEmpty()) {
                val pkgEnd = out.indexOf('\n', out.indexOf("package "))
                if (pkgEnd >= 0) {
                    out = out.substring(0, pkgEnd + 1) + needed.joinToString("\n") + "\n" + out.substring(pkgEnd + 1)
                }
            }
            out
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
            text
                .replace(Regex("""\n[ \t]*decorFitsSystemWindows = false,?"""), "")
                .replace(", decorFitsSystemWindows = false", "")
        }

        // Sixth-and-a-half rewrite: ViewModelProvider construction.
        // The multiplatform lifecycle artifact keeps ViewModelProvider's constructors
        // private and exposes `ViewModelProvider.create(store|owner, factory)` instead,
        // so the two places that build one call the factory function.
        rewriteAll("viewmodel-provider") { text ->
            text
                .replace("androidx.lifecycle.ViewModelProvider(", "androidx.lifecycle.ViewModelProvider.create(")
                .replace("= ViewModelProvider(", "= androidx.lifecycle.ViewModelProvider.create(")
        }

        // Seventh rewrite: the loading comet's sweep shader.
        // Compose Desktop's `Shader` is a final Skia-backed class, so an
        // `android.graphics.SweepGradient` cannot be one; the equivalent Compose brush
        // is used instead and the rotation is applied by the draw scope. Two bits of the
        // block are rewritten: the shader construction and the matrix-rotated draw.
        rewriteAll("sweep-gradient") { text ->
            if (!text.contains("android.graphics.SweepGradient")) return@rewriteAll text
            text
                // `android.graphics.SweepGradient(...)` now returns a Compose brush, so
                // `ShaderBrush(shader)` (Compose Desktop's Shader is a final Skia class)
                // is just that brush.
                .replace("ShaderBrush(shader)", "shader")
                // The matrix only existed to rotate the shader; the brush is centred on
                // the pivot, so the rotation is dropped with it.
                .replace("shader.setLocalMatrix(matrix)", "/* [desktop] brush is already centred on the pivot */")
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

/**
 * Embedded Chromium (JCEF) — see docs/BROWSER-DESIGN.md.
 *
 * `me.friwi:jcefmaven` is only the Java bootstrap (CefAppBuilder + the org.cef
 * API); the ~450 MB of Chromium itself lives in a per-platform "natives"
 * artifact. jcefmaven normally downloads that artifact on first launch — the
 * installed app must never do that, so the bundle is fetched and unpacked here,
 * at build time, and shipped inside the app image:
 *
 *   build/jcef                     the unpacked bundle = jcefmaven's "install dir"
 *                                  (CefAppBuilder.setInstallDir), plus the
 *                                  `install.lock` marker jcefmaven writes itself
 *                                  after a successful install
 *   build/jcef-app-resources/windows/jcef   the same tree laid out for jpackage's
 *                                  appResourcesRootDir, so the packaged app finds
 *                                  it at $APPDIR/jcef and never touches the network
 *
 * The natives artifact is published under jcef-api's `release_tag`
 * (from build_meta.json inside the jcef-api jar), *not* under the jcefmaven
 * version 152.0.6:
 *   me.friwi:jcef-natives-windows-amd64:jcef-17e805a+cef-152.0.6+g708dc14+chromium-152.0.7977.83
 */
/**
 * `-PskipChromium=true` builds the app WITHOUT the embedded Chromium bundle.
 *
 * The bundle is 371 MB of the ~400 MB image, and on a slow uplink it dominates
 * the install. The app already degrades honestly when Chromium cannot start
 * ("Chromium could not start: …", with the system browser as the fallback), so
 * this image is used for testing everything else — the agent, the tools, the
 * backup screens, the shell, the notifications.
 */
val skipChromium = providers.gradleProperty("skipChromium").isPresent

val jcefVersion = "152.0.6"
val jcefPlatform = "windows-amd64"
val jcefNativesTag = "jcef-17e805a+cef-152.0.6+g708dc14+chromium-152.0.7977.83"
val jcefNativesJar = layout.buildDirectory.file("jcef-cache/jcef-natives-$jcefPlatform-$jcefNativesTag.jar")
val jcefBundleDir = layout.buildDirectory.dir("jcef")
val jcefAppResourcesDir = layout.buildDirectory.dir("jcef-app-resources")

val fetchJcefNatives = tasks.register("fetchJcefNatives") {
    group = "jcef"
    onlyIf { !skipChromium }
    description = "Fetch the JCEF native bundle jar (~170 MB) from Maven Central into build/jcef-cache."
    val jar = jcefNativesJar.get().asFile
    outputs.file(jar)
    doLast {
        // A jar this big is either complete or clearly broken; the download goes
        // through a .part file so an interrupted run never leaves a usable name.
        if (jar.isFile && jar.length() > 100L * 1024 * 1024) {
            logger.lifecycle("jcef: cached ${jar.name} (${jar.length() / (1024 * 1024)} MB)")
            return@doLast
        }
        // CI restores this directory from the actions/cache entry. If the name
        // ever differs (a different natives tag, a restored archive laid out
        // slightly differently) a complete jar in the cache is still a complete
        // jar: reuse it instead of re-downloading 163 MB.
        // The cache archive can restore with an extra directory level (the
        // observable state on CI is "the cache dir holds one directory, not the
        // jar"), so look a few levels down before giving up.
        val restored = jar.parentFile.walkTopDown()
            .maxDepth(4)
            .filter { it.isFile && it.name.startsWith("jcef-natives-") && it.extension == "jar" }
            .filter { it.length() > 100L * 1024 * 1024 }
            .maxByOrNull { it.length() }
        if (restored != null) {
            logger.lifecycle(
                "jcef: reusing cached ${restored.name} (${restored.length() / (1024 * 1024)} MB) " +
                    "from ${restored.parentFile}",
            )
            jar.parentFile.mkdirs()
            // kotlin.io: `java.nio` is shadowed by the `java` extension inside a
            // Gradle Kotlin DSL script.
            restored.copyTo(jar, overwrite = true)
            return@doLast
        }
        logger.lifecycle(
            "jcef: cache dir ${jar.parentFile} holds " +
                jar.parentFile.walkTopDown().maxDepth(4).filter { it.isFile }.joinToString(", ", limit = 12) { it.name },
        )
        jar.parentFile.mkdirs()
        val url = URI.create(
            "https://repo1.maven.org/maven2/me/friwi/jcef-natives-$jcefPlatform/$jcefNativesTag/" +
                "jcef-natives-$jcefPlatform-$jcefNativesTag.jar",
        ).toURL()
        logger.lifecycle("jcef: downloading $url")
        val part = File(jar.parentFile, jar.name + ".part")
        url.openConnection().apply {
            connectTimeout = 30_000
            readTimeout = 180_000
        }.getInputStream().use { input ->
            BufferedOutputStream(FileOutputStream(part)).use { out ->
                val buffer = ByteArray(1 shl 16)
                var total = 0L
                var reported = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    total += read
                    if (total - reported > 32L * 1024 * 1024) {
                        reported = total
                        logger.lifecycle("jcef: ${total / (1024 * 1024)} MB")
                    }
                }
            }
        }
        if (part.length() < 100L * 1024 * 1024) {
            throw GradleException("jcef: downloaded bundle is too small (${part.length()} bytes)")
        }
        part.renameTo(jar)
        logger.lifecycle("jcef: fetched ${jar.length() / (1024 * 1024)} MB")
    }
}

/** The natives jar holds exactly one entry: the .tar.gz with the whole Chromium bundle. */
val unpackJcefNatives = tasks.register<Copy>("unpackJcefNatives") {
    group = "jcef"
    onlyIf { !skipChromium }
    description = "Extract the .tar.gz out of the JCEF natives jar."
    dependsOn(fetchJcefNatives)
    from(zipTree(jcefNativesJar))
    include("**/*.tar.gz")
    into(layout.buildDirectory.dir("jcef-cache/jar"))
}

/** build/jcef == the directory jcefmaven would have produced on its own first launch. */
val unpackJcefBundle = tasks.register<Copy>("unpackJcefBundle") {
    group = "jcef"
    onlyIf { !skipChromium }
    description = "Unpack the Chromium bundle into build/jcef (jcefmaven's install dir)."
    dependsOn(unpackJcefNatives)
    val archive = layout.buildDirectory
        .file("jcef-cache/jar/jcef-natives-$jcefPlatform-$jcefNativesTag.tar.gz").get().asFile
    from(tarTree(resources.gzip(archive)))
    into(jcefBundleDir)
    doLast {
        // jcefmaven's own install() creates this marker last; with it present
        // CefInstallationChecker reports "already installed" and nothing is
        // downloaded or deleted at runtime.
        val lock = jcefBundleDir.get().file("install.lock").asFile
        if (!lock.exists()) lock.writeText("")
    }
}

/** jpackage's appResourcesRootDir expects <root>/{common,<os-id>}; id for Windows is "windows". */
val prepareJcefAppResources = tasks.register<Sync>("prepareJcefAppResources") {
    group = "jcef"
    onlyIf { !skipChromium }
    description = "Lay the Chromium bundle out for jpackage so it ships inside the app image."
    dependsOn(unpackJcefBundle)
    from(jcefBundleDir)
    into(jcefAppResourcesDir.map { it.dir("windows/jcef") })
}

dependencies {
    // JCEF through jcefmaven: a plain-Java bootstrap (no Kotlin metadata, so it
    // is safe under this build's 2.2.20 compiler, unlike KCEF/compose-webview).
    implementation("me.friwi:jcefmaven:$jcefVersion")

    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    // Icons are the only Compose multiplatform artifact JetBrains stopped
    // publishing after 1.7.3; the API it exposes (ImageVector) has not changed.
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    // Compose Desktop's Dispatchers.Main lives in the Swing artifact. Without it
    // the app dies on start with "Module with the Main dispatcher is missing".
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.1")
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

    // Windows DPAPI for the local secret store (audit C P1-4): pure Java bindings
    // plus bundled win32 natives for every architecture jpackage can produce, so
    // `CryptProtectData` is reachable from a jlink image without our own native code.
    // Implemented in `Dpapi.kt`; if it ever fails to load the shim says so in the
    // log and in 桌面设置 instead of pretending the file is encrypted.
    implementation("net.java.dev.jna:jna:5.14.0")
    implementation("net.java.dev.jna:jna-platform:5.14.0")

    // Real SQLite engine for android.database.sqlite (the skill registry, MCP
    // session overrides, the config audit log, voice-correction learning). Room
    // keeps its own bundled driver; this one serves the SQLiteOpenHelper users,
    // whose desktop shim used to execute nothing at all.
    implementation("org.xerial:sqlite-jdbc:3.50.3.0")

    testImplementation(kotlin("test"))
}

tasks.test { useJUnitPlatform() }

kotlin.sourceSets["main"].kotlin.srcDir(syncUpstream)

compose.desktop {
    application {
        mainClass = "com.openminis.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            // sqlite-jdbc drives the `android.database.sqlite` shim through JDBC, so
            // the jlink image jpackage builds must carry java.sql (and jdk.unsupported,
            // which the driver's native loader touches). Compose only links java.base
            // + java.desktop by default: without these two the app compiles and runs
            // from the IDE but every SQLite open fails inside the installed image.
            modules("java.sql", "jdk.unsupported")
            packageName = "Minis"
            packageVersion = "0.9.2"
            description = "Minis for Windows"
            vendor = "OpenMinis (GPLv3)"
            // Chromium ships inside the image: <root>/windows/** is merged into
            // $APPDIR, so the bundle lands at $APPDIR/jcef and CefRuntime finds it
            // through the `compose.application.resources.dir` system property.
            appResourcesRootDir.set(jcefAppResourcesDir)
            windows {
                iconFile.set(file("icons/minis.ico"))
                menuGroup = "Minis"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "6E2C1C1E-6A3F-4C55-9E9B-6A2C0B7E4D11"
            }
        }
    }
}

/**
 * Everything that produces the app image needs the Chromium bundle laid out:
 * `prepareAppResources` merges appResourcesRootDir into the image's resources
 * dir, the `package*`/`createDistributable` tasks then copy it into the image.
 * Nothing here is wired into `:compileKotlin`, so a plain compile never
 * downloads 170 MB.
 */
tasks.matching { task ->
    task.name != prepareJcefAppResources.name &&
        (
            task.name == "prepareAppResources" ||
                task.name.startsWith("package") ||
                task.name.startsWith("createDistributable")
            )
}.configureEach {
    dependsOn(prepareJcefAppResources)
}
