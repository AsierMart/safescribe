package com.safescribe.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.safescribe.app.ui.SafeScribeRootScreen
import com.safescribe.app.ui.SafeScribeViewModel
import com.safescribe.app.ui.theme.SafeScribeTheme

class MainActivity : ComponentActivity() {

    private val viewModel: SafeScribeViewModel by viewModels()

    private var pendingActionAfterMicPermission: (() -> Unit)? = null
    private var topSafeInsetPx by mutableStateOf(0)
    private var bottomSafeInsetPx by mutableStateOf(0)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission()
        if (micGranted) {
            pendingActionAfterMicPermission?.invoke()
        } else {
            viewModel.showBanner(getString(R.string.error_mic_permission_required))
        }
        pendingActionAfterMicPermission = null
    }

    private val importAudioLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importExternalAudio(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Full Android 15/16 Edge-to-Edge with explicit WindowInsetsCompat systemBars + displayCutout
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { _, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topSafeInsetPx = safe.top
            bottomSafeInsetPx = safe.bottom
            insets
        }

        handleIncomingAudioShare(intent)

        setContent {
            SafeScribeTheme {
                SafeScribeRootScreen(
                    viewModel = viewModel,
                    activity = this,
                    topSafeInsetPx = topSafeInsetPx,
                    bottomSafeInsetPx = bottomSafeInsetPx,
                    onEnsureMicPermission = { onGranted -> ensureMicPermission(onGranted) },
                    onPickExternalAudio = {
                        importAudioLauncher.launch(arrayOf("audio/*"))
                    },
                    onShareIntent = { shareIntent ->
                        startActivity(
                            Intent.createChooser(shareIntent, getString(R.string.share_chooser_title))
                        )
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingAudioShare(intent)
    }

    private fun handleIncomingAudioShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        if (intent.type?.startsWith("audio/") != true) return
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (uri != null) {
            viewModel.importExternalAudio(uri)
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun ensureMicPermission(onGranted: () -> Unit) {
        if (hasMicPermission()) {
            onGranted()
            return
        }
        pendingActionAfterMicPermission = onGranted
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionLauncher.launch(perms.toTypedArray())
    }
}
