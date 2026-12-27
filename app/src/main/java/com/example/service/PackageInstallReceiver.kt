package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface InstallSessionState {
    data object Idle : InstallSessionState
    data class Preparing(val packageLabel: String, val progressFraction: Float) : InstallSessionState
    data class WaitingUserConfirmation(val packageLabel: String, val sessionId: Int) : InstallSessionState
    data class Succeeded(val packageLabel: String, val sessionId: Int) : InstallSessionState
    data class Failed(val packageLabel: String, val statusCode: Int, val message: String) : InstallSessionState
    data class Cancelled(val packageLabel: String) : InstallSessionState
}

/**
 * Non-exported BroadcastReceiver receiving PackageInstaller session status callbacks.
 * Keeps state strictly in memory via StateFlow; never runs background polling or services.
 * Automatically forwards STATUS_PENDING_USER_ACTION to the Android system installer UI
 * (no silent installation).
 */
class PackageInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val expectedAction = actionFor(context)
        if (intent.action != expectedAction && intent.action != ACTION_INSTALL_STATUS_LEGACY) return
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val label = intent.getStringExtra(EXTRA_PACKAGE_LABEL).orEmpty()
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                _state.value = InstallSessionState.WaitingUserConfirmation(label, sessionId)
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }.onFailure { err ->
                        _state.value = InstallSessionState.Failed(
                            packageLabel = label,
                            statusCode = PackageInstaller.STATUS_FAILURE,
                            message = err.localizedMessage ?: "Unable to launch system installer"
                        )
                        onSessionFinished?.invoke(sessionId)
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                _state.value = InstallSessionState.Succeeded(label, sessionId)
                onSessionFinished?.invoke(sessionId)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                _state.value = InstallSessionState.Cancelled(label)
                onSessionFinished?.invoke(sessionId)
            }
            else -> {
                _state.value = InstallSessionState.Failed(
                    packageLabel = label,
                    statusCode = status,
                    message = message.ifBlank { statusFallbackMessage(status) }
                )
                onSessionFinished?.invoke(sessionId)
            }
        }
    }

    private fun statusFallbackMessage(status: Int): String = when (status) {
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Installation blocked by system policy"
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "Package conflicts with an existing installation"
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Package is incompatible with this device"
        PackageInstaller.STATUS_FAILURE_INVALID -> "Package archive is invalid or corrupted"
        PackageInstaller.STATUS_FAILURE_STORAGE -> "Insufficient storage space to install"
        else -> "Package installation failed (code $status)"
    }

    companion object {
        private const val ACTION_INSTALL_STATUS_LEGACY = "com.example.action.PACKAGE_INSTALL_STATUS"
        const val EXTRA_PACKAGE_LABEL = "extra_package_label"

        fun actionFor(context: Context): String = "${context.packageName}.action.PACKAGE_INSTALL_STATUS"

        private val _state = MutableStateFlow<InstallSessionState>(InstallSessionState.Idle)
        val state: StateFlow<InstallSessionState> = _state.asStateFlow()

        @Volatile
        var onSessionFinished: ((Int) -> Unit)? = null

        fun updateState(next: InstallSessionState) {
            _state.value = next
        }

        fun resetToIdle() {
            _state.value = InstallSessionState.Idle
        }
    }
}
