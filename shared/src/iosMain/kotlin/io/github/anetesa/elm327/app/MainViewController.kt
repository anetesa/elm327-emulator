package io.github.anetesa.elm327.app

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.MainScope
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController

/** The app's only screen, for the SwiftUI entry point in iosApp. */
fun MainViewController(): UIViewController {
    // A test bench: the screen stays on while the emulator is open, and BLE advertising stops in the background
    UIApplication.sharedApplication.idleTimerDisabled = true
    val emulator = Emulator(IosPlatform(), MainScope())
    return ComposeUIViewController { EmulatorApp(emulator) }
}
