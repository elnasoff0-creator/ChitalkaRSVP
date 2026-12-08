from pathlib import Path
import hashlib,json,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]; j=root/'app/src/main/java/ru/reader/rsvp'; read=lambda n:(j/(n+'.java')).read_text()
a=read('ReaderActivity');c=read('EdgeVoiceCatalog');e=read('EdgeSpeechEngine')
assert 'EdgeVoiceCatalog.show(this,voice->' in a and 'ttsStreamer.choose(voice,null)' in a
assert 'String[] names={"Светлана","Дмитрий"}' not in a
for x in ['voices/list?trustedclienttoken=','EdgeToken.generate(EdgeServerClock.adjustedEpochSeconds())','call.enqueue','MAX_JSON','TTL','catalogCall.cancel()','EdgeVoiceList.merge','Недавние','Русские голоса','Многоязычные голоса','Доступность не проверена','EdgeVoiceList.PREVIEW_TEXT','EdgeSpeechQueue.PREFETCH','prepareAsync()','MediaDataSource','previewRequest.cancel()','generation!=previewGeneration','setOnDismissListener','WordBoundary']:
    assert x in c,x
assert 'File.createTempFile' not in c and 'FileOutputStream' not in c
assert 'xml:lang=\'ru-RU\'' in e
for name in ['EdgeStreamingService','EdgeChapterDownloadsActivity','UnifiedDownloadManagerActivity','EdgeDictionaryActivity','EdgeDictionaryRuleDialog']:
    assert 'edge_voice' in read(name),name
assert 'job.voice' in read('EdgeFullBookService') and 'voice' in read('EdgeBookStorage').split('public static String key(',1)[1]
# A voice switch must not invalidate original audio keys or delete permanent files.
assert 'sha256(historicalNamespace+"\\n"+voice+' in read('EdgeBookStorage')
assert 'publishReadestIfMissing' in read('EdgeChapterArchive')
manifest=json.loads((root/'qa/icon-sha256-v220.json').read_text());assert len(manifest)==5
for name,h in manifest.items():
    p=root/'app/src/main/res/drawable'/name;assert hashlib.sha256(p.read_bytes()).hexdigest()==h,name
    el=ET.parse(p).getroot();assert el.tag=='vector' and len(el.findall('path'))>=1
assert 'versionCode 22700' in (root/'app/build.gradle').read_text()
print('PASS: v220 picker, background catalog, preview lifecycle, existing voice routing, five exact replacement vectors')
