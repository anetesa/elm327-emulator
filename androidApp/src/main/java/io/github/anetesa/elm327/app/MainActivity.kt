package io.github.anetesa.elm327.app

import android.Manifest
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope

/** Keeps the emulator — and the running servers — across configuration changes. */
class EmulatorHolder(application: Application) : AndroidViewModel(application) {
    val emulator = Emulator(AndroidPlatform(application), viewModelScope)

    override fun onCleared() = emulator.stop()
}

class MainActivity : ComponentActivity() {
    private val emulator by lazy { ViewModelProvider(this)[EmulatorHolder::class.java].emulator }

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        emulator.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A test bench: the screen stays on while the emulator is open
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE))
        }
        setContent { EmulatorApp(emulator) }
    }

    override fun onResume() {
        super.onResume()
        emulator.refresh()
    }
}
