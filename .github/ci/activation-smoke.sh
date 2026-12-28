#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Compile the actual learning retention and activation controller into a resource-only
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
  <application android:allowBackup="false" android:hasFragileUserData="true" android:label="QQ-Activation-Test">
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
import com.osfans.trime.data.base.LearnedWords;
import android.content.Intent;
import java.io.*;
public class Start extends Activity {
    private Activation flow;
    private boolean ready;
    public void onCreate(Bundle b) {
        super.onCreate(b);
        flow = new Activation(this, b);
        try {
            File home = new File(getExternalFilesDir(null), "RimeQQ");
            File vault = getNoBackupFilesDir();
            File retained = new File(vault, "rime_ice.userdb.txt");
            String mode=getIntent().getStringExtra("mode");
            if ("kept".equals(mode)) {
                if (!retained.isFile() || !LearnedWords.stageIfMissing(home, vault)) throw new IOException("lost");
                Log.i("QQFixture","retained and staged");
                finish();
                return;
            }
            if ("clean".equals(mode)) {
                if (retained.exists() || home.exists()) throw new IOException("unexpected profile");
                Log.i("QQFixture","clean confirmed");
                finish();
                return;
            }
            File dump = new File(home,"sync/fixture/rime_ice.userdb.txt");
            dump.getParentFile().mkdirs();
            try (FileWriter w = new FileWriter(new File(home,"installation.yaml"))) { w.write("installation_id: fixture\n"); }
            try (FileWriter w = new FileWriter(dump)) {
                w.write("# Rime user dictionary\n#@/db_name\trime_ice\n#@/db_type\tuserdb\n#@/tick\t1\nni hao \t你好\tc=1 d=1 t=1\n");
            }
            if(!LearnedWords.afterSync(home,vault))throw new IOException("no local snapshot");
            if(!getContentResolver().getPersistedUriPermissions().isEmpty())throw new IOException("unexpected tree");
            Log.i("QQFixture","profile ready");
            ready=true;
        } catch(Exception ex){throw new IllegalStateException(ex);}
    }
    public void onResume() { super.onResume(); if(ready)flow.resume(); }
    public void onWindowFocusChanged(boolean focus) { super.onWindowFocusChanged(focus); if(focus && flow != null) flow.wake(); }
    public void onPause() { flow.pause(); super.onPause(); }
    public void onSaveInstanceState(Bundle b) { flow.save(b); super.onSaveInstanceState(b); }
    public void finish() { Log.i("QQFixture","done=" + Activation.configured(this)); super.finish(); }
}
EOF
"$bt/aapt2" compile --dir res -o res.zip
"$bt/aapt2" link -I "$sdk" --manifest AndroidManifest.xml -o base.apk res.zip
javac -source 11 -target 11 -classpath "$sdk" -d classes Start.java Keyboard.java "$src/ui/setup/Activation.java" "$src/data/base/LearnedWords.java"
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
fixture=org.example.qiuqiufixture
adb logcat -c
adb install --no-incremental test.apk
for n in $(seq 1 25); do
    adb shell ime list -a -s > installed.txt
    if grep -F "$fixture" installed.txt; then break; fi
    sleep 1
done
grep -F "$fixture" installed.txt
adb shell am start -W -n "$fixture/.Start"
sleep 4
adb logcat -d -s QQFixture | grep -F "profile ready"
adb shell dumpsys activity activities > first.txt
grep -iE 'ResumedActivity|topResumedActivity' first.txt | grep -i 'com.android.settings'
echo "PASS: app-specific profile, no folder grant, settings opened"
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
# Exercise both package manager flags explicitly. This does not simulate an OEM dialog.
adb shell pm uninstall -k "$fixture" | grep -F Success
adb install --no-incremental -r test.apk
adb shell am start -W -n "$fixture/.Start" --es mode kept
sleep 2
adb logcat -d -s QQFixture | grep -F 'retained and staged'
echo 'PASS: Android 15 pm uninstall -k -> reinstallation -> recovery staged'
adb uninstall "$fixture"
adb install --no-incremental test.apk
adb shell am start -W -n "$fixture/.Start" --es mode clean
sleep 2
adb logcat -d -s QQFixture | grep -F 'clean confirmed'
echo 'PASS: Android 15 clean uninstall -> no previous learning'
adb uninstall "$fixture"
# On some settings apps, tapping a disabled keyboard row can relaunch the app
# in a new instance with a null saved state. Do not open another settings page.
adb install --no-incremental test.apk
sleep 2
adb logcat -c
adb shell am start -W -n "$fixture/.Start"
sleep 4
adb shell dumpsys activity activities > original.txt
grep -iE 'ResumedActivity|topResumedActivity' original.txt | grep -i 'com.android.settings'
# am start by itself simply brings the current task (including settings) to the front.
# NEW_TASK | MULTIPLE_TASK forces a real second instance instead of onNewIntent.
adb shell am start -W -f 0x18000000 -n "$fixture/.Start"
sleep 4
adb logcat -d -s QQFixture ActivityTaskManager > reentry.log
test "$(grep -c 'QQFixture: profile ready' reentry.log)" -eq 2
test "$(grep -c 'START .*act=android.settings.INPUT_METHOD_SETTINGS' reentry.log)" -eq 1
adb shell dumpsys activity activities > repeat.txt
grep -iE 'ResumedActivity|topResumedActivity' repeat.txt | grep -F "$fixture"
adb shell uiautomator dump /data/local/tmp/reentry.xml
adb pull /data/local/tmp/reentry.xml reentry.xml
python3 - <<'PY'
import xml.etree.ElementTree as ET
buttons = [e.get("text") for e in ET.parse("reentry.xml").iter("node") if e.get("class") == "android.widget.Button"]
assert len(buttons) >= 2, buttons
PY
echo 'PASS: fresh activity while disabled does not stack another system settings screen'
adb uninstall "$fixture"
