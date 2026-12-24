package com.radiko.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** App 是不是正在屏幕上。Android 由 MainActivity 写；桌面一直当作在。 */
object AppForeground {
    private val _state = MutableStateFlow(true)
    val state: StateFlow<Boolean> = _state

    fun set(value: Boolean) {
        _state.value = value
    }
}
