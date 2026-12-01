package me.weishu.kernelsu.shizuku

import android.content.Context
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuApplication
import moe.shizuku.server.IShizukuService
import java.io.InputStream
import java.io.OutputStream

data class ShizukuState(
    val installed: Boolean = false,
    val running: Boolean = false,
    val granted: Boolean = false,
    val serverUid: Int = -1,
    val serverVersion: Int = -1,
)

data class ExecResult(val code: Int, val out: String, val err: String)

/**
 * Minimal Shizuku client built on the AIDL already vendored for the Sui engine, so it does not
 * pull in the Shizuku API artifacts (which would duplicate those classes).
 */
object ShizukuClient {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val EXTRA_BINDER = "moe.shizuku.privileged.api.intent.extra.BINDER"

    private const val TAG = "ShizukuClient"
    private const val REQUEST_CODE = 4601
    private const val API_VERSION = 13
    private const val ATTACH_PACKAGE_NAME = "shizuku:attach-args-package-name"
    private const val ATTACH_API_VERSION = "shizuku:attach-args-api-version"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(ShizukuState())
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var service: IShizukuService? = null

    private val deathRecipient = IBinder.DeathRecipient {
        service = null
        refresh()
    }

    private val applicationBinder = object : IShizukuApplication.Stub() {
        override fun bindApplication(data: Bundle?) {
            refresh()
        }

        override fun dispatchRequestPermissionResult(requestCode: Int, data: Bundle?) {
            refresh()
        }

        override fun showPermissionConfirmation(
            requestUid: Int,
            requestPid: Int,
            requestPackageName: String?,
            requestCode: Int,
        ) {
        }

        override fun dispatchServerBinder(binder: IBinder?, packageName: String?, generation: Long): Boolean = false
    }

    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    /** Called by [ShizukuProvider] when the Shizuku server hands over its binder. */
    fun onBinderReceived(context: Context, binder: IBinder?) {
        init(context)
        if (binder == null || !binder.pingBinder()) {
            service = null
            refresh()
            return
        }
        scope.launch {
            try {
                runCatching { service?.asBinder()?.unlinkToDeath(deathRecipient, 0) }
                val s = IShizukuService.Stub.asInterface(binder)
                binder.linkToDeath(deathRecipient, 0)
                service = s
                val args = Bundle().apply {
                    putString(ATTACH_PACKAGE_NAME, context.packageName)
                    putInt(ATTACH_API_VERSION, API_VERSION)
                }
                s.attachApplication(applicationBinder, args)
            } catch (t: Throwable) {
                Log.w(TAG, "attach failed", t)
            }
            refresh()
        }
    }

    fun refresh() {
        scope.launch {
            val ctx = appContext
            val installed = ctx != null && runCatching {
                ctx.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            }.isSuccess
            val s = service
            val running = s?.asBinder()?.pingBinder() == true
            var granted = false
            var uid = -1
            var version = -1
            if (running && s != null) {
                granted = runCatching { s.checkSelfPermission() }.getOrDefault(false)
                uid = runCatching { s.getUid() }.getOrDefault(-1)
                version = runCatching { s.getVersion() }.getOrDefault(-1)
            }
            _state.value = ShizukuState(installed, running, granted, uid, version)
        }
    }

    fun requestPermission() {
        val s = service ?: return
        scope.launch {
            runCatching { s.requestPermission(REQUEST_CODE) }
                .onFailure { Log.w(TAG, "requestPermission failed", it) }
            refresh()
        }
    }

    fun newProcess(cmd: Array<String>): Process? {
        val s = service ?: return null
        val remote = s.newProcess(cmd, null, null) ?: return null
        return RemoteProcess(remote)
    }

    suspend fun exec(command: String): ExecResult = withContext(Dispatchers.IO) {
        try {
            val p = newProcess(arrayOf("sh", "-c", command))
                ?: return@withContext ExecResult(-1, "", "Shizuku belum aktif")
            coroutineScope {
                val out = async { p.inputStream.bufferedReader().readText() }
                val err = async { p.errorStream.bufferedReader().readText() }
                val code = p.waitFor()
                ExecResult(code, out.await(), err.await())
            }
        } catch (t: Throwable) {
            ExecResult(-1, "", t.message ?: t.toString())
        }
    }

    private class RemoteProcess(private val remote: IRemoteProcess) : Process() {
        override fun getOutputStream(): OutputStream =
            ParcelFileDescriptor.AutoCloseOutputStream(remote.getOutputStream())

        override fun getInputStream(): InputStream =
            ParcelFileDescriptor.AutoCloseInputStream(remote.getInputStream())

        override fun getErrorStream(): InputStream =
            ParcelFileDescriptor.AutoCloseInputStream(remote.getErrorStream())

        override fun waitFor(): Int = remote.waitFor()

        override fun exitValue(): Int = remote.exitValue()

        override fun destroy() {
            runCatching { remote.destroy() }
        }
    }
}
