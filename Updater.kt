package com.ultron.assistant

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings

/** In-app update: downloads the latest APK from the GitHub release and opens the installer. */
object Updater {
    private const val APK_URL = "https://github.com/pinkishyam8928172919-collab/Ultron/releases/download/latest/Ultron.apk"

    fun start(ctx: Context): String {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return "ERROR: Ultron ko 'Install unknown apps' allow karo, phir dobara update bolo"
        }
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val req = DownloadManager.Request(Uri.parse(APK_URL))
            .setTitle("Ultron update")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Ultron-update.apk")
        val id = dm.enqueue(req)
        val rcv = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) != id) return
                try { ctx.applicationContext.unregisterReceiver(this) } catch (_: Throwable) {}
                val uri = dm.getUriForDownloadedFile(id) ?: return
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
            }
        }
        val f = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) ctx.applicationContext.registerReceiver(rcv, f, Context.RECEIVER_EXPORTED)
        else ctx.applicationContext.registerReceiver(rcv, f)
        return "update download ho raha hai, khatam hote hi install screen khulegi"
    }
}
