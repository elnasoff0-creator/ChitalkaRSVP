"""Static source wiring checks. Not a substitute for Android compilation or UI QA."""
from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]; j=root/'app/src/main/java/ru/reader/rsvp'
read=lambda n:(j/(n+'.java')).read_text()
r=read('ReaderActivity'); p=read('ReaderLiveTranslation'); links=read('TranslationLinks'); store=read('InlineTranslationStore'); menu=read('PalettePopupMenu'); sheet=read('UiNavigationSheet')
assert 'new ReaderLiveTranslation' in r and 'ProgressiveTranslationActivity' not in r and 'activeTranslationDialog' not in r and 'ProgressDialog' not in r.split('private Thread translationWorker;',1)[1].split('private int selectedStartChar()',1)[0]
assert 'TranslationManager.cached' in p and 'this::publish' in p and 'notifyItemChanged' in p and 'cancelled.set(true)' in p
assert 'InlineTranslationStore.save' in r and 'inlineLive' in r and 'inlineTasks.get(item.id)==token' in r and 'task.set(true)' in r
assert 'holder.before.addView(chapterTranslationCard(card))' in r and 'holder.inlineFrame.replace(inserts)' in r and 'body.substring(c.startChar,c.endChar)' in r
assert 'setTextIsSelectable(true)' not in r and 'menu.getMenu().add("Удалить")' in r
assert 'TranslationLinks.recordVariant' in r and 'TranslationLinks.migrateLibrary' in read('MainActivity') and 'TranslationLinks.resume(this,uriString)' in read('MainActivity')
assert 'records.remove(u)' in links and 'sourceAvailable(c,e.source)' in links and 'translation_library_backup_v214' in links
assert 'persistForTranslation' in read('TranslatedBookSession') and 'TranslationLinks.entry(ctx,uri)' in read('CoverLoader') and 'TranslationLinks.canonical' in read('CoverImageLoader')
assert 'TranslationProtocol.key' in read('TranslationManager') and 'Partial partial' in read('TranslationManager')
assert 'CompactActionMenu.scroll' in sheet and 'CompactActionMenu.scroll' in menu and 'new AnchoredActionDialog' in sheet and 'new AnchoredActionDialog' in menu and 'card.attachAnchored(this,next.below)' in read('AnchoredActionDialog')
assert 'ROW=48' in read('CompactActionMenu') and 'MAX_HEIGHT' not in read('CompactActionMenu')
assert 'case "Удалить":' in menu and 'ic_download_action_trash' in menu
assert 'new PopupMenu(' not in ''.join(f.read_text() for f in j.glob('*.java'))
assert 'versionCode 21800' in (root/'app/build.gradle').read_text() and "versionName '1.11.218-beta'" in (root/'app/build.gradle').read_text()
assert '.ProgressiveTranslationActivity' not in (root/'app/src/main/AndroidManifest.xml').read_text()
for f in (root/'app/src/main').rglob('*.xml'):ET.parse(f)
print('PASS: v214 progressive UI, isolated inline annotations, canonical library migration, shared cover, compact scrollable menus, manifest and XML (source contracts)')
