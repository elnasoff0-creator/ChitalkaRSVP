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
# Full-width unlabeled page effect selector; existing theme popup and SelectionMark.
settings=s.split('void drawRsvpSettings(){',1)[1].split('private void renderModeSelector',1)[0]
assert settings.count('audioCard(R.drawable.ic_reading_page_turn,')==1
assert 'audioCard(R.drawable.ic_reading_page_turn,"Эффект перелистывания"' not in settings
assert 'new android.widget.Spinner' not in settings
assert 'new ColorPickerUi(this,cardColor()).textSelector(' in settings
assert 'ReaderPageMath.effect(prefs.getInt(ReaderPageMath.EFFECT,ReaderPageMath.REVEAL))' in settings
assert 'position->prefs.edit().putInt(ReaderPageMath.EFFECT,position).apply()' in settings
assert settings.index('addColorRow(pageEffect);')<settings.index('readingSectionDivider();')
assert 'pageEffect.setEnabled(pageToggle.isChecked())' in settings
assert 'pageEffect.setAlpha(enabled?1f:.5f)' in settings
assert 'new LinearLayout.LayoutParams(-1,-2)' in s.split('private void addColorRow(View control)',1)[1].split('\n',1)[0]
c=read('ColorPickerUi')
selector=c.split('View textSelector(',1)[1].split('private void showChoices',1)[0]
assert 'outer.addView(valueView,new LinearLayout.LayoutParams(0,-2,1))' in selector
assert 'outer.addView(arrow,new LinearLayout.LayoutParams(-2,-2))' in selector
# Legacy callers stay text-only; only explicit new callers can choose a vector arrow.
assert 'return textSelector(accessibilityLabel,labels,selected,0,commit)' in selector
assert selector.count('ImageView arrow=new ImageView(c)')==1 and 'if(arrowIcon!=0)' in selector
assert 'swatch(' not in selector and 'text(accessibilityLabel' not in selector
assert 'new Choice(labels[i],0,0,index[0]==i,false,' in selector
assert 'index[0]=choice;commit.accept(choice);refresh.run();' in selector
assert 'showChoices(outer,options,true)' in selector and selector.count('if(!outer.isEnabled())return;')==2
assert 'showChoices(anchor,options,false)' in c and 'else if(!textOnly)item.addView(swatch(choice.color)' in c
assert 'if(choice.selected){item.addView(SelectionMark.view(' in c
print('PASS: full-width text-only effect dropdown, standard checkmark, persistent selection, disabled state and no duplicate icon/title (source contracts)')
assert 'capturePair(direction)' in p and 'ReaderPageMath.commit(' in p and 'ACTION_CANCEL' in p
assert 'ReaderPageMath.CURL' in p and 'ReaderPageMath.SLIDE' in p
assert 'readerSleepClock.tick(reading)' in r and 'transferSleepMode(previousMode,next)' in r
assert 'if(mode!=NORMAL){stop();saveLight(true);}' in r and 'Время чтения закончилось' in r
assert 'bottomBar.addView(toolbarSleepAction' in r and 'timerLp.rightMargin=dp(2)' in r
assert 'SleepTimerSheet.open(this,false' in r and 'ReaderSleepNotice.consume' in r
assert 'ReaderSleepNotice.publish' in read('AudioPlaybackService') and 'ReaderSleepNotice.publish' in read('EdgePlaybackService')
assert 'finishSleepAtChapterEnd' in read('EdgeStreamingService')
loader=read('ScreenLoadingIndicator');assert 'LoadingPlayIcon.ring' in loader and 'Gravity.CENTER' in loader and 'onDetachedFromWindow' in loader and 'getWindowVisibility()' in loader
for cls in ['ReaderActivity','ComicReaderActivity','DownloadActivity','RanobesBookActivity','RanobeLibBookActivity','MangaLibSearchActivity','RanobesSearchActivity','RanobeLibSearchActivity','KvuheSearchActivity','KvuheSeriesActivity','UrlImportActivity']:
 assert 'ScreenLoadingIndicator' in read(cls),cls
ET.parse(root/'app/src/main/res/drawable/ic_reading_page_turn.xml')
assert "versionName '1.11.243-beta'" in (root/'app/build.gradle').read_text()
print('PASS: v222 source contracts, forced feed, page effects, timer integration, loading lifecycle and vector resource')
