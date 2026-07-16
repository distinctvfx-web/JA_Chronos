package com.routineplanner.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Opens a task's attached link. Supports three kinds:
 *  - "FILE": a content:// (or file://) URI to view (e.g. a PDF).
 *  - "APP":  a package name to launch via its launcher intent.
 *  - "URL":  a web/deep-link URI.
 *
 * All failures are swallowed (returns false) so a stale link never crashes the
 * app — the caller can decide whether to surface a message.
 */
object LinkLauncher {

    fun open(context: Context, linkType: String?, linkUri: String?): Boolean {
        if (linkType.isNullOrBlank() || linkUri.isNullOrBlank()) return false
        return try {
            when (linkType) {
                "APP" -> {
                    val launch = context.packageManager.getLaunchIntentForPackage(linkUri)
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launch); true
                    } else false
                }
                "URL" -> {
                    val uri = Uri.parse(if (linkUri.contains("://")) linkUri else "https://$linkUri")
                    val i = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(i); true
                }
                "FILE" -> {
                    val uri = Uri.parse(linkUri)
                    val i = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(Intent.createChooser(i, "Open").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }
                else -> false
            }
        } catch (e: Throwable) {
            false
        }
    }
}

/** Convert any Drawable (incl. adaptive icons) to a Bitmap for Compose display. */
fun android.graphics.drawable.Drawable.toBitmapSafe(): android.graphics.Bitmap? {
    return try {
        if (this is android.graphics.drawable.BitmapDrawable && bitmap != null) return bitmap
        val w = (intrinsicWidth.takeIf { it > 0 } ?: 96)
        val h = (intrinsicHeight.takeIf { it > 0 } ?: 96)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        setBounds(0, 0, canvas.width, canvas.height)
        draw(canvas)
        bmp
    } catch (e: Throwable) { null }
}
