package com.openminis.app.data

import android.content.Context
import com.openminis.app.BuildConfig
import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/**
 * The Windows updater: same public surface as the upstream Android checker, so
 * `ui/settings/CheckUpdateSection.kt` (compiled verbatim from the Android tree)
 * drives it without a line changed, but the artefact it deals in is our MSI
 * rather than an APK.
 *
 * What is identical to upstream, because the section reads it:
 *  - [CheckResult]'s variants and field names, [DownloadResult], [check],
 *    [download], [canInstall], [resumablePendingFile], [installApk],
 *    [archiveRefusal], [openInstallPermissionSettings], [RELEASES_URL] and
 *    [isChecking];
 *  - the caching/throttle/badge bookkeeping in [UpdateStateStore] (same ETag,
 *    same `beginAttempt`/`markSuccess`, same persisted "available" record) and
 *    the pending-download record in [PendingUpdateStore];
 *  - the channel rules of [UpdatePolicy]: stable = non-prerelease releases,
 *    beta = every release.
 *
 * What differs, unavoidably:
 *  - the source is our own repo ([BuildConfig.RELEASE_REPO],
 *    `MrColder666/MinisWin`), queried through the GitHub REST API;
 *  - "is this newer" is decided by the release tag's semantic version against
 *    [BuildConfig.VERSION_NAME] — Windows has no build counter, see
 *    [encodeVersion] for what [CheckResult.UpdateAvailable.versionCode] holds;
 *  - the asset is the `.msi` (else `.exe`) whose name starts with `Minis-`,
 *    which is what `compose.desktop`'s `packageName = "Minis"` produces.
 *    Another product name is not an upgrade: an MSI only replaces the product
 *    whose UpgradeCode family it shares, so a foreign installer would install
 *    a second app next to ours instead of updating this one;
 *  - installing is `msiexec /i <file> /passive /norestart`, after which the
 *    process exits — Windows Installer cannot replace a running `Minis.exe`;
 *  - there is no "install unknown apps" permission to hold, so
 *    [canInstall] is always true and [openInstallPermissionSettings] has
 *    nothing to open.
 *
 * Nothing here reports success it did not observe: HTTP failures, a missing
 * asset, a bad download and a failed installer launch each surface as the
 * variant/exception message that describes them.
 */
object UpdateChecker {

    private const val TAG = "UpdateChecker"

    /** Sub-directory of `filesDir` the installers are staged in. */
    private const val UPDATES_DIR = "updates"

    /** Releases per page; pages are fetched until one comes back short. */
    private const val PER_PAGE = 20
    private const val MAX_PAGES = 5

    /**
     * `packageName` of the compose desktop packaging, so our own installers are
     * `Minis-<version>.msi`. See the class comment for why the prefix decides
     * whether a release is installable at all.
     */
    private const val INSTALLER_PREFIX = "Minis-"

    /** How long the app keeps running after `msiexec` was launched, in ms. */
    private const val EXIT_DELAY_MS = 1500L

    /** Public so UI can deep-link users to manual download when GitHub is blocked. */
    const val RELEASES_URL: String = "https://github.com/MrColder666/MinisWin/releases"

    sealed class CheckResult {
        /**
         * Field names are upstream's, including `apkUrl`/`apkSizeBytes`: on this
         * platform they carry the MSI's URL and size.
         */
        data class UpdateAvailable(
            val tagName: String,
            val versionName: String,
            val versionCode: Int?,
            val releaseName: String,
            val changelog: String,
            val apkUrl: String,
            val apkSizeBytes: Long,
            val sha256: String?,
            val releaseUrl: String,
        ) : CheckResult()

        data object UpToDate : CheckResult()

        // The repo has zero usable releases (or 404'd entirely).
        data object NoReleaseAvailable : CheckResult()

        // A newer release exists but carries no installer for this product.
        // Same meaning as upstream's NoApkAsset, with an MSI instead of an APK.
        data class NoApkAsset(val tagName: String) : CheckResult()

        data class Error(val message: String) : CheckResult()

        // GitHub returned 403 / 451 — usually a geo-block or rate-limit.
        data object Forbidden : CheckResult()

        // DNS / connect / read timeout — network unreachable.
        data object NetworkUnreachable : CheckResult()
    }

    sealed class DownloadResult {
        data class Success(val file: File) : DownloadResult()
        data class Error(val message: String) : DownloadResult()
    }

    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    // Follows the default route in Settings > Network; the same client object
    // when nothing is configured.
    private val client: OkHttpClient
        get() = com.openminis.app.network.NetworkHttp.client(
            com.openminis.app.network.NetworkHttp.DEFAULT_TAG,
            baseClient,
        )

    /** One check at a time; an automatic check never starts while any is running. */
    private val inFlight = AtomicBoolean(false)

    val isChecking: Boolean get() = inFlight.get()

    private class HttpFailure(val result: CheckResult) : Exception()

    private fun UpdateStateStore.Available.toResult() = CheckResult.UpdateAvailable(
        tagName = tag, versionName = versionName, versionCode = versionCode, releaseName = releaseName,
        changelog = changelog, apkUrl = apkUrl, apkSizeBytes = apkSize, sha256 = sha256, releaseUrl = releaseUrl,
    )

    /**
     * Check the current channel now, whatever the throttle says, and write the
     * outcome into [UpdateStateStore]: a 200 or a 304 is a success, anything
     * else only stamps the attempt.
     */
    suspend fun check(context: Context, reason: String = "manual"): CheckResult = withContext(Dispatchers.IO) {
        UpdateStateStore.init(context)
        if (!inFlight.compareAndSet(false, true)) {
            AppLogger.info(TAG, "[UpdateCheck] $reason: a check is already running")
            // Wait for it rather than firing a second request.
            while (inFlight.get()) delay(100)
            return@withContext UpdateStateStore.available(context)?.toResult() ?: CheckResult.UpToDate
        }
        try {
            runCheck(context, reason)
        } finally {
            inFlight.set(false)
        }
    }

    private fun runCheck(context: Context, reason: String): CheckResult {
        val channel = UpdateStateStore.channel.value
        val localCode = BuildConfig.VERSION_CODE
        val localName = BuildConfig.VERSION_NAME
        val now = System.currentTimeMillis()
        UpdateStateStore.beginAttempt(context, now, channel, localCode)
        val etag = UpdateStateStore.etag(context)
        AppLogger.info(
            TAG,
            "[UpdateCheck] request reason=$reason channel=${channel.id} local=$localName ($localCode) " +
                "repo=${BuildConfig.RELEASE_REPO} etag=${etag != null}",
        )
        return try {
            val page1 = fetchPage(1, etag)
            if (page1 == null) {
                // 304: nothing changed since the cached result.
                AppLogger.info(TAG, "[UpdateCheck] 304 not modified")
                UpdateStateStore.markSuccess(context, now, etag, null, notModified = true)
                return UpdateStateStore.available(context)?.toResult() ?: CheckResult.UpToDate
            }
            val releases = page1.second.toMutableList()
            var page = 1
            var lastSize = page1.second.size
            while (lastSize >= PER_PAGE && page < MAX_PAGES) {
                page++
                val more = fetchPage(page, null)?.second ?: break
                releases += more
                lastSize = more.size
            }
            decide(context, now, page1.first, releases, channel, localName, localCode)
        } catch (f: HttpFailure) {
            AppLogger.warning(TAG, "[UpdateCheck] failed: ${f.result}")
            f.result
        } catch (e: UnknownHostException) {
            AppLogger.error(TAG, "check failed: UnknownHostException: ${e.message}")
            CheckResult.NetworkUnreachable
        } catch (e: ConnectException) {
            AppLogger.error(TAG, "check failed: ConnectException: ${e.message}")
            CheckResult.NetworkUnreachable
        } catch (e: SocketTimeoutException) {
            AppLogger.error(TAG, "check failed: SocketTimeoutException: ${e.message}")
            CheckResult.NetworkUnreachable
        } catch (e: IOException) {
            // Catch-all for okhttp connection plumbing (e.g. "failed to
            // connect", SSL handshake errors): effectively "can't reach github".
            AppLogger.error(TAG, "check failed: ${e.javaClass.simpleName}: ${e.message}")
            CheckResult.NetworkUnreachable
        } catch (e: Exception) {
            AppLogger.error(TAG, "check failed: ${e.javaClass.simpleName}: ${e.message}")
            CheckResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * One page of the release list, newest first: (ETag, releases), or null
     * for a 304. A 404 is an empty list.
     */
    private fun fetchPage(page: Int, etag: String?): Pair<String?, List<UpdatePolicy.Release>>? {
        val url =
            "https://api.github.com/repos/${BuildConfig.RELEASE_REPO}/releases?per_page=$PER_PAGE&page=$page"
        val b = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
        if (etag != null) b.header("If-None-Match", etag)
        client.newCall(b.build()).execute().use { resp ->
            AppLogger.info(TAG, "GET releases page=$page HTTP ${resp.code}")
            if (resp.code == 304) return null
            if (resp.code == 404) return null to emptyList()
            // 403 = rate-limit or geo-blocked. 451 = legal block. Both map to
            // the same "open Releases in browser" hint.
            if (resp.code == 403 || resp.code == 451) {
                AppLogger.warning(TAG, "GitHub API ${resp.code} — geo-block or rate-limit")
                throw HttpFailure(CheckResult.Forbidden)
            }
            if (!resp.isSuccessful) {
                AppLogger.warning(TAG, "GitHub API ${resp.code}")
                throw HttpFailure(CheckResult.Error("GitHub API ${resp.code}"))
            }
            val body = resp.body?.string() ?: throw HttpFailure(CheckResult.Error("empty body"))
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: throw HttpFailure(CheckResult.Error("bad JSON"))
            return resp.header("ETag") to parseReleases(arr)
        }
    }

    internal fun parseReleases(arr: JSONArray): List<UpdatePolicy.Release> {
        val out = mutableListOf<UpdatePolicy.Release>()
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            val tag = r.optString("tag_name")
            if (tag.isEmpty()) continue
            val assets = mutableListOf<UpdatePolicy.Asset>()
            val ja = r.optJSONArray("assets")
            for (j in 0 until (ja?.length() ?: 0)) {
                val a = ja!!.optJSONObject(j) ?: continue
                val url = a.optString("browser_download_url").ifEmpty { null } ?: continue
                // GitHub reports "digest": "sha256:<hex>" for newer assets;
                // absent -> the download is verified by size only.
                val sha = UpdatePolicy.parseDigest(a.optString("digest", "").ifEmpty { null })
                assets += UpdatePolicy.Asset(a.optString("name"), url, a.optLong("size", 0), sha)
            }
            out += UpdatePolicy.Release(
                tag = tag,
                name = r.optString("name").ifEmpty { tag },
                prerelease = r.optBoolean("prerelease", false),
                draft = r.optBoolean("draft", false),
                body = r.optString("body", ""),
                assets = assets,
                htmlUrl = r.optString("html_url", ""),
            )
        }
        return out
    }

    // ── Versions ────────────────────────────────────────────────────────────

    /** `v0.2.1` -> `0.2.1`; any other tag is taken as written. */
    private fun versionFromTag(tag: String): String = tag.trim().removePrefix("v").removePrefix("V")

    /**
     * The tag's version as an integer, `major*10000 + minor*100 + patch`
     * (`0.2.1` -> 201, `1.14.1` -> 11401). Windows releases carry no build
     * counter, and [UpdateStateStore] needs a comparable integer for the badge
     * and for "skip this version", so the version triple itself is used —
     * `BuildConfig.VERSION_CODE` is the same encoding of `VERSION_NAME`.
     * Null when the tag is not `X.Y[.Z]`.
     */
    internal fun encodeVersion(versionName: String): Int? {
        val core = versionName.trim().removePrefix("v").removePrefix("V").substringBefore('-')
        val parts = core.split('.')
        if (parts.size < 2) return null
        val major = parts[0].toIntOrNull() ?: return null
        val minor = parts[1].toIntOrNull() ?: return null
        val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
        if (major < 0 || major > 200 || minor !in 0..99 || patch !in 0..99) return null
        return major * 10_000 + minor * 100 + patch
    }

    /**
     * This product's installer among [assets]: a `Minis-*.msi`, else a
     * `Minis-*.exe` (same product, same UpgradeCode family), else null — a
     * release that ships only other products' installers cannot update this
     * app. See the class comment.
     */
    internal fun chooseInstaller(assets: List<UpdatePolicy.Asset>): UpdatePolicy.Asset? {
        val ours = assets.filter { it.name.startsWith(INSTALLER_PREFIX, ignoreCase = true) }
        return ours.firstOrNull { it.name.endsWith(".msi", ignoreCase = true) }
            ?: ours.firstOrNull { it.name.endsWith(".exe", ignoreCase = true) }
    }

    /** One release, ready to be compared, or null when it ships no installer. */
    private data class Candidate(
        val release: UpdatePolicy.Release,
        val versionName: String,
        val versionCode: Int?,
        val installer: UpdatePolicy.Asset,
    )

    private fun toCandidate(r: UpdatePolicy.Release): Candidate? {
        val installer = chooseInstaller(r.assets) ?: return null
        val versionName = versionFromTag(r.tag)
        return Candidate(r, versionName, encodeVersion(versionName), installer)
    }

    /** Stable beats a prerelease of the same version; otherwise by version name. */
    private fun compareCandidates(a: Candidate, b: Candidate): Int {
        val c = UpdatePolicy.compareVersionNames(a.versionName, b.versionName)
        if (c != 0) return c
        return if (a.release.prerelease == b.release.prerelease) 0 else if (a.release.prerelease) -1 else 1
    }

    private fun decide(
        context: Context,
        now: Long,
        etag: String?,
        releases: List<UpdatePolicy.Release>,
        channel: UpdatePolicy.Channel,
        localName: String,
        localCode: Int,
    ): CheckResult {
        val eligible = releases.filter { UpdatePolicy.eligible(it, channel) }
        AppLogger.info(
            TAG,
            "[UpdateCheck] releases=${releases.size} eligible=${eligible.size} channel=${channel.id}",
        )
        if (eligible.isEmpty()) {
            UpdateStateStore.markSuccess(context, now, etag, null, notModified = false)
            return CheckResult.NoReleaseAvailable
        }
        val candidates = eligible.mapNotNull { toCandidate(it) }
        val chosen = candidates
            .filter { UpdatePolicy.compareVersionNames(it.versionName, localName) > 0 }
            .maxWithOrNull(::compareCandidates)
        if (chosen != null) {
            val available = UpdateStateStore.Available(
                tag = chosen.release.tag,
                versionName = chosen.versionName,
                versionCode = chosen.versionCode,
                apkUrl = chosen.installer.url,
                apkSize = chosen.installer.size,
                sha256 = chosen.installer.sha256,
                changelog = chosen.release.body,
                releaseName = chosen.release.name.ifBlank { chosen.release.tag },
                releaseUrl = chosen.release.htmlUrl,
            )
            UpdateStateStore.markSuccess(context, now, etag, available, notModified = false)
            AppLogger.info(
                TAG,
                "[UpdateCheck] update available: $localName ($localCode) -> ${chosen.versionName} " +
                    "(${chosen.versionCode}) tag=${chosen.release.tag} installer=${chosen.installer.name}",
            )
            return available.toResult()
        }
        UpdateStateStore.markSuccess(context, now, etag, null, notModified = false)
        // A newer stable release exists but ships no installer for this product.
        val noInstaller = eligible.firstOrNull { r ->
            !r.prerelease && UpdatePolicy.compareVersionNames(versionFromTag(r.tag), localName) > 0 &&
                chooseInstaller(r.assets) == null
        }
        if (noInstaller != null && channel == UpdatePolicy.Channel.STABLE) {
            AppLogger.info(TAG, "[UpdateCheck] ${noInstaller.tag} is newer but ships no MSI for this product")
            return CheckResult.NoApkAsset(noInstaller.tag)
        }
        AppLogger.info(TAG, "[UpdateCheck] up to date: $localName ($localCode) channel=${channel.id}")
        return CheckResult.UpToDate
    }

    // ── Download ────────────────────────────────────────────────────────────

    private fun updatesDir(context: Context): File =
        File(context.filesDir, UPDATES_DIR).apply { mkdirs() }

    /** `Minis-<version>.msi`, or `Minis-update.msi` when the version is unknown. */
    private fun installerName(versionName: String?): String {
        val v = versionName?.trim()?.takeIf { it.isNotEmpty() } ?: return "Minis-update.msi"
        val safe = v.map { if (it.isLetterOrDigit() || it == '.' || it == '-' || it == '_') it else '_' }.joinToString("")
        return "Minis-$safe.msi"
    }

    /**
     * The partial file of a download in progress, if any. [download] continues
     * from it with a `Range` request, so a download interrupted in the middle —
     * or an app restart — costs only the bytes still missing.
     */
    fun partialFile(context: Context, versionName: String? = null): File? =
        File(updatesDir(context), "${installerName(versionName)}.part").takeIf { it.isFile && it.length() > 0 }

    /** `bytes 100-999/1000` -> 1000. */
    private fun totalFromContentRange(header: String?): Long? {
        val h = header?.trim() ?: return null
        val slash = h.lastIndexOf('/')
        if (slash < 0) return null
        return h.substring(slash + 1).trim().toLongOrNull()
    }

    /**
     * Stream the installer from [url] into `<filesDir>/updates/Minis-<version>.msi`,
     * surfacing progress (0..1) through [onProgress] whenever the percentage
     * changes. Returns the on-disk [File] on success; the caller hands it to
     * [installApk].
     *
     * Resumable: bytes already in `<name>.part` are kept, the request asks for
     * the remainder with `Range`, and a server that ignores the range (200) is
     * followed by restarting the file. A check that cannot be reasoned away —
     * a size mismatch, a digest mismatch against [expectedSha256] — discards the
     * download and reports it.
     */
    suspend fun download(
        context: Context,
        url: String,
        versionName: String? = null,
        versionCode: Int? = null,
        expectedSha256: String? = null,
        onProgress: (Float) -> Unit = {},
    ): DownloadResult = withContext(Dispatchers.IO) {
        val dir = updatesDir(context)
        val name = installerName(versionName)
        val outFile = File(dir, name)
        val partFile = File(dir, "$name.part")
        try {
            var resumeFrom = if (partFile.isFile) partFile.length() else 0L
            val builder = Request.Builder()
                .url(url)
                .header("Accept", "application/octet-stream")
            if (resumeFrom > 0) builder.header("Range", "bytes=$resumeFrom-")
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext DownloadResult.Error("HTTP ${resp.code}")
                }
                val appending = resp.code == 206 && resumeFrom > 0
                if (!appending) resumeFrom = 0L
                val body = resp.body ?: return@withContext DownloadResult.Error("empty body")
                val total = if (appending) {
                    totalFromContentRange(resp.header("Content-Range"))
                        ?: (resumeFrom + body.contentLength()).takeIf { body.contentLength() > 0 }
                } else {
                    body.contentLength().takeIf { it > 0 }
                }
                AppLogger.info(
                    TAG,
                    "download ${if (appending) "resume@$resumeFrom" else "start"} total=${total ?: -1} " +
                        "-> ${partFile.absolutePath}",
                )
                body.byteStream().use { input ->
                    FileOutputStream(partFile, appending).use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = resumeFrom
                        var lastReported = -1
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            output.write(buf, 0, read)
                            done += read
                            if (total != null && total > 0) {
                                val pct = ((done * 100) / total).toInt()
                                if (pct != lastReported) {
                                    lastReported = pct
                                    onProgress(pct / 100f)
                                }
                            }
                        }
                    }
                }
                if (total != null && total > 0 && partFile.length() != total) {
                    AppLogger.error(TAG, "download truncated: ${partFile.length()}/$total (kept for resume)")
                    return@withContext DownloadResult.Error(
                        "download incomplete (${partFile.length()} of $total bytes)",
                    )
                }
            }
            if (outFile.exists()) outFile.delete()
            if (!partFile.renameTo(outFile)) {
                partFile.copyTo(outFile, overwrite = true)
                partFile.delete()
            }
            AppLogger.info(TAG, "Downloaded ${outFile.length()} bytes to ${outFile.absolutePath}")
            // Persist so a subsequent app start can reuse the installer without
            // downloading it again. sha256 computed best-effort; verify() falls
            // back to size-only when it is unavailable.
            val sha = runCatching { PendingUpdateStore.sha256(outFile) }
                .onFailure { AppLogger.warning(TAG, "sha256 compute failed: ${it.message}") }
                .getOrNull()
            if (expectedSha256 != null && !expectedSha256.equals(sha, ignoreCase = true)) {
                AppLogger.error(TAG, "[UpdateCheck] sha256 mismatch - discarding the download")
                outFile.delete()
                return@withContext DownloadResult.Error(
                    context.getString(com.openminis.app.R.string.check_update_verify_failed),
                )
            }
            if (versionName != null) {
                PendingUpdateStore.setPending(
                    context,
                    PendingUpdateStore.PendingUpdate(
                        targetVersionName = versionName,
                        targetVersionCode = versionCode,
                        apkPath = outFile.absolutePath,
                        apkSize = outFile.length(),
                        sha256 = sha,
                        downloadedAtMs = System.currentTimeMillis(),
                    ),
                )
            }
            DownloadResult.Success(outFile)
        } catch (e: Exception) {
            // The partial file is left in place on purpose: the next attempt
            // resumes from it.
            AppLogger.error(TAG, "download failed: ${e.javaClass.simpleName}: ${e.message}")
            DownloadResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }

    /** A pending installer from an earlier download, when it is still newer and intact. */
    fun resumablePendingFile(context: Context): File? {
        val pending = PendingUpdateStore.getPending(context) ?: return null
        // Only resume if the persisted target is still newer than the running
        // build — protects against the case where the user updated some other way.
        val stale = pending.targetVersionCode?.let { it <= BuildConfig.VERSION_CODE }
            ?: (UpdatePolicy.compareVersionNames(pending.targetVersionName, BuildConfig.VERSION_NAME) <= 0)
        if (stale) {
            AppLogger.info(TAG, "pending target ${pending.targetVersionName} <= local; clearing")
            PendingUpdateStore.clearPending(context)
            return null
        }
        val file = PendingUpdateStore.verify(pending)
        if (file == null) {
            AppLogger.info(TAG, "pending installer failed integrity; clearing")
            PendingUpdateStore.clearPending(context)
            return null
        }
        if (archiveRefusal(context, file) != null) {
            AppLogger.info(TAG, "pending installer is not a usable MSI; clearing")
            PendingUpdateStore.clearPending(context)
            return null
        }
        return file
    }

    /**
     * Whether this installation may run an installer itself. Windows has no
     * per-app install permission (an MSI is authorised by the account that runs
     * it), so the section's "ask for permission, then resume on ON_RESUME" path
     * is never taken and the dialog goes straight to the installer.
     */
    fun canInstall(context: Context): Boolean = true

    /**
     * Nothing to open: Windows asks for elevation (if the MSI needs it) at the
     * moment `msiexec` runs, not through a per-app setting. Kept — with
     * upstream's signature — because the section calls it when it believes
     * permission is missing.
     */
    fun openInstallPermissionSettings(context: Context) {
        AppLogger.info(TAG, "installApk: no install-permission settings on Windows")
    }

    /**
     * Why [installer] must not be run, read from the file itself; null when it
     * may be installed. The release, the tag and the digest all said it was
     * right — this is the check that cannot be fooled by a mislabelled asset:
     *  - the file exists and is not empty;
     *  - an `.msi` carries the OLE compound-file signature (`D0 CF 11 E0`), an
     *    `.exe` the `MZ` header — a JSON error page or an HTML login wall saved
     *    as `.msi` fails here.
     *
     * Whether it is *newer* is deliberately not read from the file name: that
     * name comes from `compose.desktop`'s `packageVersion`, which is bumped in
     * `build.gradle.kts` separately from `BuildConfig.VERSION_NAME`, so the two
     * can legitimately disagree and a name-based verdict would block a real
     * update. The version that counts is the release's, and
     * [resumablePendingFile] already refuses a pending target that is no longer
     * newer; beyond that Windows Installer enforces its own product/version
     * rules when the package runs.
     */
    fun archiveRefusal(context: Context, installer: File): String? {
        if (!installer.isFile) return "missing"
        if (installer.length() <= 0L) return "empty"
        val head = ByteArray(8)
        val read = runCatching { installer.inputStream().use { it.read(head) } }.getOrDefault(0)
        val isMsi = read >= 4 && head[0] == 0xD0.toByte() && head[1] == 0xCF.toByte() &&
            head[2] == 0x11.toByte() && head[3] == 0xE0.toByte()
        val isExe = read >= 2 && head[0] == 'M'.code.toByte() && head[1] == 'Z'.code.toByte()
        val name = installer.name
        val ok = when {
            name.endsWith(".msi", ignoreCase = true) -> isMsi
            name.endsWith(".exe", ignoreCase = true) -> isExe
            else -> false
        }
        if (!ok) {
            AppLogger.warning(TAG, "[UpdateCheck] ${name} is not a Windows installer (read=$read)")
            return "not-an-installer"
        }
        return null
    }

    /**
     * Run the installer and get out of its way: `msiexec /i "<file>" /passive
     * /norestart` shows its own progress bar, and this process exits a moment
     * later because Windows Installer cannot replace a running `Minis.exe`.
     * The pending record is cleared as soon as the installer is started, so a
     * later resume does not fire it twice.
     *
     * False only when the installer could not be launched at all — the caller
     * then shows its error instead of closing the dialog as if it worked.
     */
    fun installApk(context: Context, apk: File): Boolean {
        val refusal = archiveRefusal(context, apk)
        if (refusal != null) {
            AppLogger.error(TAG, "installApk refused (${apk.absolutePath}): $refusal")
            // Never install it; drop it so a resume does not try again.
            runCatching { apk.delete() }
            PendingUpdateStore.clearPending(context)
            return false
        }
        return try {
            val command = listOf(msiexecPath(), "/i", apk.absolutePath, "/passive", "/norestart")
            AppLogger.info(TAG, "installApk launching ${command.joinToString(" ")} size=${apk.length()}")
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start()
            PendingUpdateStore.clearPending(context)
            AppLogger.info(TAG, "installApk pid=${runCatching { process.pid() }.getOrDefault(-1L)}; exiting shortly")
            Thread(Runnable {
                runCatching { Thread.sleep(EXIT_DELAY_MS) }
                AppLogger.info(TAG, "installApk: closing Minis so the installer can replace its files")
                // v0.8.3: the update path used to `exitProcess(0)` with no
                // cleanup at all — the dock's PowerShell children and the
                // bundled Chromium were still running while the MSI replaced
                // the files they had loaded, and the tray icon was left behind
                // on machines where the shell outlived the process.
                runCatching { com.openminis.desktop.system.Shutdown.run(reason = "update-install") }
                    .onFailure { AppLogger.warning(TAG, "shutdown before update failed: ${it.message}") }
                exitProcess(0)
            }, "minis-update-exit").apply {
                isDaemon = false
                start()
            }
            true
        } catch (e: Exception) {
            AppLogger.error(TAG, "installApk failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    /** `%SystemRoot%\System32\msiexec.exe` when it is there, else rely on PATH. */
    private fun msiexecPath(): String {
        val windir = System.getenv("SystemRoot") ?: System.getenv("windir")
        val exe = windir?.let { File(it, "System32${File.separator}msiexec.exe") }
        return if (exe != null && exe.isFile) exe.absolutePath else "msiexec"
    }
}
