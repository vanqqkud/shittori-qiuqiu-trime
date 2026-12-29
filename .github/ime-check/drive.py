import re, time, subprocess as sp, xml.etree.ElementTree as ET
from pathlib import Path
folder=Path('evidence')
def adb(*args):
    return sp.check_output(['adb',*map(str,args)],timeout=22)
def snap(tag):
    global ui
    time.sleep(.62)
    (folder/(tag+'.png')).write_bytes(adb('exec-out','screencap','-p'))
    adb('shell','uiautomator','dump','/sdcard/check.xml')
    doc=adb('exec-out','cat','/sdcard/check.xml')
    (folder/(tag+'.xml')).write_bytes(doc)
    ui={}
    for n in ET.fromstring(doc).iter('node'):
        x,y,r,b=map(int,re.findall(r'\d+',n.attrib['bounds']))
        for s in [n.get('text'), n.get('content-desc')]:
            if s and x<r and y<b:ui[s]=((x+r)//2,(y+b)//2)
        if n.get('class')=='android.widget.EditText':
            print(tag,'Editor',n.get('text'),flush=True)
    keys=adb('logcat','-d','-v','raw','-s','QKey:I').decode('utf-8','ignore')
    for line in keys.rsplit('begin',1)[-1].splitlines():
        if line.count('|')==2 and line.split('|')[1].isdigit() and line.rsplit('|',1)[1].isdigit():
            label,x,y=line.split('|')
            ui[label]=(int(x),int(y))
    print(tag,list(ui)[-34:],flush=True)
def tap(s):
    if s not in ui:raise RuntimeError('Missing '+s)
    adb('shell','input','tap',*ui[s])
    time.sleep(.24)
snap('01')
if '表情' not in ui:
    adb('shell','input','keyevent','BACK')
    time.sleep(2)
    adb('shell','input','tap',410,230)
    snap('02')
if '【】' not in ui:
    adb('shell','am','force-stop','com.osfans.trime.qiuqiu.manual.v11')
    adb('shell','am','start','-n','com.osfans.trime.qiuqiu.manual.v11/com.osfans.trime.TestField')
    time.sleep(6)
    adb('shell','input','tap',400,260)
    snap('restart')
tap('【】')
snap('pair')
tap('GHI');tap('ABC');tap('MNO');tap('DEF')
snap('t9')
tap('hao')
snap('pin')
if 'd' in ui:tap('d')
snap('letter')
tap('空格')
snap('chosen')
if '跳出' in ui:tap('跳出')
snap('out')
tap('。')
tap('表情')
snap('emoji')
if '😃' in ui:tap('😃')
else:tap('返回')
snap('afterEmoji')
tap('符号')
snap('symbol')
tap('返回')
snap('back')
tap('英文')
snap('english')
tap('q');tap('a');tap('@');tap('123')
snap('number')
tap('1');tap('0');tap('中文')
snap('end')
