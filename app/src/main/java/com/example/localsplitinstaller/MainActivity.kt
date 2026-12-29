package com.example.localsplitinstaller

import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

class MainActivity : AppCompatActivity() {

    data class TargetApp(val label: String, val packageName: String)
    data class ManifestEntry(val fileName: String, val url: String, val sha256: String)

    private val targets = listOf(
        TargetApp("WhatsApp", "com.whatsapp"),
        TargetApp("WhatsApp Business", "com.whatsapp.w4b"),
        TargetApp("Super Proxy", "com.scheler.superproxy"),
        TargetApp("NekoBox", "moe.nb4a")
    )

    private val prefs by lazy { getSharedPreferences("repo_prefs", Context.MODE_PRIVATE) }
    private lateinit var manifestInput: EditText
    private lateinit var profileStatusText: TextView
    private lateinit var btnCreateProfile: Button
    private lateinit var logText: TextView
    private var activeTarget: TargetApp? = null
    private val rowStatusViews = mutableMapOf<String, TextView>()
    private val actionButtons = mutableListOf<Button>()

    private val pickFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val label = activeTarget?.label ?: "APK Lokal"
            Thread { installFromUri(uri, label) }.start()
        }
    }

    private val provisionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            updateLog("Work Profile dibuat! Sekarang buka aplikasi ini dari tab WORK (ikon koper) untuk memasang aplikasi.")
        } else {
            updateLog("Pembuatan Work Profile dibatalkan atau tidak didukung perangkat.")
        }
        refreshStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 48)
        }

        profileStatusText = TextView(this).apply {
            textSize = 15f
            setPadding(0, 0, 0, 20)
        }
        root.addView(profileStatusText)

        btnCreateProfile = Button(this).apply {
            text = "Buat Work Profile"
            setOnClickListener { startWorkProfileProvisioning() }
        }
        root.addView(btnCreateProfile)

        // Konfigurasi URL manifest.json dari VPS
        val manifestLabel = TextView(this).apply {
            text = "URL manifest.json VPS"
            textSize = 13f
            setPadding(0, 24, 0, 6)
        }
        root.addView(manifestLabel)

        manifestInput = EditText(this).apply {
            hint = "https://domain-kamu.my.id/apk-repo/manifest.json"
            setText(prefs.getString("manifest_url", "https://malaysia.fazzpanel.my.id/apk-repo/manifest.json"))
            setSingleLine(true)
        }
        root.addView(manifestInput)

        val btnSaveManifest = Button(this).apply {
            text = "Simpan URL Manifest"
            setOnClickListener {
                val url = manifestInput.text.toString().trim()
                prefs.edit().putString("manifest_url", url).apply()
                Toast.makeText(this@MainActivity, "URL manifest disimpan.", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(btnSaveManifest)

        targets.forEach { target ->
            val title = TextView(this).apply {
                text = "${target.label} (${target.packageName})"
                textSize = 14f
                setPadding(0, 32, 0, 4)
            }
            val statusView = TextView(this).apply {
                textSize = 13f
                setPadding(0, 0, 0, 8)
            }
            rowStatusViews[target.packageName] = statusView

            val btnRow1 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val btnRepoInstall = Button(this).apply {
                text = "Unduh & Pasang (Repo)"
                setOnClickListener {
                    if (!isInWorkProfile()) {
                        Toast.makeText(
                            this@MainActivity,
                            "Buka aplikasi ini dari dalam Work Profile (tab Kerja / ikon koper)!",
                            Toast.LENGTH_LONG
                        ).show()
                        return@setOnClickListener
                    }
                    val manifestUrl = manifestInput.text.toString().trim()
                    prefs.edit().putString("manifest_url", manifestUrl).apply()
                    Thread { installFromRepo(target, manifestUrl) }.start()
                }
            }
            actionButtons.add(btnRepoInstall)

            val btnOpen = Button(this).apply {
                text = "Buka"
                setOnClickListener { launchApp(target.packageName) }
            }
            btnRow1.addView(btnRepoInstall)
            btnRow1.addView(btnOpen)

            val btnRow2 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val btnInstallLocal = Button(this).apply {
                text = "Pilih File Lokal"
                setOnClickListener {
                    if (!isInWorkProfile()) {
                        Toast.makeText(
                            this@MainActivity,
                            "Buka aplikasi ini dari dalam Work Profile (tab Kerja / ikon koper)!",
                            Toast.LENGTH_LONG
                        ).show()
                        return@setOnClickListener
                    }
                    activeTarget = target
                    pickFileLauncher.launch(arrayOf("*/*"))
                }
            }
            actionButtons.add(btnInstallLocal)
            btnRow2.addView(btnInstallLocal)

            root.addView(title)
            root.addView(statusView)
            root.addView(btnRow1)
            root.addView(btnRow2)
        }

        logText = TextView(this).apply {
            text = "Siap digunakan."
            setPadding(0, 32, 0, 0)
        }
        root.addView(logText)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun isInWorkProfile(): Boolean {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isProfileOwnerApp(packageName)
    }

    private fun refreshStatus() {
        val inWork = isInWorkProfile()
        btnCreateProfile.isEnabled = !inWork

        profileStatusText.text = if (inWork) {
            "Status Profil: WORK PROFILE AKTIF (siap pasang di profil kerja)"
        } else {
            "Status Profil: PROFIL UTAMA\nBuat Work Profile dulu, lalu buka ikon aplikasi ini yang ada di tab Work (ikon koper) untuk instalasi."
        }

        actionButtons.forEach { btn ->
            btn.isEnabled = inWork
        }

        targets.forEach { target ->
            val installed = isPackageInstalled(target.packageName)
            rowStatusViews[target.packageName]?.text =
                if (installed) "Status di profil ini: Sudah terpasang" else "Status di profil ini: Belum terpasang"
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(pkg, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun launchApp(pkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent != null) {
            startActivity(intent)
        } else {
            Toast.makeText(this, "Aplikasi belum terpasang di profil ini.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startWorkProfileProvisioning() {
        if (isInWorkProfile()) {
            Toast.makeText(this, "Sudah berada di dalam Work Profile.", Toast.LENGTH_SHORT).show()
            return
        }

        val adminComponent = ComponentName(this, MyDeviceAdminReceiver::class.java)
        val intent = Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                putExtra(
                    DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
                    adminComponent
                )
            } else {
                @Suppress("DEPRECATION")
                putExtra(
                    DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_PACKAGE_NAME,
                    packageName
                )
            }
        }

        if (intent.resolveActivity(packageManager) != null) {
            provisionLauncher.launch(intent)
        } else {
            updateLog("Perangkat ini tidak mendukung pembuatan Work Profile.")
        }
    }

    private fun installFromRepo(target: TargetApp, manifestUrl: String) {
        if (!isInWorkProfile()) {
            updateLog("Dibatalkan: bukan di dalam Work Profile.")
            return
        }
        if (!manifestUrl.startsWith("https://")) {
            updateLog("URL manifest harus memakai HTTPS.")
            return
        }

        setButtonsEnabled(false)
        try {
            updateLog("Mengambil manifest untuk ${target.label}...")
            val manifestJson = fetchText(manifestUrl)
            val entry = parseManifestEntry(manifestJson, target.packageName)
                ?: run {
                    updateLog("Paket ${target.packageName} tidak ada di manifest.json.")
                    return
                }

            val dlDir = File(cacheDir, "repo_downloads").apply { mkdirs() }
            val safeName = File(entry.fileName).name.ifBlank { "${target.packageName}.apk" }
            val outFile = File(dlDir, safeName)

            updateLog("Mengunduh ${entry.fileName}...")
            downloadToFile(entry.url, outFile)

            if (entry.sha256.isNotBlank()) {
                updateLog("Memverifikasi SHA-256...")
                val actual = sha256File(outFile)
                if (!actual.equals(entry.sha256.trim(), ignoreCase = true)) {
                    outFile.delete()
                    updateLog("SHA-256 tidak cocok! File dihapus (expected=${entry.sha256.take(12)}..., got=${actual.take(12)}...).")
                    return
                }
            }

            installFromFile(outFile, target.label)
        } catch (e: Exception) {
            updateLog("Error repo: ${e.message}")
        } finally {
            setButtonsEnabled(true)
        }
    }

    private fun fetchText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "WorkProfileInstaller/1.0")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code saat ambil manifest")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseManifestEntry(jsonStr: String, pkg: String): ManifestEntry? {
        val root = JSONObject(jsonStr)
        val apps = root.optJSONObject("apps") ?: return null
        val obj = apps.optJSONObject(pkg) ?: return null
        val fileName = obj.optString("fileName", "$pkg.apk")
        val url = obj.optString("url", "")
        val sha256 = obj.optString("sha256", "")
        if (url.isBlank()) return null
        return ManifestEntry(fileName, url, sha256)
    }

        private fun downloadToFile(urlStr: String, outFile: File) {
        val tmpFile = File(outFile.parentFile, "${outFile.name}.part")
        if (tmpFile.exists()) tmpFile.delete()

        var downloaded = 0L
        var expectedTotal = -1L
        var attempt = 0
        val maxAttempts = 6

        try {
            while (true) {
                attempt++
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 20_000
                    readTimeout = 300_000
                    setRequestProperty("User-Agent", "WorkProfileInstaller/1.0")
                    setRequestProperty("Accept-Encoding", "identity")
                    if (downloaded > 0L) {
                        setRequestProperty("Range", "bytes=$downloaded-")
                    }
                }

                try {
                    val code = conn.responseCode
                    if (downloaded == 0L && code !in 200..299) {
                        throw IllegalStateException("HTTP $code saat mengunduh APK")
                    }
                    if (downloaded > 0L && code !in listOf(200, 206)) {
                        // Server tidak mendukung Range: mulai ulang dari 0
                        downloaded = 0L
                        tmpFile.delete()
                        continue
                    }

                    if (expectedTotal < 0L) {
                        val contentRange = conn.getHeaderField("Content-Range")
                        val slashIdx = contentRange?.lastIndexOf('/') ?: -1
                        if (slashIdx > 0) {
                            expectedTotal = contentRange!!.substring(slashIdx + 1).trim().toLongOrNull() ?: -1L
                        } else if (code == 200 && conn.contentLengthLong > 0L) {
                            expectedTotal = conn.contentLengthLong
                        }
                    }

                    conn.inputStream.use { input ->
                        FileOutputStream(tmpFile, downloaded > 0L).use { output ->
                            val buf = ByteArray(64 * 1024)
                            var read: Int
                            while (input.read(buf).also { read = it } != -1) {
                                output.write(buf, 0, read)
                                downloaded += read
                            }
                            output.flush()
                        }
                    }

                    if (expectedTotal > 0L && downloaded < expectedTotal) {
                        if (attempt >= maxAttempts) {
                            throw IllegalStateException("Download terpotong ($downloaded / $expectedTotal byte)")
                        }
                        updateLog("Koneksi terputus di ${(downloaded / 1048576)} MB, melanjutkan ($attempt/$maxAttempts)...")
                        Thread.sleep(1500L * attempt)
                        continue
                    }
                    break
                } catch (e: Exception) {
                    if (attempt >= maxAttempts) throw e
                    updateLog("Retry download ($attempt/$maxAttempts): ${e.message}")
                    Thread.sleep(1500L * attempt)
                } finally {
                    conn.disconnect()
                }
            }

            if (outFile.exists()) outFile.delete()
            if (!tmpFile.renameTo(outFile)) {
                throw IllegalStateException("Gagal memindahkan file unduhan")
            }
        } finally {
            if (tmpFile.exists()) tmpFile.delete()
        }
    }

        

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            var read: Int
            while (input.read(buf).also { read = it } != -1) {
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun installFromUri(uri: Uri, label: String) {
        if (!isInWorkProfile()) {
            updateLog("Dibatalkan: bukan di dalam Work Profile.")
            return
        }

        setButtonsEnabled(false)
        try {
            val tempDir = File(cacheDir, "local_pick").apply {
                deleteRecursively()
                mkdirs()
            }
            val displayName = queryDisplayName(uri).ifBlank { "picked.apk" }
            val safeName = File(displayName).name
            val copied = File(tempDir, safeName)
            val input: InputStream = contentResolver.openInputStream(uri) ?: run {
                updateLog("File tidak bisa dibuka.")
                return
            }
            input.use { inp -> FileOutputStream(copied).use { inp.copyTo(it) } }
            installFromFile(copied, label)
        } catch (e: SecurityException) {
            updateLog("File tidak bisa dibaca (mungkin pending/di Trash). Pindahkan ke folder Download lalu coba lagi.")
        } catch (e: Exception) {
            updateLog("Error: ${e.message}")
        } finally {
            setButtonsEnabled(true)
        }
    }

    private fun installFromFile(sourceFile: File, label: String) {
        if (!isInWorkProfile()) {
            updateLog("Dibatalkan: bukan di dalam Work Profile.")
            return
        }

        updateLog("Memproses file untuk $label di Work Profile...")
        runCatching { MyDeviceAdminReceiver.setUnknownSourcesAllowed(this, true) }

        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)

        try {
            val extractDir = File(cacheDir, "splits").apply {
                deleteRecursively()
                mkdirs()
            }

            val apkFiles = extractApksFromFile(sourceFile, extractDir)
            if (apkFiles.isEmpty()) {
                updateLog("Tidak ada file .apk yang ditemukan di dalam file.")
                session.abandon()
                return
            }

            val filtered = filterSplitsForDevice(apkFiles)
            filtered.forEach { apk ->
                session.openWrite(apk.name, 0, apk.length()).use { out ->
                    apk.inputStream().use { input -> input.copyTo(out) }
                    session.fsync(out)
                }
            }

            val intent = Intent(this, InstallReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pendingIntent = PendingIntent.getBroadcast(this, sessionId, intent, flags)

            updateLog("Mengirim ${filtered.size} split ($label) ke PackageInstaller Work Profile...")
            session.commit(pendingIntent.intentSender)
        } catch (e: SecurityException) {
            runCatching { session.abandon() }
            updateLog("Akses instalasi ditolak oleh kebijakan profil.")
        } catch (e: ZipException) {
            runCatching { session.abandon() }
            updateLog("Arsip rusak/terpotong (${e.message}). Unduh ulang file $label lalu coba lagi.")
        } catch (e: Exception) {
            runCatching { session.abandon() }
            updateLog("Error: ${e.message}")
        } finally {
            runCatching { session.close() }
        }
    }

    private fun extractApksFromFile(sourceFile: File, outDir: File): List<File> {
        val lower = sourceFile.name.lowercase()
        val isBundle = lower.endsWith(".xapk") ||
            lower.endsWith(".apks") ||
            lower.endsWith(".apkm") ||
            lower.endsWith(".zip")

        if (!isBundle) {
            val outFile = File(outDir, "base.apk")
            sourceFile.inputStream().use { inp -> FileOutputStream(outFile).use { inp.copyTo(it) } }
            return listOf(outFile)
        }

        val extracted = mutableListOf<File>()
        ZipInputStream(sourceFile.inputStream().buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.endsWith(".apk", ignoreCase = true)) {
                    val safeName = File(entry.name).name
                    val target = File(outDir, safeName)
                    FileOutputStream(target).use { out -> zip.copyTo(out) }
                    extracted.add(target)
                }
                entry = zip.nextEntry
            }
        }
        return extracted
    }

    private fun queryDisplayName(uri: Uri): String {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else ""
                } ?: ""
        }.getOrDefault("")
    }

    private fun filterSplitsForDevice(files: List<File>): List<File> {
        if (files.size == 1) return files
        val abis = Build.SUPPORTED_ABIS.map { it.lowercase() }
        return files.filter { file ->
            val name = file.name.lowercase()
            val isAbiSplit = name.contains("arm64") || name.contains("armeabi") ||
                name.contains("x86_64") || name.contains("x86")
            if (!isAbiSplit) true
            else abis.any { abi ->
                name.contains(abi.replace("-", "_")) || name.contains(abi)
            }
        }.ifEmpty { files }
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        val inWork = isInWorkProfile()
        runOnUiThread {
            actionButtons.forEach { it.isEnabled = enabled && inWork }
        }
    }

    private fun updateLog(text: String) {
        runOnUiThread { logText.text = text }
    }
}
