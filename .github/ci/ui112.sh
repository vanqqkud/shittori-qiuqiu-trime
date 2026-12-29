#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Use the signed artifact and a disposable emulator. No user data or IME setup.
set -euo pipefail
project="$PWD"
dist="$PWD/dist"
app=$(realpath dist/*.apk)
pkg=com.osfans.trime.qiuqiu.v112
bt="$ANDROID_HOME/build-tools/36.0.0"
sdk="$ANDROID_HOME/platforms/android-36/android.jar"
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
mkdir -p "$RUNNER_TEMP/notice-test"
cd "$RUNNER_TEMP/notice-test"
mkdir -p classes dex
cat > AndroidManifest.xml <<'EOF'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.example.qiuqiuprobe">
    <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="36" />
    <application android:label="Notification check" android:testOnly="true" />
    <instrumentation android:name=".NoticeProbe" android:targetPackage="com.osfans.trime.qiuqiu.v112" />
</manifest>
EOF
cat > NoticeProbe.java <<'EOF'
package org.example.qiuqiuprobe;
import android.app.*;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.view.inputmethod.*;

public class NoticeProbe extends Instrumentation {
    boolean allowed;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        allowed = "on".equals(args.getString("state"));
        start();
    }
    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
    }
    private Notification current(NotificationManager manager) {
        for (StatusBarNotification item: manager.getActiveNotifications()) {
            if (item.getId()==2331) return item.getNotification();
        }
        return null;
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            waitForIdleSync();
            Context ctx=getTargetContext();
            String app=ctx.getPackageName();
            String title=ctx.getPackageManager().getApplicationLabel(ctx.getApplicationInfo()).toString();
            check("球球同文v1.1.2".equals(title),"title");
            InputMethodManager input=ctx.getSystemService(InputMethodManager.class);
            boolean found=false;
            for (InputMethodInfo info: input.getInputMethodList()) {
                if (!app.equals(info.getPackageName())) continue;
                check(info.getSubtypeCount()==1,"subtype count");
                int name=info.getSubtypeAt(0).getNameResId();
                check("球球同文v1.1.2".equals(ctx.getString(name)),"subtype title");
                found=true;
            }
            check(found,"IME registration");
            NotificationManager manager=ctx.getSystemService(NotificationManager.class);
            Class<?> type=ctx.getClassLoader().loadClass("com.osfans.trime.util.DeployNotification");
            Object sender=type.getField("INSTANCE").get(null);
            type.getMethod("ensureChannel").invoke(sender);
            check(((Boolean)type.getMethod("enabled",Context.class).invoke(sender,ctx))==allowed,"status");
            type.getMethod("showProgress").invoke(sender);
            SystemClock.sleep(700);
            Notification n=current(manager);
            if (allowed) {
                for (int i=0; i<25 && n==null; i++) { SystemClock.sleep(100); n=current(manager); }
                check(n!=null,"missing progress notification");
                check(title.contentEquals(n.extras.getCharSequence(Notification.EXTRA_TITLE)),"notification title");
                check(n.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE),"progress");
                check("ic_qiuqiu_notification".equals(ctx.getResources().getResourceEntryName(n.getSmallIcon().getResId())),"small icon");
                check(n.getLargeIcon()!=null,"large icon");
                check(title.contentEquals(manager.getNotificationChannel(n.getChannelId()).getName()),"channel name");
                android.util.Log.i("NoticeProbe","progress verified");
                SystemClock.sleep(5500);
                type.getMethod("showSuccess").invoke(sender);
                SystemClock.sleep(600);
                Notification success=current(manager);
                check(success!=null && !success.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE),"success");
                check(title.contentEquals(success.extras.getCharSequence(Notification.EXTRA_TITLE)),"success title");
                check(success.getSmallIcon().getResId()==n.getSmallIcon().getResId(),"success icon");
                check(success.getLargeIcon()!=null,"success large icon");
            } else {
                check(n==null,"notifications blocked");
                type.getMethod("showSuccess").invoke(sender);
                SystemClock.sleep(300);
                check(current(manager)==null,"completion when blocked");
            }
            type.getMethod("cancel").invoke(sender);
            result.putString("check",allowed ? "PASS-ON" : "PASS-OFF");
            finish(Activity.RESULT_OK,result);
        } catch(Throwable e) {
            result.putString("failure",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
EOF
"$bt/aapt2" link -I "$sdk" --manifest AndroidManifest.xml -o base.apk
javac -encoding UTF-8 -source 11 -target 11 -classpath "$sdk" -d classes NoticeProbe.java
jar cf probe.jar -C classes .
"$bt/d8" --min-api 29 --lib "$sdk" --output dex probe.jar
(cd dex && zip -q ../base.apk classes.dex)
"$bt/zipalign" -f 4 base.apk fixture.apk
# The test APK uses the default Android debug identity of this ephemeral CI runner.
"$bt/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-key-alias androiddebugkey --ks-pass pass:android fixture.apk
echo no | avdmanager create avd -n notices -k "system-images;android-35;google_apis;x86_64" --force
emulator -avd notices -no-window -gpu swiftshader_indirect -no-snapshot -noaudio -no-boot-anim -no-metrics >emulator.log 2>&1 &
pid=$!
trap 'adb logcat -d -s NoticeProbe AndroidRuntime | tail -45 || true; tail -10 "$RUNNER_TEMP/notice-test/emulator.log" || true; kill "$pid" || true' EXIT
timeout 150 adb wait-for-device
for i in $(seq 1 110); do
    if adb shell getprop sys.boot_completed | grep -q 1; then break; fi
    sleep 2
done
adb shell getprop sys.boot_completed | grep -q 1
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell getprop ro.product.cpu.abilist
adb install --no-incremental "$app"
adb install -t --no-incremental fixture.apk
sleep 2
probe=org.example.qiuqiuprobe/.NoticeProbe
adb shell am instrument -w -e state off "$probe" | tee off.txt
grep -F 'PASS-OFF' off.txt
adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
adb logcat -c
adb shell am instrument -w -e state on "$probe" >on.txt &
testpid=$!
for i in $(seq 1 30); do
    if adb logcat -d -s NoticeProbe | grep -F 'progress verified'; then
        adb shell cmd statusbar expand-notifications
        sleep 1
        adb exec-out screencap -p > "$dist/notification-preview.png"
        break
    fi
    if ! kill -0 "$testpid" 2>/dev/null; then break; fi
    sleep 0.4
done
wait "$testpid"
cat on.txt
grep -F 'PASS-ON' on.txt
cat off.txt on.txt > "$dist/notification-probe.txt"

adb shell cmd statusbar collapse
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
sleep 2
adb shell wm size 1080x2400
adb shell wm density 375
sleep 3
cd "$project"
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
# Build a disposable folder with the project's standard open-source fallback theme only.
mkdir -p data
unzip -p dist/manual.apk assets/shared/trime.yaml | sed -E 's/^name: .*/name: Rime_QiuQiu/' > data/Rime_QiuQiu.trime.yaml
printf '{}' > data/qq11.json
adb shell mkdir -p /sdcard/RimeQQ
adb push data/. /sdcard/RimeQQ/
ime="$pkg/com.osfans.trime.ime.core.TrimeInputMethodService"
adb shell ime enable "$ime"
adb shell ime set "$ime"
adb shell am start -n "$pkg/com.osfans.trime.MainLauncherAlias"
sleep 4
python3 .github/ci/ui112.py
