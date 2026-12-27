# 球球同文 v1.0.7

Independent experimental ARM64 debug build of Trime 3.3.12, based on upstream commit `e09ac7114fa067904ed358e82d499516cb423ff4`. GPL-3.0-or-later; see the upstream license.

In the input-device-dependent candidate mode, listen to generic Android input device changes and refresh soft keyboard state when the last physical typing keyboard disconnects. Connection alone preserves the touch keyboard; physical typing hides it. No additional Android permissions; no user dictionary or personalized configuration is included. Ten pure Kotlin regression cases are run in CI. The physical keyboard and magnetic dock behavior still requires testing on actual devices.

This branch builds a separate test application (`com.osfans.trime.qiuqiu`) rather than replacing the official Trime installation. The CI debug key is for testing only, not a long-term release signing key.

v1.0.5 is based on the user-accepted v1.0.4 layout and physical-keyboard behavior. It uses an optimized native debug build, removes per-key verbose payload logging, and offers a quick Chinese/English punctuation command using the existing scrollable liquid keyboard. Private themes, schemas, dictionaries and user data are not included. All existing regression suites and the new punctuation tests must pass before a build is delivered. Real hardware and typing latency still require device validation.

v1.0.6 preserves v1.0.5 behavior and changes the IME label to 球球同文_手机平板. The private dual schema now uses rime_qiuqiu; its previous shittori_pad_dual ID remains supported by the compatibility guard during migration. The public branch contains no user schema, theme, dictionaries or personalized configuration.

v1.0.7 serializes schema selection, deployment and write-back to external storage. The deployment channel and status icons use the Qiuqiu identity. A host build of the pinned Rime and Lua sources supports local offline deployment tests. No personal configuration is processed by the workflow.
