"""Contracts for the shared outlined tabs and every possible card menu label."""
from pathlib import Path
import re,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'
read=lambda n:(j/(n+'.java')).read_text()
b=read('EdgeSavedFilesBrowser');tabs=read('BrowserTabs');manager=read('UnifiedDownloadManagerActivity')
assert 'BrowserTabs.strip(host,new String[]{"Скачанные главы","Временный кэш"}' in b
assert 'BrowserTabs.strip(this,new String[]{"Файлы","Инфо"}' in manager
assert 'BrowserTabs.panel(host)' in b and 'BrowserTabs.panel(this)' in manager
assert 'iconTextStrip' not in tabs and 'iconTextStrip' not in b
assert 'return build(context,names,icons,true,active,clicked)' in tabs
assert 'return build(context,names,icons,false,active,clicked)' in tabs
assert 'final int height=inline?inlineHeight(context):icons==null?52:56' in tabs
assert 'tab.setBackground(chosen?activeTab(context,panel,accent):top(context,passive,14))' in tabs
assert 'pane.setForeground(panelOutline(context,pane))' in tabs and 'path.moveTo(start,t)' in tabs
assert 'new LinearLayout.LayoutParams(0,dp(context,height),1f)' in tabs
assert b.index('root.addView(bookRow')<b.index('root.addView(pathPanel,pathParams)')<b.index('root.addView(tabs')
assert 'pathPanel.setBackground(panel(false))' in b and 'content.addView(pathPanel)' not in b
assert 'path.setTextIsSelectable(true)' in b and 'updatePath(address)' in b and 'updatePath("")' in b
assert 'откройте главу для просмотра файлов и размера' not in b.lower()
assert 'Папок глав: "+dirs' in b
assert 'filterSelect=' in b and 'R.drawable.ic_downloads,this::manage' in b
a=read('DownloadActivity');section=a.split('private void menu(View anchor,DownloadsRepository.Item item){',1)[1].split('private void transferEdgeAudiobook',1)[0]
for duplicate in ('Главы и загрузка','Подробнее / главы','Управление главами','Список файлов','Мета, файлы и обложка'):
    assert '"'+duplicate+'"' not in section,duplicate
assert section.count('"Тома и главы"')==1 and 'RanobesBookActivity.class' in section
assert 'listenEdge(current)' in section and 'fullCommand(current,current.running)' in section
assert 'open(h.boundItem)' in a and 'UnifiedDownloadManagerActivity.class' in a
assert 'MangaLibQueue.enqueue' in manager and 'MangaLibQueue.resume' in manager and 'Страницы "+j.done+"/"+j.total' in manager
assert 'showCardMenu' in section and 'withLatestMenuItem' in section
# Extract all literal menu labels, both arms of conditionals and disabled items.
args=re.findall(r'getMenu\(\)\.add\(((?:"[^"]*"|[^"()])*)\)',section)
assert len(args)==section.count('getMenu().add('),(len(args),section.count('getMenu().add('))
labels=set(x for arg in args for x in re.findall(r'"([^"]+)"',arg))
assert len(labels)>=30,len(labels)
popup=read('PalettePopupMenu')
mapping={}
for cases,icon in re.findall(r'((?:\s*case "[^"]+":)+)\s*return R\.drawable\.(\w+);',popup):
    for label in re.findall(r'case "([^"]+)":',cases):mapping[label]=icon
assert not labels-mapping.keys(),labels-mapping.keys()
assert all(mapping[x]=='ic_downloads' for x in ('Продолжить полную подготовку','Продолжить загрузку','Продолжить / повторить ошибки','Продолжить загрузку манги','Продолжить'))
assert all(mapping[x]=='ic_pause' for x in ('Пауза полной подготовки','Пауза','Пауза загрузки манги','Приостановить'))
assert all(mapping[x]=='ic_tts_document' for x in ('Читать HTML','Открыть перевод','Открыть оригинал'))
for label in labels:
    resource=root/'app/src/main/res/drawable'/(mapping[label]+'.xml')
    assert resource.is_file(),(label,resource)
    assert ET.parse(resource).getroot().tag=='vector',(label,resource)
assert 'versionCode 24400' in (root/'app/build.gradle').read_text()
print(f'PASS: common outlined tabs and footer, duplicate actions removed, {len(labels)} distinct card menu labels have valid existing vector resources')
