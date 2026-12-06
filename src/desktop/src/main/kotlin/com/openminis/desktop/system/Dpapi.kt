package com.openminis.desktop.system

import com.openminis.app.logging.AppLogger
import java.io.File

/**
 * Windows **DPAPI** (`CryptProtectData` / `CryptUnprotectData`) for the local
 * secret store (v0.8.6, audit C P1-4).
 *
 * ### Why DPAPI and not a keystore of our own
 * `androidx.security.crypto.EncryptedSharedPreferences` on Android wraps a Tink
 * keyset with an AndroidKeyStore master key. Windows has no equivalent *managed*
 * key store reachable without a native library, but it does have the OS's own
 * per-user key store, and that is exactly DPAPI: `CryptProtectData` derives the
 * key from the logon credentials, so the ciphertext is readable **only** by the
 * same user on the same machine, and it survives a reboot / a profile move within
 * the machine. No key material of ours to store, leak or rotate.
 *
 * JNA is the documented pure-Java route to crypt32.dll: `net.java.dev.jna:jna-platform`
 * ships the win32 bindings and `jna` carries the native dispatcher for every
 * supported architecture, including `win32-x86-64` for the jlink image.
 *
 * ### Honesty rule
 * DPAPI can be unavailable (a hardened/blocked profile, a missing profile key, a
 * JNA load failure). [available] says so, [unavailableReason] says why, and
 * [describe] is what the settings screen shows. The caller
 * (`EncryptedSharedPreferences`) then falls back to **plaintext plus a logged
 * warning and an ACL restriction** — never to a silent no-op.
 */
object Dpapi {

    private const val TAG = "Dpapi"

    /** `CRYPTPROTECT_UI_FORBIDDEN`: never pop a Windows prompt from a background thread. */
    private const val UI_FORBIDDEN = 0x1

    /** Prefix on every stored value. Distinguishes "already encrypted" from legacy plaintext. */
    const val MARKER = "dpapi1:"

    private val isWindows: Boolean =
        System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

    @Volatile
    private var probe: Result<Unit>? = null

    /** True when protect/unprotect can be used on this machine right now. */
    val available: Boolean
        get() = probeResult().isSuccess

    /** One sentence for 桌面设置 / the log; never throws. */
    val unavailableReason: String
        get() = probeResult().exceptionOrNull()?.let { it.message ?: it::class.java.simpleName }.orEmpty()

    /** A full sentence describing the state of local secret encryption. */
    fun describe(): String = if (available) {
        "已加密（Windows DPAPI，仅当前用户可解密）"
    } else {
        "未加密（DPAPI 不可用：${unavailableReason.ifBlank { "unknown" }}）"
    }

    private fun probeResult(): Result<Unit> {
        val cached = probe
        if (cached != null) return cached
        val result = runCatching {
            kotlin.check(isWindows) { "not Windows" }
            // A round-trip is the only honest probe: the DLL can load and the call
            // still fail for a profile without a master key.
            val sample = "minis-dpapi-probe".toByteArray(Charsets.UTF_8)
            val sealed = protectBytes(sample) ?: error("CryptProtectData returned null")
            val opened = unprotectBytes(sealed) ?: error("CryptUnprotectData returned null")
            kotlin.check(opened.contentEquals(sample)) { "DPAPI round-trip mismatch" }
        }.onFailure {
            AppLogger.warning(TAG, "DPAPI unavailable: ${it.message}")
        }
        probe = result
        return result
    }

    /** Encrypt [plain]; null when DPAPI is not usable. */
    fun protect(plain: String): String? {
        if (!isWindows) return null
        val sealed = runCatching { protectBytes(plain.toByteArray(Charsets.UTF_8)) }.getOrElse {
            AppLogger.warning(TAG, "protect failed: ${it.message}")
            return null
        } ?: return null
        return MARKER + java.util.Base64.getEncoder().encodeToString(sealed)
    }

    /** Decrypt a value produced by [protect]; null when it cannot be opened. */
    fun unprotect(stored: String): String? {
        if (!stored.startsWith(MARKER)) return null
        val bytes = runCatching { java.util.Base64.getDecoder().decode(stored.substring(MARKER.length)) }
            .getOrElse { return null }
        val plain = runCatching { unprotectBytes(bytes) }.getOrElse {
            AppLogger.warning(TAG, "unprotect failed: ${it.message}")
            return null
        } ?: return null
        return String(plain, Charsets.UTF_8)
    }

    // -- JNA calls, isolated so a NoClassDefFoundError is caught here ------------

    private fun protectBytes(data: ByteArray): ByteArray? =
        com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(data, UI_FORBIDDEN)

    private fun unprotectBytes(data: ByteArray): ByteArray? =
        com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(data, UI_FORBIDDEN)

    // -- File ACL ---------------------------------------------------------------

    /**
     * Best-effort ACL narrowing for a secret file: current user full control,
     * inherited ACEs removed.
     *
     * ASCII-only argument vectors (audit A P1-6's rule): `icacls` is started with
     * its **working directory** set to the file's folder and only the bare file
     * name as an argument, and `%USERNAME%` is expanded by `cmd.exe` from the
     * (wide) environment block, so a profile named `张伟` still resolves. The two
     * steps are separate on purpose: if the grant cannot be resolved, inheritance
     * is left alone, because a file with no ACE at all would lock the user out of
     * their own settings.
     *
     * @return null on success, otherwise the reason it was skipped.
     */
    fun restrictToCurrentUser(file: File): String? {
        if (!isWindows || !file.isFile) return "not a Windows file"
        val dir = file.parentFile ?: return "no parent directory"
        val name = file.name
        if (name.any { it.code > 0x7F }) return "file name is not ASCII ($name)"

        val grant = icacls(dir, listOf("/grant:r", "%USERNAME%:F"), name)
        if (grant != 0) return "icacls /grant:r failed (exit $grant)"
        val inherit = icacls(dir, listOf("/inheritance:r"), name)
        if (inherit != 0) return "icacls /inheritance:r failed (exit $inherit)"
        return null
    }

    private fun icacls(dir: File, args: List<String>, name: String): Int = runCatching {
        // cmd.exe is used only for %USERNAME% expansion: the command line itself is
        // ASCII, and the variable comes from the environment block, not the argv.
        val command = listOf("cmd.exe", "/c", "icacls", name) + args
        val process = ProcessBuilder(command)
            .directory(dir)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .start()
        if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return -1
        }
        process.exitValue()
    }.getOrElse {
        AppLogger.warning(TAG, "icacls could not run: ${it.message}")
        -1
    }
}
