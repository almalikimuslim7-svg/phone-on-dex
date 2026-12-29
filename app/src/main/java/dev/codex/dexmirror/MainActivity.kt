package dev.codex.dexmirror

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.SurfaceTexture
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Surface
import android.view.TextureView
import android.content.ServiceConnection as AndroidServiceConnection
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.codex.dexmirror.projection.ScreenMirrorService
import dev.codex.dexmirror.shizuku.ShizukuMirrorUserService
import rikka.shizuku.Shizuku
import rikka.shizuku.server.UserServiceArgs

class MainActivity : ComponentActivity() {
    private var mirrorService: ScreenMirrorService? = null
    private var bound = false
    private var lastSurface: Surface? = null
    private var shizukuArgs: UserServiceArgs? = null
    private var shizukuService: IShizukuMirrorService? = null
    private var shizukuBinderConnection: AndroidServiceConnection? = null
    private val shizukuStatus = androidx.compose.runtime.mutableStateOf("Checking Shizuku…")
    private val shizukuReady = androidx.compose.runtime.mutableStateOf(false)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            mirrorService = (service as ScreenMirrorService.LocalBinder).service()
            bound = true
            lastSurface?.let { sendSurface(it) }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            mirrorService = null
            bound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initializeShizuku()
        setContent { DexMirrorScreen() }
    }

    private fun initializeShizuku() {
        if (!Shizuku.pingBinder()) {
            shizukuStatus.value = "Shizuku is not running. Install and start Shizuku, or use Normal mode."
            return
        }
        if (Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            shizukuReady.value = true
            shizukuStatus.value = "Shizuku is available"
        } else {
            shizukuStatus.value = "Shizuku is available but permission is not granted"
        }
    }

    private fun requestShizukuPermission() {
        if (Shizuku.pingBinder()) Shizuku.requestPermission(SHIZUKU_REQUEST_CODE)
    }

    private fun startShizukuUserService() {
        if (!shizukuReady.value) return
        val args = UserServiceArgs(ComponentName(this, ShizukuMirrorUserService::class.java))
            .daemon(false)
            .processNameSuffix("mirror")
            .debuggable(BuildConfig.DEBUG)
            .version(1)
        val connection = object : AndroidServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                shizukuService = IShizukuMirrorService.Stub.asInterface(service)
                shizukuStatus.value = "Shizuku UserService connected (UID ${shizukuService?.uid ?: "?"})"
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                shizukuService = null
                shizukuStatus.value = "Shizuku UserService disconnected"
            }
        }
        shizukuArgs = args
        shizukuBinderConnection = connection
        Shizuku.bindUserService(args, connection)
    }

    private fun stopShizukuUserService() {
        val args = shizukuArgs
        val connection = shizukuBinderConnection
        if (args != null && connection != null && Shizuku.pingBinder()) {
            Shizuku.unbindUserService(args, connection, true)
        }
        shizukuArgs = null
        shizukuBinderConnection = null
        shizukuService = null
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        val metrics = DisplayMetrics().also { windowManager.defaultDisplay.getRealMetrics(it) }
        val serviceIntent = Intent(this, ScreenMirrorService::class.java).apply {
            putExtra(ScreenMirrorService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenMirrorService.EXTRA_RESULT_DATA, data)
            putExtra(ScreenMirrorService.EXTRA_WIDTH, metrics.widthPixels)
            putExtra(ScreenMirrorService.EXTRA_HEIGHT, metrics.heightPixels)
            putExtra(ScreenMirrorService.EXTRA_DENSITY, metrics.densityDpi)
        }
        ContextCompat.startForegroundService(this, serviceIntent)
        bindService(serviceIntent, connection, Context.BIND_AUTO_CREATE)
    }

    private fun stopProjection() {
        if (bound) unbindService(connection)
        bound = false
        mirrorService = null
        startService(Intent(this, ScreenMirrorService::class.java).setAction(ScreenMirrorService.ACTION_STOP))
    }

    private fun sendSurface(surface: Surface) {
        lastSurface = surface
        val metrics = resources.displayMetrics
        mirrorService?.setSurface(surface, metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
    }

    @androidx.compose.runtime.Composable
    private fun DexMirrorScreen() {
        var selectedMode by remember { mutableStateOf("Normal") }
        var running by remember { mutableStateOf(false) }
        val context = LocalContext.current
        val projectionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                startProjection(result.resultCode, result.data!!)
                running = true
            }
        }

        DisposableEffect(Unit) {
            val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
                if (requestCode == SHIZUKU_REQUEST_CODE && grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    shizukuReady.value = true
                    shizukuStatus.value = "Shizuku permission granted"
                } else if (requestCode == SHIZUKU_REQUEST_CODE) {
                    shizukuStatus.value = "Shizuku permission was denied"
                }
            }
            Shizuku.addRequestPermissionResultListener(permissionListener)
            onDispose {
                Shizuku.removeRequestPermissionResultListener(permissionListener)
                stopShizukuUserService()
                if (bound) unbindService(connection)
            }
        }

        MaterialTheme {
            Surface(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
                    Text("DeX Mirror", style = MaterialTheme.typography.headlineMedium)
                    Text("View your phone screen in a resizable window", color = Color.Gray)
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selectedMode == "Normal", { selectedMode = "Normal" })
                        Text("Normal")
                        Spacer(Modifier.width(16.dp))
                        RadioButton(selectedMode == "Shizuku", { selectedMode = "Shizuku" })
                        Text("Shizuku")
                    }
                    if (selectedMode == "Shizuku") {
                        Text(shizukuStatus.value, color = Color.Gray)
                        if (!shizukuReady.value && Shizuku.pingBinder()) {
                            OutlinedButton(onClick = ::requestShizukuPermission) { Text("Grant Shizuku permission") }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Permission status", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            Text("MediaProjection: ${if (running) "active" else "not started"}")
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            enabled = !running && (selectedMode == "Normal" || shizukuReady.value),
                            onClick = {
                                if (selectedMode == "Normal") {
                                    val manager = context.getSystemService(MediaProjectionManager::class.java)
                                    projectionLauncher.launch(manager.createScreenCaptureIntent())
                                } else {
                                    startShizukuUserService()
                                    running = true
                                }
                            }
                        ) { Text("Start") }
                        OutlinedButton(enabled = running, onClick = {
                            if (selectedMode == "Normal") stopProjection() else stopShizukuUserService()
                            running = false
                        }) { Text("Stop") }
                    }
                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(12.dp))
                    Text("Mirror preview", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f).background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!running) Text("Start a mode to begin mirroring", color = Color.White)
                        else if (selectedMode == "Shizuku") Text("Shizuku service connected. Video capture is the next Shizuku stage.", color = Color.White)
                        else {
                            val configuration = LocalConfiguration.current
                            val aspectRatio = configuration.screenWidthDp.toFloat() /
                                configuration.screenHeightDp.coerceAtLeast(1).toFloat()
                            BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                val widthByHeight = maxHeight * aspectRatio
                                val previewWidth = if (widthByHeight <= maxWidth) widthByHeight else maxWidth
                                MirrorSurface(
                                    modifier = Modifier.width(previewWidth).height(previewWidth / aspectRatio)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun MirrorSurface(modifier: Modifier) {
        AndroidViewTexture(
            modifier = modifier,
            onSurface = { surface, width, height ->
                lastSurface = surface
                val metrics = resources.displayMetrics
                mirrorService?.setSurface(surface, width, height, metrics.densityDpi)
            }
        )
    }
}

@androidx.compose.runtime.Composable
private fun AndroidViewTexture(
    modifier: Modifier,
    onSurface: (Surface, Int, Int) -> Unit
) {
    androidx.compose.ui.viewinterop.AndroidView(
        modifier = modifier,
        factory = { context ->
            TextureView(context).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        onSurface(Surface(texture), width, height)
                    }
                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                        onSurface(Surface(texture), width, height)
                    }
                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean = true
                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                }
            }
        }
    )
}

