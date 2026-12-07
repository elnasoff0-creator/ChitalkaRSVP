from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
p=root/'app/src/main/java/ru/reader/rsvp'
read=lambda name:(p/name).read_text()
gradle=(root/'app/build.gradle').read_text();assert 'versionCode 22200' in gradle and "versionName '1.11.222-beta'" in gradle and 'minSdk 24' in gradle and 'mlkit' not in gradle.lower()
manifest=(root/'app/src/main/AndroidManifest.xml').read_text();assert '.TranslationSettingsActivity' in manifest and '.SelectionMenuEditorActivity' in manifest
for name in p.glob('*.java'):assert 'com.google.mlkit' not in name.read_text(),name
assert 'SelectionMenuStore.load(this)' in read('ReaderActivity.java') and 'if(visible==0)return;' in read('ReaderActivity.java')
assert 'ItemTouchHelper' in read('SelectionMenuEditorActivity.java') and 'SelectionMenuStore.save' in read('SelectionMenuEditorActivity.java')
assert 'TranslationManager.translate' in read('RanobesTranslate.java') and 'job.translator' in read('RanobesDownloadWorker.java') and '.source' in read('RanobesDownloadWorker.java')
assert 'TranslationManager.translate' in read('ReaderActivity.java') and 'new ReaderLiveTranslation' in read('ReaderActivity.java') and 'TranslatedBookSession.build' in read('ReaderLiveTranslation.java')
assert 'TranslationProtocol.key' in read('TranslationManager.java') and 'lane.blocked' in read('TranslationManager.java')
assert 'EdgeDurationCache.get' in read('EdgeStreamingService.java') and 'EdgeSpeechLayout.liveForFolder' in read('EdgeStreamingService.java') and 'EdgeLiveBuffer' in read('EdgeStreamingService.java')
assert 'return forFolder(folder)' in read('EdgeSpeechLayout.java') and 'EdgeSpeechLayout.sentences()' in read('EdgeFullBookService.java')
assert 'Math.min(5f' in read('EdgePlaybackService.java') or 'Math.min(5.0f' in read('EdgePlaybackService.java')
for f in (root/'app/src/main').rglob('*.xml'):ET.parse(f)
print('PASS: v213 routes, no ML Kit, menu, common translation, live/bulk Edge layout, XML (static only)')
