package me.weishu.kernelsu.shizuku

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.os.Parcelable

/** Receives the Shizuku server binder (`sendBinder`), the same handshake Shizuku's own provider does. */
class ShizukuProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method == "sendBinder" && extras != null) {
            extras.classLoader = moe.shizuku.api.BinderContainer::class.java.classLoader
            @Suppress("DEPRECATION")
            val container = runCatching { extras.getParcelable<Parcelable>(ShizukuClient.EXTRA_BINDER) }.getOrNull()
            val binder: IBinder? = when (container) {
                is moe.shizuku.api.BinderContainer -> container.binder
                is rikka.shizuku.BinderContainer -> container.binder
                else -> null
            }
            val ctx = context
            if (ctx != null) ShizukuClient.onBinderReceived(ctx, binder)
        }
        return Bundle.EMPTY
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
}
