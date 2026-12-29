# This creates a synthetic profile on a throwaway x86 emulator only, using
# the public upstream Luna dictionary in the build tree. No external volumes.
from pathlib import Path
import json
app=Path('app/src/main')
root=app/'java/com/osfans/trime'
assets=app/'assets'
f=root/'TrimeApplication.kt'
s=f.read_text().replace('val appPrefs = AppPrefs.initDefault(sharedPreferences)', '''val appPrefs = AppPrefs.initDefault(sharedPreferences)
            appPrefs.profile.dataStorageMode.setValue(com.osfans.trime.data.sync.DataStorageMode.APP_STORAGE)
            val testDir = com.osfans.trime.data.base.DataManager.userDataDir
            for (n in listOf("default.custom.yaml","rime_qiuqiu.schema.yaml","qq11.json","lua/qtest.lua")) {
                val dst = testDir.resolve(n)
                dst.parentFile?.mkdirs()
                assets.open("fixture/" + n).use { src -> dst.outputStream().use { src.copyTo(it) } }
            }''')
f.write_text(s)
f=app/'AndroidManifest.xml'
f.write_text(f.read_text().replace('        <!-- Settings activity -->','''        <activity android:name="com.osfans.trime.TestField" android:exported="true"
            android:windowSoftInputMode="stateAlwaysVisible|adjustResize" />'''))
(root/'TestField.kt').write_text('''package com.osfans.trime
class TestField: android.app.Activity() {
    override fun onCreate(saved: android.os.Bundle?) {
        super.onCreate(saved)
        val field = android.widget.EditText(this)
        field.hint = "Editor"
        field.gravity = android.view.Gravity.TOP
        field.setPadding(44, 52, 40, 12)
        field.textSize = 24f
        field.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        setContentView(field)
        field.requestFocus()
        field.postDelayed({
            getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(field, 1)
        }, 1000)
    }
}
''')
folder=assets/'fixture'
(folder/'lua').mkdir(parents=True,exist_ok=True)
(folder/'default.custom.yaml').write_text("patch:\n  schema_list:\n    - schema: rime_qiuqiu\n")
(folder/'qq11.json').write_text(json.dumps(dict(format=1,syllables=['hao','gao','han','gan','xi','xian','an','ao','wang','yang','wo','ni','de'],symbols={'英文':[',','!'],'中文':['，','。','；','【','】'],'数学':['+','−']},emoji={'常用':['😃','👍','🐶'],'笑脸':['😀'],'手势':['👍'],'颜文字':['^_^']},categories={'动物':['🐶']},extra={'符号':['+']})))
(folder/'lua/qtest.lua').write_text('''return function(key,env)
  local d=key:ctrl() and key:alt() and key:repr():match("F([2-9])$")
  if not d then return 2 end
  if not key:release() then env.engine.context:push_input(d) end
  return 1
end
''')
(folder/'rime_qiuqiu.schema.yaml').write_text("""schema:
  schema_id: rime_qiuqiu
  name: Test
  version: '1.1'
switches:
  - name: ascii_mode
    reset: 0
    states: [ 中, 英 ]
engine:
  processors:
    - lua_processor@*qtest
    - ascii_composer
    - speller
    - selector
    - navigator
    - express_editor
  segmentors:
    - abc_segmentor
    - fallback_segmentor
  translators:
    - script_translator
  filters:
    - uniquifier
speller:
  alphabet: abcdefghijklmnopqrstuvwxyz23456789
  delimiter: " '"
  algebra:
    - abbrev/^([a-z]).+$/$1/
    - derive/[abc]/2/
    - derive/[def]/3/
    - derive/[ghi]/4/
    - derive/[jkl]/5/
    - derive/[mno]/6/
    - derive/[pqrs]/7/
    - derive/[tuv]/8/
    - derive/[wxyz]/9/
    - erase/^(?=.*[a-z])(?=.*[2-9]).+$/
    - fuzz/^[df][a-z]+$/3/
translator:
  dictionary: luna_pinyin
  prism: rime_qiuqiu
  spelling_hints: 32
  always_show_comments: true
""")
# Emit coordinates from the test surface. UiAutomator's default accessibility
# window is the editor, which excludes input-method windows on API 34.
f=root/'ime/keyboard/QiuBoard.kt'
s=f.read_text().replace('    private fun activate(force: Boolean = false) {','''    private fun activate(force: Boolean = false) {
        android.util.Log.i("TestSurface","activate usable=$usable retired=$retired catalog=" + (data!=null) + " schema=$schema visibility=$visibility")''')
s=s.replace('    private fun buildBoard() {','''    private val dumpKeys = Runnable {
        fun visit(v: View) {
            if (v.visibility != VISIBLE) return
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) visit(v.getChildAt(i))
            } else if (v is TextView) {
                val xy = android.graphics.Rect()
                if (v.getGlobalVisibleRect(xy)) {
                    val pos = IntArray(2)
                    v.getLocationOnScreen(pos)
                    android.util.Log.i("QKey",v.text.toString() + "|" + (pos[0]+v.width/2) + "|" + (pos[1]+v.height/2))
                }
            }
        }
        android.util.Log.i("QKey","begin")
        visit(this)
    }
    private fun trace() {
        removeCallbacks(dumpKeys)
        postDelayed(dumpKeys,180L)
    }
    private fun buildBoard() {
        trace()''')
s=s.replace('    private fun top() {','    private fun top() {\n        trace()')
s=s.replace('    private fun updateAction() {','    private fun updateAction() {\n        trace()')
s=s.replace('                    val current = selectedSchemaId()', '''                    val current = selectedSchemaId()
                    android.util.Log.i("TestSurface","engine " + current)''')
s=s.replace('        val type = info.inputType', '''        android.util.Log.i("TestSurface","start " + info.inputType)
        val type = info.inputType''')
s=s.replace('}.getOrNull()', '}.onFailure { android.util.Log.e("TestSurface", "Catalog", it) }.getOrNull()')
f.write_text(s)
