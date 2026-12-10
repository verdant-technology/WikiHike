package app.margin

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import app.margin.ui.DiagnosticsScreen
import app.margin.ui.MainScreen
import app.margin.ui.MarginTheme
import app.margin.ui.PermissionScreen
import app.margin.ui.SettingsScreen
import app.margin.ui.VaultPickerScreen

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var hasAccess by mutableStateOf(false)

    enum class Screen { MAIN, SETTINGS, DIAGNOSTICS }
    private var screen by mutableStateOf(Screen.MAIN)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hasAccess = checkAccess()
        setContent {
            MarginTheme {
                val vault by vm.vault.collectAsState()
                when {
                    !hasAccess -> PermissionScreen(onGrant = ::requestAccess)
                    vault == null -> VaultPickerScreen(onPick = { vm.openVault(it) })
                    screen == Screen.SETTINGS -> {
                        BackHandler { screen = Screen.MAIN }
                        SettingsScreen(vm, onBack = { screen = Screen.MAIN }, onDiagnostics = { screen = Screen.DIAGNOSTICS })
                    }
                    screen == Screen.DIAGNOSTICS -> {
                        BackHandler { screen = Screen.SETTINGS }
                        DiagnosticsScreen(onBack = { screen = Screen.SETTINGS })
                    }
                    else -> MainScreen(vm, onSettings = { screen = Screen.SETTINGS })
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasAccess = checkAccess()
        vm.checkExternal()
    }

    override fun onPause() {
        // Autosave when leaving the app.
        vm.saveNow()
        super.onPause()
    }

    private fun checkAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            val i = Intent(AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            runCatching { startActivity(i) }.onFailure { startActivity(Intent(AndroidSettings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        } else {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        hasAccess = checkAccess()
    }
}
