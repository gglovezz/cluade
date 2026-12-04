package com.silentcall.p0

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.silentcall.p0.service.CallTestService
import com.silentcall.p0.ui.HomeScreen
import com.silentcall.p0.ui.LiveScreen
import com.silentcall.p0.ui.PermissionScreen
import com.silentcall.p0.ui.ResultScreen
import com.silentcall.p0.ui.theme.SilentCallTheme
import com.silentcall.p0.util.Files

class MainActivity : ComponentActivity() {

    private val corePermissions = arrayOf(
        Manifest.permission.CALL_PHONE,
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.READ_PHONE_STATE
    )

    private fun hasCorePermissions(): Boolean = corePermissions.all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun startSession(number: String, source: String, stream: Int, autoSpeaker: Boolean) {
        val intent = Intent(this, CallTestService::class.java).apply {
            action = CallTestService.ACTION_START
            putExtra(CallTestService.EXTRA_NUMBER, number)
            putExtra(CallTestService.EXTRA_SOURCE, source)
            putExtra(CallTestService.EXTRA_STREAM, stream)
            putExtra(CallTestService.EXTRA_AUTO_SPEAKER, autoSpeaker)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SilentCallTheme {
                var number by rememberSaveable { mutableStateOf("") }
                var source by rememberSaveable { mutableStateOf("VOICE_RECOGNITION") }
                var stream by rememberSaveable { mutableStateOf(0) }
                var autoSpeaker by rememberSaveable { mutableStateOf(true) }
                var permissionTick by remember { mutableStateOf(0) }
                var resumeTick by remember { mutableStateOf(0) }
                var recordings by remember { mutableStateOf(Files.listRecordings(this)) }
                var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(this)) }

                val state by AppState.state.collectAsStateWithLifecycle()
                val granted = remember(permissionTick, resumeTick) { hasCorePermissions() }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    permissionTick++
                }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            resumeTick++
                            overlayGranted = Settings.canDrawOverlays(this@MainActivity)
                            recordings = Files.listRecordings(this@MainActivity)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                LaunchedEffect(state.finished) {
                    if (!state.active) {
                        recordings = Files.listRecordings(this@MainActivity)
                    }
                }

                val requestOverlay = {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                }

                when {
                    !granted -> PermissionScreen(
                        callGranted = ContextCompat.checkSelfPermission(
                            this, Manifest.permission.CALL_PHONE
                        ) == PackageManager.PERMISSION_GRANTED,
                        micGranted = ContextCompat.checkSelfPermission(
                            this, Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED,
                        phoneStateGranted = ContextCompat.checkSelfPermission(
                            this, Manifest.permission.READ_PHONE_STATE
                        ) == PackageManager.PERMISSION_GRANTED,
                        overlayGranted = overlayGranted,
                        onRequest = {
                            val perms = corePermissions.toMutableList()
                            if (Build.VERSION.SDK_INT >= 33) {
                                perms.add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            permissionLauncher.launch(perms.toTypedArray())
                        },
                        onRequestOverlay = requestOverlay
                    )

                    state.active -> LiveScreen(
                        state = state,
                        onSpeaker = {
                            startService(
                                Intent(this, CallTestService::class.java)
                                    .setAction(CallTestService.ACTION_SPEAKER_CONFIRMED)
                            )
                        },
                        onNext = {
                            startService(
                                Intent(this, CallTestService::class.java)
                                    .setAction(CallTestService.ACTION_NEXT)
                            )
                        },
                        onStop = {
                            startService(
                                Intent(this, CallTestService::class.java)
                                    .setAction(CallTestService.ACTION_STOP)
                            )
                        }
                    )

                    state.finished -> ResultScreen(
                        state = state,
                        onDone = { AppState.reset() },
                        onShare = { file, mime -> Files.share(this, file, mime) }
                    )

                    else -> HomeScreen(
                        number = number,
                        onNumberChange = { number = it },
                        source = source,
                        onSourceChange = { source = it },
                        stream = stream,
                        onStreamChange = { stream = it },
                        autoSpeaker = autoSpeaker,
                        onAutoSpeakerChange = { autoSpeaker = it },
                        overlayGranted = overlayGranted,
                        onRequestOverlay = requestOverlay,
                        onStart = {
                            if (number.count { it.isDigit() } >= 3) {
                                startSession(number, source, stream, autoSpeaker)
                            } else {
                                Toast.makeText(this, "请输入有效号码", Toast.LENGTH_SHORT).show()
                            }
                        },
                        recordings = recordings,
                        onShare = { Files.share(this, it, "audio/wav") }
                    )
                }
            }
        }
    }
}
