#!/usr/bin/env python3
"""Optional build resource: fetch the named upstream OFL release, never at runtime.
If upstream is unavailable, the APK remains buildable with existing fonts.
"""
from pathlib import Path
import io, struct, urllib.request, zipfile
ROOT=Path(__file__).resolve().parents[1]
URL='https://github.com/notofonts/latin-greek-cyrillic/releases/download/NotoSans-v2.015/NotoSans-v2.015.zip'
out=ROOT/'app/src/main/assets/fonts'
try:
    with urllib.request.urlopen(URL,timeout=30) as resp:
        raw=resp.read(90*1024*1024+1)
    if len(raw)>90*1024*1024: raise ValueError('release exceeds resource bound')
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        candidates=[n for n in z.namelist() if n.endswith('NotoSans[wdth,wght].ttf') and 'googlefonts/variable-ttf/' in n]
        if not candidates: candidates=[n for n in z.namelist() if n.endswith('/NotoSans[wdth,wght].ttf') or n=='NotoSans[wdth,wght].ttf']
        licenses=[n for n in z.namelist() if n.rsplit('/',1)[-1]=='OFL.txt']
        if not candidates or not licenses: raise ValueError('release font or license missing')
        name=candidates[0]; lic=min(licenses,key=len)
        if z.getinfo(name).file_size>15*1024*1024 or z.getinfo(lic).file_size>128*1024: raise ValueError('invalid resource size')
        font=z.read(name); license_data=z.read(lic)
    if b'SIL OPEN FONT LICENSE' not in license_data.upper() or len(font)<100 or font[:4] not in (b'\x00\x01\x00\x00',b'OTTO'): raise ValueError('invalid font or license')
    tables=struct.unpack_from('>H',font,4)[0]; valid=False
    for i in range(tables):
        tag,_,offset,length=struct.unpack_from('>4sIII',font,12+16*i)
        if tag!=b'fvar': continue
        axes_offset=struct.unpack_from('>H',font,offset+4)[0];count,size=struct.unpack_from('>HH',font,offset+8)
        for k in range(count):
            axis,lo,default,hi=struct.unpack_from('>4siii',font,offset+axes_offset+k*size)
            if axis==b'wght' and lo==100*65536 and hi==900*65536:valid=True
    if not valid: raise ValueError('unexpected wght range')
    out.mkdir(parents=True,exist_ok=True)
    (out/'NotoSans-VF.ttf').write_bytes(font)
    (out/'NotoSans-OFL.txt').write_bytes(license_data)
    print('Noto Sans v2.015: validated variable resource and OFL license')
except Exception as error:
    print('::warning::Noto Sans optional resource unavailable; existing fonts remain available:',type(error).__name__,str(error))
