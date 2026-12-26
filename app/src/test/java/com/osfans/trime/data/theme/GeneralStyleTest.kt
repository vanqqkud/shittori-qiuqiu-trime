// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.data.theme

import com.osfans.trime.data.theme.model.GeneralStyle
import com.osfans.trime.util.yaml.Yaml
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

// The 3.3.12 theme decoder now consumes YAML nodes directly, and autoCaps
// is Boolean. Exercise these same style-model expectations without JNI.
class GeneralStyleTest :
    StringSpec({
        "correct style loads the configured values" {
            val generalStyle = GeneralStyle.decode(
                Yaml.parseToYamlNode(
                    """
                    auto_caps: false
                    candidate_font: [han.ttf]
                    """.trimIndent(),
                ),
            )
            generalStyle.autoCaps shouldBe false
            generalStyle.candidateFont shouldBe listOf("han.ttf")
        }

        "missing and invalid style values fall back to defaults" {
            val generalStyle = GeneralStyle.decode(
                Yaml.parseToYamlNode(
                    """
                    auto_caps:
                    candidate_font:
                    comment_position: aaaa
                    enter_labels:
                    """.trimIndent(),
                ),
            )
            generalStyle.autoCaps shouldBe false
            generalStyle.candidateBorder shouldBe 0
            generalStyle.candidateFont shouldBe emptyList()
            generalStyle.commentPosition shouldBe GeneralStyle.CommentPosition.RIGHT
            generalStyle.enterLabel.go shouldBe "go"
        }
    })
