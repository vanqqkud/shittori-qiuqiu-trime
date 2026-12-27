// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ime.symbol

// The existing symbol menu has a mixture of Chinese and ASCII punctuation.
// Preserve every nonempty entry, prioritizing the requested language's tab.
internal fun quickPunctuationItems(category: List<String>, legacy: List<String>): List<String> =
    (category + legacy).filter { it.isNotEmpty() }.distinct()
