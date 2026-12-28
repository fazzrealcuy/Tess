package com.example.localsplitinstaller

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast

class MyDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = ComponentName(context, MyDeviceAdminReceiver::class.java)

        dpm.setProfileName(admin, "Work Profile")
        dpm.setProfileEnabled(admin)

        // Daftar aplikasi yang ingin langsung dimunculkan di Work Profile
        // (harus sudah terpasang di profil utama agar installExistingPackage bisa menyalinnya)
        val appsToEnable = listOf(
            context.packageName, // Work Profile Installer itu sendiri
            "com.whatsapp",
            "com.whatsapp.w4b",
            "com.scheler.superproxy"
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            appsToEnable.forEach { pkg ->
                runCatching { dpm.installExistingPackage(admin, pkg) }
            }
        }

        // Aktifkan juga File Manager bawaan bila perlu
        val systemApps = listOf(
            "com.google.android.documentsui",
            "com.android.documentsui"
        )
        systemApps.forEach { pkg ->
            runCatching { dpm.enableSystemApp(admin, pkg) }
        }

        Toast.makeText(context, "Work Profile siap & aplikasi diaktifkan!", Toast.LENGTH_LONG).show()

        val launch = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(launch)
    }
}
