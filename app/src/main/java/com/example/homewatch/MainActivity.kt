package com.example.homewatch

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                HomeWatchScreen()
            }
        }
    }
}

@Composable
private fun HomeWatchScreen() {
    val context = LocalContext.current
    var cameraActive by remember { mutableStateOf(false) }
    var permissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDenied by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
        permissionDenied = !granted
        cameraActive = granted
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Home Watch", style = MaterialTheme.typography.headlineLarge)
            Text(
                "Visible camera preview",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "The camera starts only after you tap Start camera. Android normally " +
                    "remembers your camera permission, so you do not need to grant it " +
                    "every time unless you revoke it or reinstall the app."
            )

            if (cameraActive) {
                key(useFrontCamera) {
                    CameraPreview(
                        useFrontCamera = useFrontCamera,
                        modifier = Modifier.fillMaxWidth().height(300.dp)
                    )
                }
                Text(
                    "CAMERA ON — preview is visible on this phone.",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleSmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = { useFrontCamera = !useFrontCamera },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (useFrontCamera) "Use back camera" else "Use front camera")
                    }
                    Button(
                        onClick = { cameraActive = false },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Stop camera")
                    }
                }
            } else {
                Text("Camera is OFF.")
                Button(
                    onClick = {
                        permissionDenied = false
                        if (permissionGranted ||
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                        ) {
                            permissionGranted = true
                            cameraActive = true
                        } else {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (permissionGranted) "Start camera" else "Allow camera & start")
                }
                if (permissionDenied) {
                    Text(
                        "Camera permission was not granted. Allow it in Android Settings " +
                            "if you want to use the preview.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Text(
                "Privacy: this version shows the camera preview on this phone only. " +
                    "It does not record, stream to another phone, or run the camera secretly."
            )
            Text(
                "Remote pairing and live viewing are not included yet.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun CameraPreview(
    useFrontCamera: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }

    DisposableEffect(lifecycleOwner, useFrontCamera) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            val selector = if (useFrontCamera) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }
            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview)
            } catch (_: Exception) {
                cameraProvider.unbindAll()
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            cameraProviderFuture.addListener({
                cameraProviderFuture.get().unbindAll()
            }, ContextCompat.getMainExecutor(context))
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { previewView }
    )
}
