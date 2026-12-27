/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

/** A remembered keyboard layout belongs to the schema that originally selected it. */
internal class KeyboardLayoutMemory {
    private var attachedSchemaId = ""
    private var lockedSchemaId = ""
    private var lockedLayoutId = ""

    fun onAttached(schemaId: String, layoutId: String, locked: Boolean) {
        attachedSchemaId = schemaId
        if (locked && isCompatible(schemaId, layoutId)) {
            lockedSchemaId = schemaId
            lockedLayoutId = layoutId
        }
    }

    fun lastLockFor(schemaId: String): String =
        lockedLayoutId.takeIf {
            lockedSchemaId == schemaId && isCompatible(schemaId, it)
        }.orEmpty()

    fun normalEditorLayout(
        schemaId: String,
        currentLayoutId: String,
        currentLocked: Boolean,
        defaultLayoutId: String,
    ): String {
        if (schemaId != attachedSchemaId) return defaultLayoutId
        if (currentLocked && isCompatible(schemaId, currentLayoutId)) return currentLayoutId
        return lastLockFor(schemaId).ifEmpty { defaultLayoutId }
    }

    companion object {
        // The legacy Shittori T9 layout sends ordinary digits. The dual schema
        // reserves those digits for numbers/candidate selection, not T9 spelling.
        private fun isCompatible(schemaId: String, layoutId: String): Boolean =
            !isQiuqiuDualSchema(schemaId) || layoutId != "shittori_t9"
    }
}

// Keep the earlier ID compatible for users who have not yet migrated their schema.
internal const val QIUQIU_DUAL_SCHEMA = "rime_qiuqiu"
internal const val QIUQIU_LEGACY_DUAL_SCHEMA = "shittori_pad_dual"

private fun isQiuqiuDualSchema(schemaId: String): Boolean =
    schemaId == QIUQIU_DUAL_SCHEMA || schemaId == QIUQIU_LEGACY_DUAL_SCHEMA

/**
 * Recover intent from the original touch action, not from the digit keysym.
 * Real number keys, long-press digit commits, physical keys and other schemas
 * must never be changed by this compatibility path.
 */
internal fun legacyT9Digit(token: String?, rawDigit: Int?): Int? {
    if (rawDigit == null || rawDigit !in 2..9 || token != "T9_$rawDigit") return null
    return rawDigit
}

internal fun dualT9FunctionDigit(schemaId: String, legacyDigit: Int?): Int? =
    if (isQiuqiuDualSchema(schemaId) && legacyDigit != null && legacyDigit in 2..9) legacyDigit else null
