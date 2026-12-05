from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1];j=root/'app/src/main/java/ru/reader/rsvp';read=lambda n:(j/(n+'.java')).read_text()
settings=read('SettingsActivity');stream=read('EdgeStreamingService');player=read('EdgePlaybackService');bulk=read('EdgeFullBookService');archive=read('EdgeChapterArchive');main=read('MainActivity')
assert 'if(ChteicoStore.developerUnlocked(this))' in settings and 'EdgeReadestPolicy.ENABLE,false' in settings and 'EdgeReadestPolicy.TRIM,false' in settings and 'trim.setEnabled(on)' in settings
assert 'requestedExperiment()' in stream and 'return clip.trim?options.withoutPauseRules():options' in stream
assert 'EdgeSpeechLayout.sentences()' in bulk and 'EdgeReadestAudio.annotate' in bulk and 'job.voice,"+0%"' in bulk and 'EdgeReadestPolicy.ENABLE' not in bulk
assert 'EdgeReadestChapterPlan.mix' in stream and 'saved.state(chapter)==0' in stream and 'EdgeReadestChapterPlan.remember' in archive
assert 'if(!clip.trim&&(foreground||warmup||ahead))' in stream and 'EdgeReadestAudio.prepare' in stream and 'pcmPending>=4' in stream
assert 'EdgeReadestPolicy.sourceTime' in player and 'EdgeReadestPolicy.playbackTime' in player and 'fallbackPrepared' in player and 'releasePrepared' in player
assert 'PCM_LIMIT' in read('EdgeReadestAudio') and 'DISK_LIMIT' in read('EdgeReadestAudio')
assert 'LibTitleSlug.fromLink(input,true)' in read('RanobeLibApi') and 'LibTitleSlug.fromLink(input,false)' in read('MangaLibApi') and 'LibTitleSlug.folder' in read('RanobeLibStorage') and 'LibTitleSlug.folder' in read('MangaLibStorage')
assert 'ReaderFontLibrary.WEIGHT' in settings and 'fontWeight.setMax(6)' in settings and 'Typeface.create(base,w,base.isItalic())' in read('ReaderFontLibrary')
assert 'ReaderFontLibrary.appearanceKey' in read('ReaderActivity') and 'ReaderFontLibrary.rsvp' in read('ReaderActivity')
assert main.count('=resumeTitle(')==3 and main.count('resumeProgress(')==4 and 'text(title,15,true)' in main and 'v.setLines(2)' in main and 'TextUtils.TruncateAt.END' in main and 'Поз.' not in main
assert main.count('.replace("Страница ","Стр. ").replace("Стр ","Стр. ")')==2
ET.parse(root/'app/src/main/res/drawable/ic_reading_font_weight.xml')
assert "versionCode 21700; versionName '1.11.217-beta'" in (root/'app/build.gradle').read_text()
print('PASS: 217 developer routing, chapter download route, raw/WAV lifecycle, long URL, typography, MainActivity templates, icon (static contracts; device validation pending)')
