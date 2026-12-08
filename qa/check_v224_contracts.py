from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'; read=lambda n:(j/(n+'.java')).read_text()
r=read('ReaderActivity'); p=read('ReaderPageList'); s=read('SettingsActivity'); bars=read('SafeSystemBars'); menu=read('ReaderSheets')
assert "versionCode 22800; versionName '1.11.228-beta'" in (root/'app/build.gradle').read_text()
assert 'prefs.getBoolean(ReaderFullscreen.ENABLED,false)' in r and 'prefs.getBoolean(ReaderFullscreen.ENABLED,false)' in s
assert 'prefs.edit().putBoolean(ReaderFullscreen.ENABLED,enabled).apply()' in s
assert 'prefs.edit().putBoolean(ReaderFullscreen.ENABLED,preferredFullscreen).apply()' in r
assert 'case FULLSCREEN:togglePageFullscreen();' in r and 'a==Action.FULLSCREEN&&(!pages||tts)' in menu
assert 'Выйти из полноэкранного режима' in menu and 'R.drawable.ic_reader_fullscreen_exit' in menu
assert 'pages&&!fullscreen?ReaderPageMath.inset(topInset,getHeight()):0' in p and 'pages&&!fullscreen?ReaderPageMath.inset(bottomInset,getHeight()):0' in p
assert 'fullscreen=enabled;stopScroll();resetPages();updateInsets();invalidate();' in p
sync=r.split('private void syncPageFullscreen(boolean preserveAnchor){',1)[1].split('private void setFullscreenPanels',1)[0]
assert 'if(target==fullscreenPagesActive)return;' in sync and 'textList.configureFullscreen(target)' in sync and 'applySystemBars(target)' in sync
assert 'visiblePageWord()' in sync and 'layoutManager.scrollToPositionWithOffset(row,relative)' in sync and 'list.getWidth()!=oldWidth' in sync
assert 'positionReaderAtWord(' in sync and 'viewportNavigationEpoch' in sync and 'prefs.edit().putInt(ReaderPageMath.POSITION+docUri,anchor)' in sync
assert 'index=' not in sync and '.seek(' not in sync
chrome=r.split('private void setFullscreenPanels(boolean shown,boolean animated){',1)[1].split('private void applyFullscreenUi',1)[0]
for forbidden in ['setPadding(', 'configureFullscreen(', 'setLayoutParams(', 'notifyDataSetChanged(', 'positionReaderAtWord(', 'applySystemBars(', 'resetPages(', 'scrollToPosition']:
    assert forbidden not in chrome, forbidden
assert 'setFullscreenOverlay(toolbarStack,shown,animated)' in chrome and 'setFullscreenOverlay(bottomBar,shown,animated)' in chrome
assert 'setDuration(180)' in chrome and 'ValueAnimator.areAnimatorsEnabled()' in chrome
assert 'WindowInsetsCompat.Type.displayCutout()' in bars and 'getInsetsIgnoringVisibility(mask)' in bars
assert 'BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE' in bars and 'controller.hide(WindowInsetsCompat.Type.systemBars())' in bars and 'controller.show(WindowInsetsCompat.Type.systemBars())' in bars
assert 'if(hasFocus&&fullscreenPagesActive&&!readerWasPaused)applySystemBars(true)' in r
assert 'save();stop();applySystemBars(fullscreenPagesActive);super.onPause();' in r and 'stop();applySystemBars(false);super.onDestroy();' in r
assert 'boolean fullscreenTap=false;' in r and 'if(fullscreenTap){setFullscreenPanels(!fullscreenPanelsShown,true);return true;}' in r
texttap=r.split('private boolean handleTextTap(',1)[1].split('private class ChunkAdapter',1)[0]
assert texttap.index('if(selectionFrom>=0)')<texttap.index('if(fullscreenTap)') and texttap.index('showNoteChoices')<texttap.index('if(fullscreenTap)')
assert 'interactiveDown=fullscreen&&interactiveAt' in p and 'ReaderFullscreen.shortTap(' in p and 'host.onPageTap' in p
assert 'if(!fullscreenPagesActive&&ReaderScrollControls.manualMovement(' in r
assert 'fullscreenPagesActive||mode==RSVP&&playing||ReaderScrollControls.visible(hidePlayOnScroll,scrollControlsHidden)' in r
assert 'fullscreenPagesActive||mode==RSVP&&playing||ReaderScrollControls.visible(hideSleepOnScroll,scrollControlsHidden)' in r
assert 'syncPageFullscreen(true);applyFullscreenUi();applySystemBars(fullscreenPagesActive)' in r
assert 'if(viewPages){labels.add(fullscreenPagesActive?' in r
assert 'if(fullscreenPagesActive&&!fullscreenPanelsShown&&selectionFrom<0)' in r
ns='{http://schemas.android.com/apk/res/android}'
paths=[]
for name in ['ic_reader_fullscreen','ic_reader_fullscreen_exit']:
    vector=ET.parse(root/'app/src/main/res/drawable'/f'{name}.xml').getroot()
    assert vector.tag=='vector' and vector.attrib[ns+'width']=='24dp' and vector.attrib[ns+'height']=='24dp'
    paths.append(vector.find('path').attrib[ns+'pathData'])
assert paths[0]!=paths[1]
for xml in (root/'app/src/main').rglob('*.xml'):ET.parse(xml)
print('PASS: v224 source wiring, full page geometry, stable transient panels, cutout/system bar lifecycle, menu, text tap priority, previous scroll switches, and XML resources')
