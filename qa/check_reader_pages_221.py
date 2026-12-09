from pathlib import Path
root=Path(__file__).resolve().parents[1];j=root/'app/src/main/java/ru/reader/rsvp'
read=lambda n:(j/(n+'.java')).read_text()
r=read('ReaderActivity');s=read('SettingsActivity');p=read('ReaderPageList');l=read('ReaderLiveTranslation')
assert 'versionCode 22900; versionName \'1.11.229-beta\'' in (root/'app/build.gradle').read_text()
toolbar_actions = [
    'toolbar.addView(icon(R.drawable.ic_menu_lines,v->UniversalDrawer.show(this))',
    'toolbar.addView(toolbarModeAction,1,toolbarModeLp)',
    'toolbar.addView(toolbarViewAction,2,viewModeLp)',
    'toolbar.addView(cursorScrollAction,3,cursorScrollLp)',
]
assert all(r.count(action)==1 for action in toolbar_actions)
assert [r.index(action) for action in toolbar_actions] == sorted(r.index(action) for action in toolbar_actions)
assert 'toolbarViewAction,1,' not in r and 'toolbarModeAction,2,' not in r
assert 'UiNavigationSheet.showComicModes(this,viewPages?0:1' in r
assert s.index('audioCard(R.drawable.ic_reading_page_turn,"Анимация перелистывания"')<s.index('readingSectionDivider();')
assert 'prefs.getBoolean(ReaderPageMath.MODE,false)' in r and 'prefs.getBoolean(ReaderPageMath.ANIMATE,true)' in r
assert 'if(!pages)return super.dispatchTouchEvent(event);' in p and 'if(!pages){super.dispatchDraw(canvas);return;}' in p
assert 'ReaderInlineFrame.shift(text,line)' in p and 'pageBottom()' in p and 'canvas.clipRect' in p
assert 'history.addLast(movement)' in p and 'history.removeLast()' in p and 'if(animation&&' in p
assert 'card.setTag(ReaderPageList.INLINE_GESTURE)' in r and 'inlineGesture&&dx>0' in p
assert 'if(viewPages){followReaderPage(explicitReturn);return;}' in r and 'textList.turn(1,false)' in r
assert 'ReaderPageMath.POSITION+docUri' in r and 'savedPage>=0' in r and 'readerOffset(destination-innerCenter)' in r
for block in ['changeReaderView(boolean pages)','beginPageBrowse()','finishPageBrowse(boolean moved)','followReaderPage(boolean explicit)']:
 # methods deliberately do not assign index or send speech seeks.
 part=r.split('private void '+block,1)[1].split('    private void ',1)[0]
 assert 'selectTtsWord(' not in part and 'ttsPlayer.seek' not in part and 'ttsStreamer.seek' not in part
assert 'top-list.getPaddingTop()' in l and 'list instanceof ReaderPageList' in l
print('PASS: toolbar order, shared animation preference, measured geometry, no speech seek on page turn, live translation and version 22900')
