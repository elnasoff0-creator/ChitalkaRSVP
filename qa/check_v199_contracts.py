from pathlib import Path
import xml.etree.ElementTree as ET
from collections import Counter
root=Path(__file__).resolve().parents[1]
java=root/'app/src/main/java/ru/reader/rsvp'
res=root/'app/src/main/res'
read=lambda name:(java/(name+'.java')).read_text()
a='{http://schemas.android.com/apk/res/android}'
icons=['info','pencil','archive','folder_tree','folder_open','folder_input','list_minus','trash','wifi']
for icon in icons:
    name={'pencil':'ic_edit_name','archive':'ic_download_archive','folder_open':'ic_folder_audio','wifi':'ic_wifi_transfer'}.get(icon,'ic_download_action_'+icon)
    x=ET.parse(res/'drawable'/ (name+'.xml')).getroot()
    assert x.tag=='vector' and x.get(a+'viewportWidth')=='24' and x.get(a+'viewportHeight')=='24',name
    assert list(x.iter('path')) and all(p.get(a+'pathData') for p in x.iter('path')),name
    assert 'R.drawable.'+name in read('PalettePopupMenu'),name
s=read('DownloadActivity'); i=s.index('popup.getMenu().add("Подробнее").setOnMenuItemClickListener(m->{withLatestMenuItem(item,current->{wifiDetails'); section=s[i:i+4000]
for label in ['Подробнее','Переименовать','В архив','Путь к файлам','Открыть файлы','Перенести файлы','Убрать из списка','Удалить скачанные файлы','Wi-Fi облако']:
    assert '"'+label+'"' in section,label
for method in ['WifiDownloadActions.open','setSourceButtonState','downloadIcons()']:
    assert method in s,method
assert 'WifiDownloadActions.delete' in read('DownloadArchiveDelete')
s=read('WifiDownloadActions');assert s.index('WebTransferDownloadStore.relocate')<s.index('if(source.delete())')
assert 'SafeDownloadTransfer.copyUri' in s and 'Нельзя изменять корень хранилища' in s
assert 'frame.addView(overlay' in read('BrowserTabs') and 'pane.setForeground(null)' in read('BrowserTabs')
assert 'new LinearLayout.LayoutParams(-1,0,1)' in read('SettingsActivity')
assert 'if(!ChteicoStore.autoFeedEnabled(this))' in read('ChteicoActivity')
assert 'tryAutoFeed(c)' in read('ChteicoNotifications')
assert 'age<6*HOUR' in read('ChteicoLifeCycle') and 'age<12*HOUR' in read('ChteicoLifeCycle')
for folder in res.iterdir():
    if not folder.is_dir():continue
    seen=Counter()
    for path in folder.glob('*.xml'):
        x=ET.parse(path).getroot()
        if folder.name.startswith('values'):
            for e in x:
                if e.get('name') and e.tag not in ('declare-styleable','public'):
                    seen[(e.get('type') if e.tag=='item' else e.tag,e.get('name'))]+=1
    assert not [k for k,v in seen.items() if v>1],(folder,seen)
assert "versionCode 24400; versionName '1.11.244-beta'" in (root/'app/build.gradle').read_text()
print('PASS: v199 menu, vector XML, safe move order, fixed viewport, feeding wiring and resource duplicates (structural checks)')
