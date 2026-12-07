from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'; read=lambda n:(j/(n+'.java')).read_text()
r=read('ReaderActivity'); p=read('ReaderPageList'); s=read('SettingsActivity'); math=read('ReaderPageMath')
assert 'effectivePages(preferredPages,mode)' in r and 'mode!=3' in math
assert 'toolbarViewAction.setVisibility(mode==TTS?View.GONE:View.VISIBLE)' in r
assert 'mode==CURSOR&&!viewPages?View.VISIBLE:View.GONE' in r and 'return viewPages||cursorAutoScroll' in r
assert '"Сдвиг","Раскрытие","Загиб страницы"' in s and 'pageEffect.setEnabled(enabled)' in s
assert s.index('audioCard(R.drawable.ic_reading_page_turn')<s.index('void drawSpeedReadingSettings')
assert 'capturePair(direction)' in p and 'ReaderPageMath.commit(' in p and 'ACTION_CANCEL' in p
assert 'ReaderPageMath.CURL' in p and 'ReaderPageMath.SLIDE' in p
assert 'readerSleepClock.tick(reading)' in r and 'transferSleepMode(previousMode,next)' in r
assert 'if(mode!=NORMAL){stop();saveLight(true);}' in r and 'Время чтения закончилось' in r
assert 'bottomBar.addView(toolbarSleepAction' in r and 'mode==NORMAL?dp(2)' in r
assert 'SleepTimerSheet.open(this,false' in r and 'ReaderSleepNotice.consume' in r
assert 'ReaderSleepNotice.publish' in read('AudioPlaybackService') and 'ReaderSleepNotice.publish' in read('EdgePlaybackService')
assert 'finishSleepAtChapterEnd' in read('EdgeStreamingService')
loader=read('ScreenLoadingIndicator');assert 'LoadingPlayIcon.ring' in loader and 'Gravity.CENTER' in loader and 'onDetachedFromWindow' in loader and 'getWindowVisibility()' in loader
for cls in ['ReaderActivity','ComicReaderActivity','DownloadActivity','RanobesBookActivity','RanobeLibBookActivity','MangaLibSearchActivity','RanobesSearchActivity','RanobeLibSearchActivity','KvuheSearchActivity','KvuheSeriesActivity','UrlImportActivity']:
 assert 'ScreenLoadingIndicator' in read(cls),cls
ET.parse(root/'app/src/main/res/drawable/ic_reading_page_turn.xml')
assert "versionName '1.11.222-beta'" in (root/'app/build.gradle').read_text()
print('PASS: v222 source contracts, forced feed, page effects, timer integration, loading lifecycle and vector resource')
