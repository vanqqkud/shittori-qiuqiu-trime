#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Compile the actual folder reader and activation controller into a resource-only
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
import com.osfans.trime.data.sync.RootTree;
import android.content.Intent;
import java.io.*;
public class Start extends Activity {
    private Activation flow;
    private boolean ready;
    public void onCreate(Bundle b) {
        super.onCreate(b);
        flow = new Activation(this, b);
        if (b==null) startActivityForResult(RootTree.picker(),12);
    }
    public void onActivityResult(int code,int result,Intent intent) {
        if(result!=RESULT_OK) { finish(); return; }
        try {
            android.net.Uri tree=intent.getData();
            if(!RootTree.valid(tree)) throw new IOException("wrong directory");
            getContentResolver().takePersistableUriPermission(tree,3);
            java.util.Map<String,com.osfans.trime.data.base.RootInstaller.Source> files=RootTree.read(getContentResolver(),tree);
            if(files.size()!=5 || getContentResolver().getPersistedUriPermissions().size()!=1)
                throw new IOException("wrong files "+files.keySet());
            try(InputStream in=files.get("lua/rime_qiuqiu.lua").open()){
                if(in.read()!=97)throw new IOException("wrong content");
            }
            if(!files.containsKey("rime_qiuqiu.schema.yaml"))throw new IOException("no scheme");
            if(!files.containsKey("rime_qiuqiu.custom.yaml") || !files.containsKey("rime_ice.userdb/CURRENT")
               || !files.containsKey("personal_phrase_t9.txt") || files.containsKey("rime_ice.userdb/LOCK"))
                throw new IOException("Incorrect personal profile selection");
            Log.i("QQFixture", "folder pass");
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
javac -source 11 -target 11 -classpath "$sdk" -d classes Start.java Keyboard.java "$src/ui/setup/Activation.java" "$src/data/sync/RootTree.java" "$src/data/base/RootInstaller.java"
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
cat > pick.py <<'PY'
import subprocess,re,time,xml.etree.ElementTree as ET
def tap(node):
    a,b,c,d=map(int,re.findall(r'\d+',node.get('bounds')))
    subprocess.check_call(['adb','shell','input','tap',str((a+c)//2),str((b+d)//2)])
for i in range(10):
    if b'folder pass' in subprocess.check_output(['adb','logcat','-d','-s','QQFixture']):break
    time.sleep(1.5)
    subprocess.call(['adb','shell','uiautomator','dump','/data/local/tmp/saf.xml'])
    try: nodes=list(ET.fromstring(subprocess.check_output(['adb','exec-out','cat','/data/local/tmp/saf.xml'])).iter('node'))
    except Exception:continue
    print([n.get('text') for n in nodes if n.get('text')][:25])
    buttons=[n for n in nodes if n.get('enabled')=='true']
    ok=next((n for n in buttons if n.get('text','').lower() in ['allow','use this folder','select'] or n.get('resource-id')=='android:id/button1'),None)
    if ok is not None and (ok.get('text','').lower()=='allow' or any(n.get('text','')=='RimeQQ' for n in nodes)):
        if ok.get('text','').lower()=='allow' or any(n.get('text','') in ['lua','rime_qiuqiu.schema.yaml','sync'] for n in nodes):
            tap(ok);continue
    folder=next((n for n in buttons if n.get('text')=='RimeQQ'),None)
    if folder is not None:tap(folder);continue
    if any('RimeQQ' in n.get('text','') for n in nodes) and ok is not None:tap(ok);continue
    subprocess.run(['adb','shell','input','swipe','150','490','150','140','400'])
PY
fixture=org.example.qiuqiufixture
seed_folder() {
    adb shell mkdir -p /sdcard/RimeQQ/rime_ice.userdb /sdcard/RimeQQ/lua /sdcard/RimeQQ/sync /sdcard/Download/RimeQQ
    adb shell 'echo test > /sdcard/RimeQQ/rime_qiuqiu.custom.yaml; echo test > /sdcard/RimeQQ/personal_phrase_t9.txt; echo test > /sdcard/RimeQQ/rime_ice.userdb/CURRENT; touch /sdcard/RimeQQ/rime_ice.userdb/LOCK'
    adb shell 'echo a > /sdcard/RimeQQ/lua/rime_qiuqiu.lua; echo b > /sdcard/RimeQQ/rime_qiuqiu.schema.yaml; echo c > /sdcard/RimeQQ/sync/ignored'
}
for order in install-first folder-first; do
    adb logcat -c
    if [ "$order" = folder-first ]; then seed_folder; fi
    adb install --no-incremental test.apk
    # IMMS rebuilds its list on a later package-changed callback.
    for n in $(seq 1 25); do
        adb shell ime list -a -s > installed.txt
        if grep -F "$fixture" installed.txt; then break; fi
        sleep 1
    done
    grep -F "$fixture" installed.txt
    if [ "$order" = install-first ]; then
        adb shell am start -W -n "$fixture/.Start"
        sleep 3
        adb shell input keyevent KEYCODE_BACK
        adb shell am force-stop "$fixture"
        seed_folder
    fi
    adb shell am start -W -n "$fixture/.Start"
    sleep 2
    python3 pick.py
    sleep 4
    adb logcat -d -s QQFixture | grep -F 'folder pass'
    adb shell dumpsys activity activities > first.txt
    grep -iE 'ResumedActivity|topResumedActivity' first.txt | grep -i 'com.android.settings'
    echo "PASS: $order, SAF grant persisted, scheme and Lua read, settings opened"
    if [ "$order" = install-first ]; then
        adb shell input keyevent KEYCODE_HOME
        adb uninstall "$fixture"
    fi
done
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
adb shell cat /sdcard/RimeQQ/lua/rime_qiuqiu.lua | grep -F a
echo 'PASS: external profile survives uninstall'
