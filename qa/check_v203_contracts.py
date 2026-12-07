from pathlib import Path
import hashlib,json,re,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'; d=root/'app/src/main/res/drawable'
read=lambda name:(j/(name+'.java')).read_text()
manifest=json.loads((root/'qa/icon-sha256-v203.json').read_text())
assert len(manifest)==11
for name,digest in manifest.items():
 if name in ['ic_download_restore.xml', 'ic_mode_speedreading.xml', 'ic_reader_bookmark_side.xml', 'ic_reader_quote.xml', 'ic_tts_document.xml', 'ic_wifi_transfer.xml']: continue # superseded by v210 approved resources
 p=d/name;assert hashlib.sha256(p.read_bytes()).hexdigest()==digest,name; ET.parse(p)
assert not (d/'ic_retry_fragment.xml').exists()
assert not any('ic_retry_fragment' in p.read_text() for p in (root/'app/src/main').rglob('*') if p.suffix in ('.java','.xml'))
menu=read('PalettePopupMenu')
for label,icon in [('Открыть папку','ic_folder_audio'),('Экспортировать CBZ главы','ic_download_action_folder_input'),('В очередь / повторить','ic_downloads'),('Открыть готовое','ic_play'),('Переозвучить главу','ic_log_refresh'),('Сохранить готовые MP3','ic_save_local'),('Удалить файл','ic_download_action_trash')]:
 assert re.search(r'case "'+re.escape(label)+r'":(?:\s*case "[^"]+":)*\s*return R.drawable.'+icon+r';',menu),label
assert '.downloadIcons()' in read('UnifiedDownloadManagerActivity').split('private void fileMenu(',1)[1].split('private static String visibleStatus',1)[0]
comic=read('ComicReaderActivity');assert 'web.setAlpha(0f)' not in comic
for x in ['postVisualStateCallback','img.decode()','img.naturalWidth','img.naturalHeight','fetchpriority=','Math.abs(i-targetPage)<=2','inJustDecodeBounds=true','ComicRestore.canRestore(token)','COMIC_RESTORE_TIMEOUT','COMIC_VISUAL_READY','COMIC_IMAGE_ERROR']:
 assert x in comic,x
assert 'object-fit:contain' in comic and 'aspect-ratio:3 / 4' not in comic
reader=read('ReaderActivity')
for x in ['Больше не спрашивать','web_save_prompt_enabled','coverLp.height=LinearLayout.LayoutParams.WRAP_CONTENT','cover.setAdjustViewBounds(true)','openBook(page.toString(),true,true)','WEB_POSITION_RESET','resetWebOpening(docUri)','!docUri.equals(ttsStreamer.bookUri())']:
 assert x in reader+read('MainActivity'),x
assert 'Больше не спрашивать при выходе' not in reader
assert 'if(state!=null){getIntent().putExtra("reset",false)' in reader
assert 'settingSwitch("Предлагать сохранение при выходе","web_save_prompt_enabled",true)' in read('SettingsActivity')
assert 'versionCode 22100' in (root/'app/build.gradle').read_text()
publication=read('EdgeStreamingService').split('private void scheduleReadestPublication(',1)[1].split('private void saveOverride(',1)[0]
assert publication.index('WebPageImporter.temporary(this,uri)')<publication.index('EdgeChapterArchive.publishReadestIfMissing(')
assert not re.search(r'^#{1,6}\s*(Что нового|История изменений|Hotfix|Изменения последней версии)',(root/'README.md').read_text(),re.M|re.I)
print('PASS: v203 retained XML, no retry resource, icon routing, comic ready/cancel wiring, web reset, prompt, version and clean README (structural)')

# Pet settings hotfix: keep the guarded, confirmed full reset as the last action.
pet=read('SettingsActivity').split('void drawChteicoSettings(){',1)[1].split('void saveInactiveDays(',1)[0]
assert 'Сброс и тестирование' not in pet and 'Сбросить вариант развития' not in pet and 'ChteicoStore.resetBranch(' not in pet
assert pet.count('Полностью сбросить Чтейцо')==1 and pet.count('ChteicoStore.resetPet(this)')==1
last=pet[pet.rindex('if(!ChteicoStore.dead(this)){'):]
assert pet.index('Время напоминаний:')<pet.index('Полностью сбросить Чтейцо')
for x in ['action("Полностью сбросить Чтейцо",R.drawable.ic_download_action_trash','setNegativeButton("Отмена",null)','setPositiveButton("Сбросить"','0xffba4840','resetPet.setTextColor(destructiveColor)','icon.mutate().setTint(destructiveColor)','list.addView(resetPet)']:
 assert x in last,x
assert re.search(r'list\.addView\(resetPet\);\s*}\s*gap\(18\);\s*}\s*$',last)
print('PASS: pet settings last reset action, common red trash and text, confirmation and existing death guard (structural)')
