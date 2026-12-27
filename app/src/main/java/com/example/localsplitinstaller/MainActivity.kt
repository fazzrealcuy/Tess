package com.example.localsplitinstaller

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView

    private val pickFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            Thread { installFromUri(uri) }.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val button = Button(this).apply {
            text = "Pilih APK / XAPK / APKS Lokal"
            setOnClickListener {
                pickFileLauncher.launch(arrayOf("*/*"))
            }
        }
        statusText = TextView(this).apply {
            text = "Siap memilih file paket lokal."
            setPadding(32, 32, 32, 32)
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 64, 32, 32)
            addView(button)
            addView(statusText)
        }
        setContentView(layout)
    }

    private fun installFromUri(uri: Uri) {
        updateStatus("Menyiapkan sesi PackageInstaller...")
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
                updateStatus("Tidak ada file .apk yang ditemukan.")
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

            updateStatus("Mengirim ${filtered.size} split ke installer...")
            session.commit(pendingIntent.intentSender)
        } catch (e: Exception) {
            runCatching { session.abandon() }
            updateStatus("Error: ${e.message}")
        } finally {
            runCatching { session.close() }
        }
    }

    private fun extractApks(uri: Uri, outDir: File): List<File> {
        val header = ByteArray(4)
        val read = contentResolver.openInputStream(uri)?.use { it.read(header) } ?: 0
        val isZip = read >= 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()

        val freshInput: InputStream = contentResolver.openInputStream(uri) ?: return emptyList()
        if (!isZip) {
            val outFile = File(outDir, "base.apk")
            freshInput.use { inp -> FileOutputStream(outFile).use { inp.copyTo(it) } }
            return listOf(outFile)
        }

        val extracted = mutableListOf<File>()
        ZipInputStream(freshInput.buffered()).use { zip ->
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

    private fun updateStatus(text: String) {
        runOnUiThread { statusText.text = text }
    }
}
