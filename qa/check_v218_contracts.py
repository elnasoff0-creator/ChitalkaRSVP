from pathlib import Path
root=Path(__file__).resolve().parents[1]; j=root/'app/src/main/java/ru/reader/rsvp'; read=lambda n:(j/(n+'.java')).read_text()
s=read('SettingsActivity'); st=read('EdgeStreamingService'); a=read('EdgeChapterArchive'); b=read('EdgeSavedFilesBrowser'); font=read('ReaderFontLibrary')
audio=s.split('void drawAudioSettings(){',1)[1].split('private void backupTtsSettingRow()',1)[0]
assert 'EdgeReadestPolicy.TRIM,false' in audio and 'developerUnlocked' not in audio and 'Архитектура Readest' not in audio
assert 'EdgeReadestPolicy.playbackMode' in st and 'if(experiment==2)trim.addAll(readest)' in st
assert 'return clip.readest?options.withoutPauseRules():options' in st and 'groupingOptions.withoutPauseRules()' in st
assert 'EdgeArchiveLayoutIndex.readestChapters(saved,chapterCount)' in st
pub=st.split('private void scheduleReadestPublication(',1)[1].split('private void saveOverride(',1)[0]
assert 'work(chapterWriter,uri' in pub and 'EdgeReadestAudio.annotate' in pub and 'publishReadestIfMissing' in pub and 'result.skipSynthesis()' in pub
assert pub.index('words.length()==0')<pub.index('EdgeReadestAudio.annotate')<pub.index('publishReadestIfMissing')
assert 'if(part.readest)continue' not in st and 'scheduleReadestPublication(current,false)' in st and 'scheduleReadestPublication(clip,true)' in st
assert 'chapterPresent(c,uri,title,number)' in a and 'if(complete)return true;' in a and 'mergedPresent(c,doc,index)' in a and 'publishReadestIfMissing' in a
assert 'ReaderFontWeight.MAX_STEP' in s and 'ReaderFontWeight.axisValue' in font and 'sans-serif-thin' in font and 'faces.clear()' in font
assert 'putExtra("edge_uri",item.bookUri)' in read('DownloadActivity') and 'new EdgeSavedFilesBrowser' in read('EdgeFileExplorerActivity')
assert 'EdgeChapterArchive.browseChapters' in b and 'EdgeBookStorage.bookFolder' in b and 'MediaPlayer' in b and 'ACTION_CREATE_DOCUMENT' in b and 'sameDocument' in b
clear=b.split('private void clearCache(){',1)[1].split('private void toast',1)[0]
assert 'DownloadOperationCoordinator.run' in clear and 'EdgeBookStorage.booksRoot' in clear and 'deleteSavedBook' not in clear and 'deleteChapter' not in clear
assert 'EdgeChapterDownloadsActivity.class' in b and 'browseIndex' in a
print('PASS: v218 default routing, independent trim/cache, safe chapter publisher, font and SAF explorer wiring (static contracts)')
