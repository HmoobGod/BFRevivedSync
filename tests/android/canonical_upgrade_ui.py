"""Check the canonical app UI on an already isolated disposable emulator only."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def adb(*args):
    return subprocess.check_output(['adb', *args], timeout=20)


def visible(*labels):
    deadline = time.monotonic() + 45
    while time.monotonic() < deadline:
        try:
            adb('shell', 'uiautomator', 'dump', '/sdcard/bf-upgrade-window.xml')
            doc = ET.fromstring(adb('exec-out', 'cat', '/sdcard/bf-upgrade-window.xml'))
        except (ET.ParseError, subprocess.CalledProcessError, subprocess.TimeoutExpired):
            continue
        for node in doc.iter('node'):
            if node.get('text') in labels and node.get('package') == 'com.hmoobgod.bfrevivedsync':
                return node.get('bounds')
    raise AssertionError('Expected canonical UI: ' + ', '.join(labels))


def tap(label):
    left, top, right, bottom = map(int, re.findall(r'\d+', visible(label)))
    adb('shell', 'input', 'tap', str((left+right)//2), str((top+bottom)//2))


def main(mode):
    assert mode in ('baseline', 'candidate')
    assert adb('shell', 'getprop', 'ro.kernel.qemu').strip() == b'1'
    for label in ('BF Revived Sync', 'Sync All', 'Collection', 'Settings'):
        visible(label)
    tap('Collection')
    visible('Capture profile locally')
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    visible('Sync All')
    print('PASS canonical', mode, 'dashboard and local capture menu (no capture or sync invoked)')


if __name__ == '__main__':
    main(sys.argv[1])
