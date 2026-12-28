package com.example.localsplitinstaller

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import android.widget.Toast

class MyDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = ComponentName(context, MyDeviceAdminReceiver::class.java)

        dpm.setProfileName(admin, "Work Profile")
        dpm.setProfileEnabled(admin)

        // Coba longgarkan pembatasan instalasi sumber tidak dikenal di Work Profile
        runCatching { setUnknownSourcesAllowed(context, true) }

        // Aktifkan/salin aplikasi yang sudah ada di profil utama ke Work Profile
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

        // Aktifkan picker/file manager bawaan bila tersedia di profil kerja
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

    companion object {
        fun setUnknownSourcesAllowed(context: Context, allowed: Boolean) {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admin = ComponentName(context, MyDeviceAdminReceiver::class.java)
            if (!dpm.isProfileOwnerApp(context.packageName)) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (allowed) {
                    runCatching {
                        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
                    }
                    runCatching {
                        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_FOR_USER)
                    }
                } else {
                    runCatching {
                        dpm.addUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_FOR_USER)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                if (allowed) {
                    runCatching {
                        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
                    }
                } else {
                    @Suppress("DEPRECATION")
                    runCatching {
                        dpm.addUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
                    }
                }
            }
        }
    }
}
