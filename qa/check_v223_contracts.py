from pathlib import Path
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'
r=(j/'ReaderActivity.java').read_text(); s=(j/'SettingsActivity.java').read_text(); policy=(j/'ReaderScrollControls.java').read_text()
settings=s.split('void drawRsvpSettings(){',1)[1].split('private void renderModeSelector',1)[0]
assert settings.index('header("Скрывать при прокрутке")') < settings.index('settingSwitch("Кнопку воспроизведения",ReaderScrollControls.HIDE_PLAY,false)') < settings.index('settingSwitch("Кнопку таймера сна",ReaderScrollControls.HIDE_SLEEP,false)') < settings.index('readingSectionDivider();')
for key in ('HIDE_PLAY','HIDE_SLEEP'):
    assert f'prefs.getBoolean(ReaderScrollControls.{key},false)' in r
assert 'prefs.edit().putBoolean(key,enabled).apply()' in s.split('private void settingSwitch(',1)[1].split('private void ',1)[0]
assert 'timerLp.rightMargin=dp(2);bottomBar.addView(toolbarSleepAction,timerLp)' in r
assert 'lowerWpm.rightMargin=dp(51);bottomBar.addView(toolbarWpm,lowerWpm)' in r
layout=r.split('private void layoutBottomTimer(){',1)[1].split('private void ',1)[0]
assert 'int margin=dp(2)' in layout and 'int speedMargin=side+dp(7)' in layout and 'mode==' not in layout
assert 'bottomBar.addView(controls,new FrameLayout.LayoutParams(dp(70),dp(70),Gravity.CENTER))' in r
for width in range(240,1601):
    # Same dp geometry at mdpi: right pair does not overlap center button.
    available=width-16; side=max(32,min(44,(available//2-35-7)//2))
    assert 32<=side<=44
    timer_right=available-2;timer_left=timer_right-side
    speed_right=available-side-7;speed_left=speed_right-side
    assert timer_left-speed_right==5 and speed_left>=available/2+35-1
assert 'setScrollControlsHidden(!show);' in r.split('private void setToolbarExpanded(boolean show){',1)[1].split('private void ',1)[0]
assert 'ReaderScrollControls.manualMovement(userScrolling,restoringScroll,dy,dp(1))' in r
assert 'setToolbarExpanded(dy<0)' in r and 'setScrollControlsHidden(dy>0)' in r
assert 'if(state==RecyclerView.SCROLL_STATE_DRAGGING)userScrolling=true;' in r
assert 'if(textList!=null&&textList.previewing())return;' in r
vis=r.split('private void applyScrollControlsVisibility(){',1)[1].split('private void ',1)[0]
assert 'boolean available=mode!=NORMAL&&liveTranslation==null;' in vis
assert 'ReaderScrollControls.visible(hidePlayOnScroll,scrollControlsHidden)' in vis and 'ReaderScrollControls.visible(hideSleepOnScroll,scrollControlsHidden)' in vis
assert 'controls.setVisibility(' in vis and 'toolbarSleepAction.setVisibility(' in vis
assert r.count('controls.setVisibility(')==1 and r.count('toolbarSleepAction.setVisibility(')==1
for method in ('private void updateModeUI(){','private void applyFullscreenUi(){','@Override protected void onResume(){','void liveChrome(ReaderLiveTranslation live){'):
    assert 'applyScrollControlsVisibility();' in r.split(method,1)[1].split('\n    }',1)[0],method
assert 'scrollControlsHidden=false;' in r.split('private void setMode(int next){',1)[1].split('\n    }',1)[0]
assert 'setScrollControlsHidden(false);' in r.split('private void changeReaderView(boolean pages){',1)[1].split('\n    }',1)[0]
assert 'versionCode 22500; versionName \'1.11.225-beta\'' in (root/'app/build.gradle').read_text()
print('PASS: independent switches and preference reload, rightmost timer, centered play, 1361 widths, scroll/mode/translation wiring and no unconditional visibility reset (source contracts)')
