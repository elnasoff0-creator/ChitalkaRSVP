from pathlib import Path
import hashlib,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
java=root/'app/src/main/java/ru/reader/rsvp'
res=root/'app/src/main/res'
assert hashlib.sha256((res/'drawable/ic_reading_theme_sepia.xml').read_bytes()).hexdigest()=="5af39b1925fef74120de00c43ea9750152cfa12e3d856c047679bf3a81d293f8"
for p in res.rglob('*.xml'): ET.parse(p)
assert 'aspect-ratio:3 / 4' not in (java/'ComicReaderActivity.java').read_text()
assert 'object-fit:contain' in (java/'ComicReaderActivity.java').read_text()
assert 'Удалить полностью' in (java/'MainActivity.java').read_text()
assert 'Сделать текущей' not in (java/'MainActivity.java').read_text()
assert 'prochitalka-web' in (java/'WebPageContentExtractor.java').read_text()
assert int(__import__('re').search(r'versionCode\s+(\d+)',(root/'app/build.gradle').read_text()).group(1))>=20100
print('PASS: exact supplied sepia XML, XML parse, comic aspect-ratio, library menu, web marker, version')
