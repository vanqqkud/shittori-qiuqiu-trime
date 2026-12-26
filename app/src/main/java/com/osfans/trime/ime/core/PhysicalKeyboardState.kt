/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

internal data class KeyboardDevice(
    val virtual: Boolean,
    val alphabetic: Boolean,
    val keyboardSource: Boolean,
    val external: Boolean,
)

/** Pure device-presence transition state; shared by hardware and configuration events. */
internal class PhysicalKeyboardState {
    private var lastConnected: Boolean? = null

    /** Return a presence transition, or null for duplicate/irrelevant callbacks. */
    fun update(devices: List<KeyboardDevice>, internalKeyboardHidden: Boolean): Boolean? {
        val connected = devices.any {
            !it.virtual && it.alphabetic && it.keyboardSource &&
                (it.external || !internalKeyboardHidden)
        }
        if (connected == lastConnected) return null
        lastConnected = connected
        return connected
    }
}

/** Preserve the established touch/typing behavior: attaching is not typing. */
internal enum class PhysicalKeyboardEvent {
    CONNECTED,
    DISCONNECTED,
    TYPING,
}

internal fun virtualKeyboardAfterPhysicalEvent(
    currentlyVirtual: Boolean,
    event: PhysicalKeyboardEvent,
): Boolean = when (event) {
    PhysicalKeyboardEvent.CONNECTED -> currentlyVirtual
    PhysicalKeyboardEvent.DISCONNECTED -> true
    PhysicalKeyboardEvent.TYPING -> false
}
