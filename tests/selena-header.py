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
def check_frame(left,right,center_y,density):
    # Sample the actual gold rails on a fresh offline emulator, away from buttons.
    import struct
    raw=sp.check_output(['adb','exec-out','screencap'])
    w,h,fmt=struct.unpack_from('<III',raw)
    assert fmt in (1,2) and len(raw)-4*w*h in (12,16)
    pixels=memoryview(raw)[-4*w*h:]
    target=min((right-left)/6,76*density/160)
    gold=[]
    for row in range(max(0,int(center_y-target*.6)),min(h,int(center_y+target*.6))):
        count=0
        for pct in range(69,82):
            col=left+(right-left)*pct//100
            offset=(w*row+col)*4
            r,g,b=pixels[offset:offset+3]
            if r>110 and g>80 and r>b+30: count+=1
        if count>=6: gold.append(row)
    assert gold and abs((gold[-1]-gold[0])-target*.9)<target*.065, (target,gold)
    print('Rendered gold rail spacing',gold[-1]-gold[0],'art height',target)
for width,height,density in [(705,1536,310),(1080,2200,420),(900,1800,420),(2100,1080,420)]:
    adb('wm','size',f'{width}x{height}')
    adb('wm','density',density)
    adb('am','start','-W','-S','-n','com.hmoobgod.bfrevivedsync/.DriveSyncActivity')
    time.sleep(3)
    root=screen()
    sync=find(root,'Sync All')
    more=find(root,'More options')
    x,y,r,b=bounds(sync)
    left,_,right,_=bounds(root.find("node"))
    assert abs(x+r-left-right)<6 and r<=bounds(more)[0] and sync.get('clickable')=='true', (width,bounds(sync),bounds(more))
    if width<height: check_frame(left,right,(y+b)//2,density)
    tap(more)
    popup=screen()
    for label in ['Start auto sync','My Summoner','Units & gear','Select sync folder','Link master tracker','About & Updates']:
        find(popup,label)
    if width==705:
        tap(find(popup,'Start auto sync'))
        dialog=screen()
        find(dialog,'Start auto sync?')
        tap(find(dialog,'Cancel'))
        tap(find(screen(),'More options'))
        popup=screen()
    if width==1080:
        tap(find(popup,'About & Updates'))
        about=screen()
        find(about,'Check for updates')
        tap(find(about,'Diagnostics & report a problem'))
        details=screen()
        find(details,'Copy report')
        tap(find(details,'Close'))
        tap(find(screen(),'Close'))
        tap(find(screen(),'More options'))
        popup=screen()
    if width>height:
        print('Landscape header and menu passed')
        continue
    tap(find(popup,'Clear session'))
    confirm=screen()
    find(confirm,"Clear capture app session?")
    tap(find(confirm,"Cancel"))
    find(screen(),"Sync All")
    print('Header, menu, clear confirmation passed',width)

# The emulator is offline. Exercise actual foreground service restoration
# without signing in, capturing data or contacting the tracker.
pkg='com.hmoobgod.bfrevivedsync'
adb('wm','size','1080x2200')
adb('pm','grant',pkg,'android.permission.POST_NOTIFICATIONS')
def reopen():
    adb('am','force-stop',pkg)
    adb('am','start','-W','-n',pkg+'/.DriveSyncActivity')
    time.sleep(4)
def option(name):
    tap(find(screen(),'More options'))
    return find(screen(),name)
reopen()
tap(option('Start auto sync'))
tap(find(screen(),'Start'))
time.sleep(3)
assert 'SyncService' in adb('dumpsys','activity','services',pkg)
reopen()
assert 'SyncService' in adb('dumpsys','activity','services',pkg)
tap(option('Stop auto sync'))
time.sleep(2)
reopen()
option('Start auto sync')
assert 'SyncService' not in adb('dumpsys','activity','services',pkg)
print('Offline service restored after reopen and stayed stopped after explicit stop')
