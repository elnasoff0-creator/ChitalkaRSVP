from pathlib import Path
root=Path(__file__).resolve().parents[1]; j=root/'app/src/main/java/ru/reader/rsvp'
r=(j/'ReaderActivity.java').read_text(); c=(j/'ReaderBookImages.java').read_text(); p=(j/'ReaderPageList.java').read_text(); a=(j/'LongPressFillDrawable.java').read_text(); n=(j/'NavigationActivity.java').read_text(); l=(j/'CoverImageLoader.java').read_text()
assert 'versionCode 23000; versionName \'1.11.230-beta\'' in (root/'app/build.gradle').read_text()
assert 'SEARCH("Поиск",R.drawable.ic_search)' in (j/'ReaderSheets.java').read_text()
assert r.index('bookHeader.addView(cover,coverLp)')<r.index('add(bookHeader,bookTitle)')<r.index('add(bookHeader,meta)')
assert 'if(placement==headerCoverPlacement)continue;' in r and 'inlineImages.resolveInitialCover(this,docUri,bookSession.revision,bookCoverFingerprint)' in r
assert 'reader_cover_resolution_v1:' in c and 'revision+"\\n"+sourceStamp+"\\n"+fingerprint' in c and 'value.equals("none")' in c and 'first.offset!=0' in c
assert 'coverPageResource' in c and 'cover-image' in c and 'epub:type' in c
assert 'CoverLoader.target(app,uri)' in l and 'UI.post(()->{if(identity.equals(target.getTag()))' in l and 'if(cached!=null){display(target,cached,ready);return;}' in l
assert 'rsvpPlayFrame.setOnLongClickListener(v->{jumpToPlaybackPosition();return true;})' in r
jump=r.split('private void jumpToPlaybackPosition(){',1)[1].split('private void togglePlayback()',1)[0]
assert 'positionReaderAtWord(index,viewportNavigationEpoch,0,false,false)' in jump and 'abandonViewportPreview()' in jump and 'stop();' not in jump and 'seek(' not in jump
rsvp=r.split('rsvpPane.setOnTouchListener',1)[1].split('layoutManager=new LinearLayoutManager',1)[0]
assert 'ReaderFullscreen.verticalSwipe' in rsvp and 'setRsvpPanels(swipe==ReaderFullscreen.SHOW_PANELS,true)' in rsvp and 'stop()' not in rsvp and 'togglePlayback()' not in rsvp
assert 'holdFill.event(getWindow().getDecorView(),event)' in n and 'holdFill.clear()' in n
assert all(x in a for x in ['canvas.drawCircle(x,y,radius*fraction,paint)','Math.hypot','getLongPressTimeout()','setDuration(150)','ACTION_CANCEL','ACTION_POINTER_DOWN','ReaderMarginMarksTextView'])
assert 'pages&&p>=0&&p==state.getItemCount()-1' in p and 'illustrationHeight()-1' in p and 'hasUnreadPageContent()' in p
print('PASS: v228 cover cache, header ordering, native hold dispatch, RSVP touch and play return, final-page gate and version contracts')
