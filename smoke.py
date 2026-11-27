"""Run against a dedicated test emulator (not a personal phone)."""
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parent
serial = sys.argv[1] if len(sys.argv) > 1 else 'emulator-5554'
assert serial.startswith('emulator-'), 'Use a disposable Android emulator'
adb = str(root / '.sdk/platform-tools/adb')

def run(*args):
    return subprocess.check_output([adb, '-s', serial, *map(str, args)], text=True).strip()

def nodes():
    run('shell', 'uiautomator', 'dump', '/data/local/tmp/quietpdf-ui.xml')
    return list(ET.fromstring(run('shell', 'cat', '/data/local/tmp/quietpdf-ui.xml')).iter('node'))

def select(label, click=False):
    for attempt in range(4):
        tree = nodes()
        for n in tree:
            if label in (n.get('text'), n.get('content-desc')):
                if click:
                    x1,y1,x2,y2 = map(int, re.findall(r'\d+', n.get('bounds')))
                    run('shell', 'input', 'tap', (x1+x2)//2, (y1+y2)//2)
                return
    raise AssertionError((label, [(n.get('text'), n.get('content-desc')) for n in tree]))

print(run('install', '-r', root/'dist/QuietPDF.apk'), flush=True)
run('shell', 'pm', 'clear', 'app.quietpdf')
run('shell', 'cmd', 'connectivity', 'airplane-mode', 'enable')
run('shell', 'am', 'start', '-W', '-n', 'app.quietpdf/.ReaderActivity')
select('Try the sample PDF', True)
select('Page 1')
select('Next page', True)
select('Page 2')
select('Bookmark page', True)
select('Remove bookmark')
select('Page thumbnails', True)
select('Page 3', True)
select('Page 3 of 3. Go to page')
select('Reader options', True)
select('Night mode', True)
select('Reader options', True)
select('Turn off night mode')
run('shell', 'input', 'keyevent', '4')
select('Find text', True)
run('shell', 'input', 'text', 'Welcome')
select('Find', True)
select('Page 1  ·  Match 1', True)
select('Page 1 of 3. Go to page')
select('Back to library', True)
select('Open a PDF')
print('Passed: signed install, offline launch/render, page navigation, bookmarking, thumbnails, night mode, and text search.', flush=True)
