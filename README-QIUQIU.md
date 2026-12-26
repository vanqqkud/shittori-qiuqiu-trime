# Shittori 雾凇 · 手机平板 · 球球 v1.0.3

Independent experimental ARM64 debug build of Trime 3.3.12, based on upstream commit `e09ac7114fa067904ed358e82d499516cb423ff4`. GPL-3.0-or-later; see the upstream license.

In the input-device-dependent candidate mode, listen to generic Android input device changes and refresh soft keyboard state when the last physical typing keyboard disconnects. Connection alone preserves the touch keyboard; physical typing hides it. No additional Android permissions; no user dictionary or personalized configuration is included. Ten pure Kotlin regression cases are run in CI. The physical keyboard and magnetic dock behavior still requires testing on actual devices.

This branch builds a separate test application (`com.osfans.trime.qiuqiu`) rather than replacing the official Trime installation. The CI debug key is for testing only, not a long-term release signing key.
