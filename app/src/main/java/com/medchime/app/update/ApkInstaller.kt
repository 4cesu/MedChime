package com.medchime.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.medchime.app.container
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What matters about an app file. [signers] are SHA-256 fingerprints. */
data class ApkIdentity(val packageName: String, val versionCode: Long, val signers: Set<String>)

/** Null when [update] may replace [installed]. Android checks the signature again while installing. */
fun problemWith(update: ApkIdentity?, installed: ApkIdentity): String? = when {
    update == null -> "The downloaded file is not a working app, so it was deleted."
    update.packageName != installed.packageName -> "The downloaded file is a different app, so it was deleted."
    update.signers.isEmpty() || update.signers != installed.signers ->
        "The downloaded file was not made by MedChime's developer, so it was deleted."
    update.versionCode <= installed.versionCode -> "The downloaded file is not newer than this version, so it was deleted."
    else -> null
}

interface ApkInstaller {
    fun problemWith(apk: File): String?

    /** Hands the file to Android, which asks the user. The answer arrives in [InstallReceiver]. */
    suspend fun install(apk: File)
}

class AndroidApkInstaller(private val context: Context) : ApkInstaller {
    private val packages = context.packageManager

    override fun problemWith(apk: File): String? {
        val update = packages.getPackageArchiveInfo(apk.path, IDENTITY_FLAGS)?.identity()
        val installed = packages.getPackageInfo(context.packageName, IDENTITY_FLAGS).identity()
        return problemWith(update, installed)
    }

    override suspend fun install(apk: File) = withContext(Dispatchers.IO) {
        val installer = packages.packageInstaller
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("MedChime", 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            session.commit(InstallReceiver.pendingIntent(context, id).intentSender)
        }
    }

    private fun PackageInfo.identity(): ApkIdentity {
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()
        @Suppress("DEPRECATION")
        val certificates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            signingInfo?.apkContentsSigners ?: signatures
        } else {
            signatures
        }
        val fingerprints = certificates.orEmpty().map { certificate ->
            MessageDigest.getInstance("SHA-256").digest(certificate.toByteArray()).joinToString("") { "%02x".format(it) }
        }
        return ApkIdentity(packageName, code, fingerprints.toSet())
    }

    private companion object {
        @Suppress("DEPRECATION")
        val IDENTITY_FLAGS = PackageManager.GET_SIGNATURES or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            confirm(context, intent)
            return
        }
        Log.i("MedChimeUpdate", "Install status $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        context.container.updater.onInstallFinished(status)
    }

    private fun confirm(context: Context, intent: Intent) {
        @Suppress("DEPRECATION")
        val question = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        if (question == null) {
            context.container.updater.onInstallFinished(PackageInstaller.STATUS_FAILURE)
        } else {
            context.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    companion object {
        /** Must be mutable, because Android adds the result to it. It only ever reaches this class. */
        fun pendingIntent(context: Context, sessionId: Int): PendingIntent {
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            return PendingIntent.getBroadcast(
                context, sessionId, Intent(context, InstallReceiver::class.java), mutable or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
