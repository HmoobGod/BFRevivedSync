"""Offline Android UI smoke test. Run only on the disposable CI emulator."""
import re, subprocess as sp, time, xml.etree.ElementTree as ET
def adb(*args):
    return sp.check_output(['adb','shell',*map(str,args)],text=True)
def screen():
    adb('uiautomator','dump','/sdcard/screen.xml')
    return ET.fromstring(adb('cat','/sdcard/screen.xml'))
def find(root,label):
    for n in root.iter("node"):
        if label.casefold() in ((n.get("text") or "").casefold(),(n.get("content-desc") or "").casefold()): return n
    raise AssertionError((label,[n.get("text","")[:48] for n in root.iter("node")][:15]))
def bounds(n):
    return list(map(int,re.findall(r'\d+',n.get('bounds'))))
def tap(n):
    x,y,r,b=bounds(n)
    adb('input','tap',(x+r)//2,(y+b)//2)
    time.sleep(.7)
for width,height in [(1080,2200),(900,1800),(2100,1080)]:
    adb('wm','size',f'{width}x{height}')
    adb('wm','density',420)
    adb('am','start','-W','-S','-n','com.hmoobgod.bfrevivedsync/.DriveSyncActivity')
    time.sleep(3)
    root=screen()
    sync=find(root,'Sync All')
    more=find(root,'More options')
    x,y,r,b=bounds(sync)
    left,_,right,_=bounds(root.find("node"))
    assert abs(x+r-left-right)<6 and r<=bounds(more)[0] and sync.get('clickable')=='true', (width,bounds(sync),bounds(more))
    tap(more)
    popup=screen()
    for label in ['My Summoner','Units & gear','Select sync folder','Link master tracker','Clear session']:
        find(popup,label)
    tap(find(popup,'Clear session'))
    confirm=screen()
    find(confirm,"Clear capture app session?")
    tap(find(confirm,"Cancel"))
    find(screen(),"Sync All")
    print('Header, menu, clear confirmation passed',width)
