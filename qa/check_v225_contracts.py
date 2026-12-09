from pathlib import Path
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'
r=(j/'ReaderActivity.java').read_text(); p=(j/'ReaderPageList.java').read_text(); s=(j/'SettingsActivity.java').read_text(); policy=(j/'ReaderFullscreen.java').read_text()
assert "versionCode 23000; versionName '1.11.230-beta'" in (root/'app/build.gradle').read_text()
assert 'if(mode!=0||width<=0' in policy
assert 'mode==2||mode==1&&!playing' in policy
assert 'dy<0?HIDE_PANELS:SHOW_PANELS' in policy
assert 'Math.abs(dy)<Math.abs(dx)*1.25f' in policy
assert 'verticalControlsDown=tracking&&fullscreen&&!inlineGesture&&host.pageVerticalControls()' in p
swipe=p.split('if(action==MotionEvent.ACTION_UP&&verticalControlsDown',1)[1].split('        if(captured){',1)[0]
assert 'fullscreen&&!invalidPointer&&host.mayTurn()&&host.pageVerticalControls()' in swipe
assert 'Math.max(slop,dp(48))' in swipe and 'MotionEvent.ACTION_CANCEL' in swipe
assert 'captured=false;tracking=false;recycleVelocity();cancelAnimation();' in swipe
assert 'host.onPageVerticalSwipe(chrome==ReaderFullscreen.SHOW_PANELS);return true;' in swipe
assert 'commitTurn(' not in swipe and 'resetPages(' not in swipe and 'scrollBy(' not in swipe
assert 'public boolean pageVerticalControls(){return fullscreenSwipeAllowed();}' in r
assert 'public void onPageVerticalSwipe(boolean show){if(fullscreenSwipeAllowed())setFullscreenPanels(show,true);}' in r
allowed=r.split('private boolean fullscreenSwipeAllowed(){',1)[1].split('}',1)[0]
assert 'fullscreenPagesActive&&ReaderFullscreen.swipeControls(mode,playing)&&!translationOpening&&!selectionDragging&&selectionFrom<0' in allowed
assert 'ReaderFullscreen.tapZone(mode,selecting' in r
assert 'if(tapped<0||!selectingWord)return true;' in r and 'else index=tapped;' in r
assert 'mode==RSVP&&playing' in r and 'if(!fullscreenPagesActive&&ReaderScrollControls.manualMovement(' in r
assert 'Свайп пальцем снизу вверх скрывает панели, сверху вниз показывает' in r
assert 'Курсор и Скорочтение: свайп пальцем снизу вверх скрывает панели, сверху вниз показывает.' in s
assert 'bash qa/test_225.sh' in (root/'.github/workflows/release.yml').read_text()
print('PASS: v225 normal taps, swipe directions and gating, child cancellation, selection priority, no page reflow, settings hints and CI wiring')
