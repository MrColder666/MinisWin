package android.hardware.input

import android.view.InputDevice

/**
 * `android.hardware.input.InputManager`: which keyboards/pointers Windows has. The AWT
 * side does not enumerate them per device, so the shim reports one generic keyboard
 * and mouse — enough for upstream's "is there a physical keyboard?" checks to say yes,
 * which is correct on a desktop.
 */
open class InputManager {

    interface InputDeviceListener {
        fun onInputDeviceAdded(deviceId: Int) {}
        fun onInputDeviceRemoved(deviceId: Int) {}
        fun onInputDeviceChanged(deviceId: Int) {}
    }

    open fun getInputDeviceIds(): IntArray = InputDevice.getDeviceIds()

    open fun getInputDevice(deviceId: Int): InputDevice? = InputDevice.getDevice(deviceId)

    open fun registerInputDeviceListener(listener: InputDeviceListener?, handler: android.os.Handler?) {}

    open fun unregisterInputDeviceListener(listener: InputDeviceListener?) {}
}
