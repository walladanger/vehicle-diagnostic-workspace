package com.openicar.diagnostic.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * Source of the real photograph shown on the vehicle hero banner.
 *
 * Today the app ships no photos, so [photoFor] returns null and [VehicleHeroView] draws
 * its own illustration instead. This is the seam for the future "model pack" feature the
 * owner described: a purchased pack drops image files named by the VIN [imageKey] (e.g.
 * "volkswagen.jpg") into the app's private `car-packs` directory, and this lookup starts
 * returning them with no other code change.
 */
object CarImageLibrary {
    private const val PACK_DIR = "car-packs"
    private val extensions = listOf("jpg", "jpeg", "png", "webp")

    /** Returns a decoded photo for the decoded-VIN image key, or null when no pack supplies one. */
    fun photoFor(context: Context, imageKey: String?): Bitmap? {
        val key = imageKey?.takeIf { it.isNotBlank() } ?: return null
        val dir = File(context.filesDir, PACK_DIR)
        if (!dir.isDirectory) return null
        val file = extensions
            .map { File(dir, "$key.$it") }
            .firstOrNull { it.isFile }
            ?: return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }
}
