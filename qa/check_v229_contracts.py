from pathlib import Path
root=Path(__file__).resolve().parents[1]; j=root/'app/src/main/java/ru/reader/rsvp'
r=(j/'ReaderActivity.java').read_text(); m=(j/'MainActivity.java').read_text(); h=(j/'LongPressFillDrawable.java').read_text()
assert 'versionCode 23000; versionName \'1.11.230-beta\'' in (root/'app/build.gradle').read_text()
assert 'alignTocPreview(' not in r and 'restoreIllustrationPosition(' not in r
assert 'positionController.owns(epoch,token)' in r and 'positionController.finish(epoch,token)' in r
assert 'positionController.blocksDraw(viewportNavigationEpoch,SystemClock.uptimeMillis())' in r
assert 'observer.removeOnPreDrawListener(gate)' in r
assert 'initialPositionDeadline=SystemClock.uptimeMillis()+900' in r and 'SystemClock.uptimeMillis(),1400' in r
assert 'loadSerial==bookLoadSerial)prepareBookImages(session)' in r and 'prepareBookImages(session);},350' not in r
assert 'ready!=inlineImages' in r and 'initialPositionPending&&positionController.blocksDraw' in r
assert 'int[] visibleLine=wordLineBounds(word)' in r and 'alignPosition(target,epoch,token,0,screenY,false,true)' in r
assert 'ReaderPositionController.fullyVisible(line[0],line[1]' in r and 'lines.getLineBottom(line)' in r
assert 'ReaderInlineFrame.shift(value,line)' in r and 'readerOffset(destination-innerCenter)' in r
assert 'if(viewPages&&!isActiveWordVisible())positionReaderAtWord(index,viewportNavigationEpoch,0,false,false)' in r
assert 'browseToWord(word,true)' in r and 'browseToWord(word,false)' in r
assert 'if(mode==CURSOR&&playing||mode==TTS&&ttsCurrentlyPlaying())browseToWord(target)' in r
assert 'if(mode==CURSOR&&cursorFollows()&&playing)stop();' not in r
for a,b in [('private void beginPageBrowse()','private void finishPageBrowse'),('private void browseToWord(int word,boolean chapter)','private int visiblePageWord()')]:
 block=r.split(a,1)[1].split(b,1)[0];assert 'playing)stop()' not in block and 'followSuspended=true' in block
jump=r.split('private void jumpToPlaybackPosition()',1)[1].split('private void togglePlayback()',1)[0]
assert 'stop();' not in jump and 'seek(' not in jump and 'positionReaderAtWord(index,viewportNavigationEpoch,0,false,false)' in jump
assert 'textList.smoothScrollBy(0,remaining)' not in r
assert 'bindResumeHold(recentCard,v->audioMenu(lastBook,v))' in m
assert 'bindResumeHold(card,v->bookMenu(m,v))' in m and 'bindResumeHold(card,v->comicMenu(recent,v))' in m
hold=m.split('private void bindResumeHold(',1)[1].split('private TextView addResumeButton',1)[0]
assert 'MenuEditPrefs.longPress(this))enterHomeEditing();else menu.onClick(v)' in hold and 'return true;' in hold
assert 'if(!MenuEditPrefs.longPress(this))' in m and 'target==null||!target.isLongClickable()' in h
assert 'RBI6' in (j/'ReaderBookCache.java').read_text()
print('PASS: v229 navigation, startup gate, image anchor, page line, cursor, resume-card routing and retained cache source contracts')
