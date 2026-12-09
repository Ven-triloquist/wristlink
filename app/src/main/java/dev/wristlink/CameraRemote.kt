package dev.wristlink

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.lang.ref.WeakReference

/**
 * Camera remote: the watch shows its camera screen (06 02 00) and its shutter button (07 01 06)
 * takes a photo with the phone. Photos go to Pictures/WristLink.
 */
@SuppressLint("StaticFieldLeak")
object CameraRemote {
    private var open = WeakReference<CameraActivity>(null)
    private const val CHANNEL = "camera"
    private const val NOTIFICATION_ID = 41

    internal fun attach(a: CameraActivity?) { open = WeakReference(a) }

    fun onShutter(ctx: Context) {
        val a = open.get()
        if (a != null) a.takePhoto() else {
            WatchLink.log("Watch: camera shutter, but the camera remote isn't open on the phone")
            offer(ctx)
        }
    }

    fun onWatchOpened(ctx: Context) {
        WatchLink.log("Watch: camera remote opened")
        if (open.get() == null) offer(ctx)
    }

    fun onWatchClosed() {
        WatchLink.log("Watch: camera remote closed")
        open.get()?.finish()
    }

    fun intent(ctx: Context) = Intent(ctx, CameraActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Android doesn't let an app open a screen from the background, so the watch gets a tap-to-open notification. */
    private fun offer(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.camera_remote), NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(ctx, 3, intent(ctx), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(NOTIFICATION_ID, Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_watch)
            .setContentTitle(ctx.getString(R.string.camera_remote))
            .setContentText(ctx.getString(R.string.camera_remote_tap))
            .setContentIntent(pi).setAutoCancel(true).build())
    }

    internal fun clearOffer(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
}

class CameraActivity : ComponentActivity() {
    private var capture: ImageCapture? = null
    private var status by mutableStateOf("")
    private var allowed by mutableStateOf(false)

    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        if (!ok) status = getString(R.string.camera_no_permission)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CameraRemote.attach(this)
        CameraRemote.clearOffer(this)
        WatchLink.cameraOnWatch(true)
        allowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (!allowed) ask.launch(Manifest.permission.CAMERA)
        setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    if (allowed) AndroidView(factory = { ctx -> PreviewView(ctx).also { bind(it) } }, modifier = Modifier.fillMaxSize())
                    Column(Modifier.align(Alignment.BottomCenter).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(status.ifEmpty { stringResource(R.string.camera_remote_hint) }, color = Color.White)
                        Button(onClick = { takePhoto() }, shape = CircleShape, modifier = Modifier.padding(top = 16.dp).size(76.dp)) {}
                        TextButton(onClick = { finish() }) { Text(stringResource(R.string.close), color = Color.White) }
                    }
                }
            }
        }
    }

    private fun bind(view: PreviewView) {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            val ic = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, ic)
                capture = ic
            } catch (e: Exception) {
                status = getString(R.string.camera_failed)
                WatchLink.log("Camera remote: couldn’t start the camera (${e.javaClass.simpleName})")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    fun takePhoto() {
        val ic = capture ?: return
        val name = "WristLink_" + System.currentTimeMillis()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/WristLink")
        }
        val out = ImageCapture.OutputFileOptions.Builder(contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values).build()
        ic.takePicture(out, ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                status = getString(R.string.camera_saved)
                WatchLink.log("Camera remote: photo saved")
            }
            override fun onError(e: ImageCaptureException) {
                status = getString(R.string.camera_failed)
                WatchLink.log("Camera remote: photo failed (${e.imageCaptureError})")
            }
        })
    }

    override fun onDestroy() {
        CameraRemote.attach(null)
        WatchLink.cameraOnWatch(false)
        super.onDestroy()
    }
}
