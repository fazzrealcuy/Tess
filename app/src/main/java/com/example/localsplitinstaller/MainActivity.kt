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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

class MainActivity : AppCompatActivity() {

    data class TargetApp(val label: String, val packageName: String)

    private val targets = listOf(
        TargetApp("WhatsApp", "com.whatsapp"),
        TargetApp("WhatsApp Business", "com.whatsapp.w4b"),
        TargetApp("Super Proxy", "com.scheler.superproxy")
    )

    private lateinit var profileStatusText: TextView
    private lateinit var btnCreateProfile: Button
    private lateinit var logText: TextView
    private var activeTarget: TargetApp? = null
    private val rowStatusViews = mutableMapOf<String, TextView>()
    private val installButtons = mutableListOf<Button>()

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
            setPadding(0, 0, 0, 24)
        }
        root.addView(profileStatusText)

        btnCreateProfile = Button(this).apply {
            text = "Buat Work Profile"
            setOnClickListener { startWorkProfileProvisioning() }
        }
        root.addView(btnCreateProfile)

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

            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val btnInstall = Button(this).apply {
                text = "Pilih & Pasang (Work)"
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
            installButtons.add(btnInstall)

            val btnOpen = Button(this).apply {
                text = "Buka"
                setOnClickListener { launchApp(target.packageName) }
            }
            btnRow.addView(btnInstall)
            btnRow.addView(btnOpen)

            root.addView(title)
            root.addView(statusView)
            root.addView(btnRow)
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

        installButtons.forEach { btn ->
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

    private fun installFromUri(uri: Uri, label: String) {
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
            val tempDir = File(cacheDir, "splits").apply {
                deleteRecursively()
                mkdirs()
            }

            val apkFiles = extractApks(uri, tempDir)
            if (apkFiles.isEmpty()) {
                updateLog("Tidak ada file .apk yang ditemukan di dalam file yang dipilih.")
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
            updateLog("File tidak bisa dibaca (mungkin pending/di Trash). Pindahkan ke folder Download lalu coba lagi.")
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

    private fun extractApks(uri: Uri, outDir: File): List<File> {
        val displayName = queryDisplayName(uri).lowercase()
        val isBundle = displayName.endsWith(".xapk") ||
            displayName.endsWith(".apks") ||
            displayName.endsWith(".zip")

        val input: InputStream = contentResolver.openInputStream(uri) ?: return emptyList()

        // APK tunggal (misalnya "Whatsapp (1).apk"): salin langsung tanpa ZipInputStream
        if (!isBundle) {
            val outFile = File(outDir, "base.apk")
            input.use { inp -> FileOutputStream(outFile).use { inp.copyTo(it) } }
            return listOf(outFile)
        }

        val extracted = mutableListOf<File>()
        ZipInputStream(input.buffered()).use { zip ->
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

    private fun updateLog(text: String) {
        runOnUiThread { logText.text = text }
    }
}
