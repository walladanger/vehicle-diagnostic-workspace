package com.openicar.diagnostic.ui

import android.content.Context
import android.net.Uri

object RecordFolderPreferences {
    private const val FILE = "combo_record_storage"
    private const val KEY_URI = "tree_uri"

    fun get(context: Context): Uri? =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY_URI, null)
            ?.let(Uri::parse)

    fun set(context: Context, uri: Uri) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_URI, uri.toString())
            .apply()
    }
}
