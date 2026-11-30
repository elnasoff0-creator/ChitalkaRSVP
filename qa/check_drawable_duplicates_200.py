from pathlib import Path
from collections import defaultdict
import xml.etree.ElementTree as ET
import re
root=Path(__file__).resolve().parents[1]
res=root/'app/src/main/res'; src=root/'app/src/main/java/ru/reader/rsvp'; d=res/'drawable'
a='{http://schemas.android.com/apk/res/android}'
def canonical(node):
    return (node.tag,tuple(sorted((k,v) for k,v in node.attrib.items() if k!=a+'name')),tuple(canonical(c) for c in node))
groups=defaultdict(list)
for p in d.glob('*.xml'): groups[canonical(ET.parse(p).getroot())].append(p.name)
assert not [g for g in groups.values() if len(g)>1],[g for g in groups.values() if len(g)>1]
known={p.stem for folder in res.glob('drawable*') for p in folder.iterdir() if p.is_file()}
for p in (root/'app/src/main').rglob('*'):
    if p.suffix not in ('.java','.xml'):continue
    for a1,b1 in re.findall(r'(?<!android\.)R.drawable\.(\w+)|@drawable/(\w+)',p.read_text(errors='ignore')):
        assert (a1 or b1) in known,(p,a1 or b1)
assert {p.stem for p in d.glob('*.xml') if re.search('trash|delete|clear_audio|archive_clear',p.stem)}=={'ic_download_action_trash'}
assert not list(d.glob('ic_reading_theme_*_dark.xml'))
for p in d.glob('ic_reading_theme_*.xml'):
    assert all(e.get(a+'strokeColor')=='?attr/readingIconStroke' for e in ET.parse(p).getroot().iter('path'))
link=ET.parse(d/'ic_import_link.xml').getroot();assert len(list(link.iter('path')))==1 and link.find('path').get(a+'strokeWidth')=='1.5'
main=(src/'MainActivity.java').read_text();menu=main[main.index('void showAddMenu()'):main.index('private View importChoice')]
assert menu.count('importChoice(')==3
for label,icon in [('Веб-страница','ic_import_link'),('Файл','ic_tts_document'),('Папка','ic_download_action_folder_tree')]:assert f'importChoice("{label}",R.drawable.{icon}' in menu
popup=(src/'PalettePopupMenu.java').read_text()
for label,icon in [('Главы и загрузка','ic_list_audio'),('Найти другие главы','ic_search'),('Слушать','ic_play'),('Перенести готовые аудиоглавы едиными файлами в аудиотеку','ic_download_action_folder_input')]:assert f'case "{label}":' in popup and f'R.drawable.{icon}' in popup
print('PASS: unique XML structures, drawable references, common trash, theme stroke, approved menu and link')
