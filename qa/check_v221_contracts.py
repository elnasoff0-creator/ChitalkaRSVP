from pathlib import Path
import re,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1];j=root/'app/src/main/java/ru/reader/rsvp';read=lambda n:(j/(n+'.java')).read_text()
s=read('SettingsActivity');r=read('ReaderActivity');m=read('MainActivity');f=read('ReaderFontLibrary')
assert 'Исходное начертание' not in s and 'DEFAULT_WEIGHT=304' in read('ReaderFontWeight')
for x in ['getInt("size",34)','getInt("font",0)','getInt("reading_line_spacing_percent",50)']:assert x in s and x in r,x
assert 'getInt("size", 34)' in m and 'getInt("font", 0)' in m
assert 'readerWeight(stored)' in f and 'if(stored!=w)' in f
assert 'spacing.setMax(150)' in s and 'NumericSettingInput.bind(lineLabel,spacing,"Межстрочный интервал",50,1,100)' in s
assert s.count('NumericSettingInput.bind(')==9 and 'NumericSettingInput.attach(sizeValue' in s
assert 'NumericSettingInput.attach(value' in read('TtsWpm')
assert 'toggle.setText(enabled?"Включена":"Выключена")' in s and 'toggle.setText(checked?"Включена":"Выключена")' in s
b=s.split('void drawSpeedReadingSettings(){',1)[1].split('void addFocusSwitch',1)[0]
assert b.index('Точка фокусировки')<b.index('Линии фокусировки')<b.index('new FocusLinesView')<b.index('Выбранное слово на паузе')
assert 'rsvpPreviewLines.configure' in s and 'updateRsvpPreview();' in b and 'new FocusLinesView(this)' in r
assert 'cursorPreview=highlightPreview' in s and 'updateCursorPreview()' in s and 'Он продолжил чтение с прежнего места.' in s
assert 'case SEARCH:showBookSearch()' in r and 'case TRANSLATE:showTranslationMenu()' in r and 'case DOWNLOAD:' in r
assert 'UiNavigationSheet.showActionSheet(this,"Перевод"' in r and 'UiNavigationSheet.showActionSheet(this,"Перевод · "' in r
assert 'DialogSwipeRouter.install(dialog,top)' in read('SwipeDialogs') and 'ACTION_CANCEL' in read('DialogSwipeRouter') and 'original.dispatchTouchEvent(cancel)' in read('DialogSwipeRouter')
assert 'if(event.getActionMasked()==MotionEvent.ACTION_DOWN){begin(event);return true;}' in read('SheetDragLayout') and 'v instanceof android.widget.SeekBar' in read('SheetDragLayout')
comic=read('ComicChapterPull');icon=ET.parse(root/'app/src/main/res/drawable/ic_comic_pull_chevrons.xml').getroot();path=icon.find('path').attrib['{http://schemas.android.com/apk/res/android}pathData']
assert path in comic and "translate(-50%,-50%)" in comic and 'parts[3].children[0].style.width=pct' in comic and 'rotation=dir===1?-90:90' in comic
print('PASS: v221 typography, numeric UI, shared focus geometry, cursor preview, swipe routing, translation action order, comic indicator (source contracts)')
