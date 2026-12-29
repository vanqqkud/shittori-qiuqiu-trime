from pathlib import Path
import subprocess as sp, time, re, xml.etree.ElementTree as ET
def adb(*args):
    return sp.check_output(['adb',*map(str,args)],timeout=30)
def capture(key):
    time.sleep(1)
    adb('shell','uiautomator','dump','/sdcard/ui.xml')
    xml=adb('exec-out','cat','/sdcard/ui.xml')
    Path('evidence',key+'.xml').write_bytes(xml)
    Path('evidence',key+'.png').write_bytes(adb('exec-out','screencap','-p'))
    doc=ET.fromstring(xml)
    texts={}
    for n in doc.iter('node'):
        for s in (n.get('text'),n.get('content-desc'),n.get('resource-id','').split('/')[-1]):
            if not s:continue
            x,y,w,h=map(int,re.findall(r'\d+',n.get('bounds')))
            if x<w and y<h:texts[s.lower()]=((x+w)//2,(y+h)//2)
    print(key,list(texts)[:45])
    return texts
def tap(ui,*labels):
    for label in labels:
        if label in ui:
            adb('shell','input','tap',*ui[label]);return True
    return False
ui=capture('initial')
if tap(ui,'select external data directory…','action_button','选择外部数据目录…'):
    ui=capture('directory')
    for j in range(5):
        if any(x in ui for x in ('use this folder','使用此文件夹','action_menu_select')):break
        ui=capture('wait'+str(j))
    assert 'rimeqq' in ui and 'qq11.json' in ui
    if tap(ui,'use this folder','使用此文件夹','action_menu_select'):
        ui=capture('grant')
        assert tap(ui,'allow','允许','button1','android:id/button1','allow access')
        time.sleep(3)
for i in range(5):
    ui=capture('step'+str(i))
    if '球球同文输入法' in ui:break
    if 'use this folder' in ui:raise AssertionError('no folder permission')
    if not tap(ui,'next','done','next_button','完成','下一步'):
        adb('shell','am','start','-n','com.osfans.trime.qiuqiu.v112/com.osfans.trime.MainLauncherAlias')
assert '球球同文输入法' in ui and '版本号：v1.1.2' in ui
if tap(ui,'keyboard style','键盘样式'):
    theme=capture('keyboard')
    if tap(theme,'themes','主题','select desired theme'):
        options=capture('picker')
        assert "rime_qiuqiu" in options and "tongwenfeng" not in options and "預設" not in options
        adb('shell','input','keyevent','BACK')
        time.sleep(.4)
    adb('shell','input','keyevent','BACK')
    ui=capture('home')
if not tap(ui,'more options','更多选项'):adb('shell','input','keyevent','MENU')
ui=capture('menu')
assert tap(ui,'about','关于')
ui=capture('about')
assert 'v1.1.2手动部署版' in ui
