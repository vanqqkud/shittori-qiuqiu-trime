#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Compile the actual activation controller and backup writer into a resource-only
# IME fixture. No engine, production package, signing key or dictionary on this AVD.
set -euo pipefail
src="$PWD/app/src/main/java/com/osfans/trime"
bt="$ANDROID_HOME/build-tools/36.0.0"
sdk="$ANDROID_HOME/platforms/android-36/android.jar"
mkdir -p "$RUNNER_TEMP/firstopen"
cd "$RUNNER_TEMP/firstopen"
mkdir -p res/xml classes dex
cat >AndroidManifest.xml <<'EOF'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.example.qiuqiufixture">
  <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="36"/>
  <application android:label="QQ-Activation-Test">
    <activity android:name=".Start" android:theme="@android:style/Theme.Translucent.NoTitleBar" android:exported="true"/>
    <service android:name=".Keyboard" android:label="QQ-Activation-Test" android:exported="true" android:permission="android.permission.BIND_INPUT_METHOD">
      <intent-filter><action android:name="android.view.InputMethod"/></intent-filter>
      <meta-data android:name="android.view.im" android:resource="@xml/method"/>
    </service>
  </application>
</manifest>
EOF
echo '<input-method xmlns:android="http://schemas.android.com/apk/res/android" />' >res/xml/method.xml
cat > Keyboard.java <<'EOF'
package org.example.qiuqiufixture;
public class Keyboard extends android.inputmethodservice.InputMethodService {}
EOF
cat > Start.java <<'EOF'
package org.example.qiuqiufixture;
import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import com.osfans.trime.ui.setup.Activation;
import com.osfans.trime.data.sync.DownloadBackup;
import java.io.*;
import java.nio.file.Files;
public class Start extends Activity {
    private Activation flow;
    public void onCreate(Bundle b) {
        super.onCreate(b);
        flow = new Activation(this, b);
        new Thread(() -> {
            try {
                File home = new File(getExternalFilesDir(null), "RimeQQ");
                File target = new File(home, "sync/avd-01/rime_ice.userdb.txt");
                target.getParentFile().mkdirs();
                Files.write(new File(home, "installation.yaml").toPath(), "installation_id: avd-01".getBytes());
                for (String s : new String[]{"first", "short", "ok"}) {
                    Files.write(target.toPath(), s.getBytes());
                    DownloadBackup.write(this, home);
                    Log.i("QQFixture", "snapshot " + s + " " + getSharedPreferences("integrated", 0).getString(DownloadBackup.STATUS, "unknown"));
                }
            } catch (Exception e) { Log.e("QQFixture","backup failed", e); }
        }).start();
    }
    public void onResume() { super.onResume(); flow.resume(); }
    public void onWindowFocusChanged(boolean focus) { super.onWindowFocusChanged(focus); if(focus && flow != null) flow.wake(); }
    public void onPause() { flow.pause(); super.onPause(); }
    public void onSaveInstanceState(Bundle b) { flow.save(b); super.onSaveInstanceState(b); }
    public void finish() { Log.i("QQFixture","done=" + Activation.configured(this)); super.finish(); }
}
EOF
"$bt/aapt2" compile --dir res -o res.zip
"$bt/aapt2" link -I "$sdk" --manifest AndroidManifest.xml -o base.apk res.zip
javac -source 11 -target 11 -classpath "$sdk" -d classes Start.java Keyboard.java "$src/ui/setup/Activation.java" "$src/data/sync/DownloadBackup.java"
jar cf fixture.jar -C classes .
"$bt/d8" --min-api 29 --lib "$sdk" --output dex fixture.jar
(cd dex && zip -q ../base.apk classes.dex)
"$bt/zipalign" -f 4 base.apk test.apk
# Ephemeral emulator-only identity.
keytool -genkeypair -keystore avd.p12 -storepass android -keypass android -alias avd -keyalg RSA -validity 2 -dname CN=Test
"$bt/apksigner" sign --ks avd.p12 --ks-pass pass:android test.apk
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
echo no | avdmanager create avd -n clean -k "system-images;android-35;google_apis;x86_64" --force
emulator -avd clean -no-window -gpu swiftshader_indirect -no-snapshot -noaudio -no-boot-anim -no-metrics >emulator.log 2>&1 &
pid=$!
trap 'adb logcat -d -s QQFixture ActivityTaskManager AndroidRuntime | tail -65 || true; tail -15 emulator.log; kill "$pid" || true' EXIT
timeout 150 adb wait-for-device
for i in $(seq 1 100); do
    if adb shell getprop sys.boot_completed | grep -q 1; then break; fi
    sleep 2
done
adb shell getprop sys.boot_completed | grep -q 1
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb install test.apk
adb shell ime list -a -s | grep -F org.example.qiuqiufixture
adb shell am start -W -n org.example.qiuqiufixture/.Start
sleep 5
adb shell dumpsys activity activities > first.txt
grep -iE 'ResumedActivity|topResumedActivity' first.txt | grep -i 'com.android.settings'
if adb logcat -d -s ActivityTaskManager | grep -F 'android.intent.action.OPEN_DOCUMENT_TREE'; then exit 1; fi
echo 'PASS: first foreground destination is Android settings, no folder picker'
adb logcat -d -s QQFixture | grep -F 'snapshot ok saved'
backup=/sdcard/Download/RimeQQ/sync/avd-01/rime_ice.userdb.txt
test "$(adb shell cat "$backup" | tr -d '\r')" = ok
test "$(adb shell ls -1 /sdcard/Download/RimeQQ/sync/avd-01 | wc -l)" = 1
echo 'PASS: scoped Download snapshot created and refreshed without duplicates'
# Simulate the user enabling the disposable test IME in the emulator, then return.
adb shell ime enable org.example.qiuqiufixture/.Keyboard
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell uiautomator dump /data/local/tmp/picker.xml
adb pull /data/local/tmp/picker.xml picker.xml
python3 - <<'PY'
import xml.etree.ElementTree as ET, re, subprocess
nodes=list(ET.parse("picker.xml").iter("node"))
print([e.get("text") for e in nodes if e.get("text")][:30])
row=next(e for e in nodes if "QQ-Activation-Test" in e.get("text",""))
x,y,w,h=map(int,re.findall(r"\d+",row.get("bounds")))
subprocess.check_call(["adb","shell","input","tap",str((x+w)//2),str((y+h)//2)])
PY
sleep 3
adb shell settings get secure default_input_method | grep -F org.example.qiuqiufixture
adb logcat -d -s QQFixture | grep -F 'done=true'
echo 'PASS: OS picker, explicit tap, verified selection and close'
adb uninstall org.example.qiuqiufixture
test "$(adb shell cat "$backup" | tr -d '\r')" = ok
echo 'PASS: snapshot retained after uninstall'
