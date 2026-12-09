from pathlib import Path
r=Path(__file__).resolve().parents[1]
java=lambda name:(r/'app/src/main/java/ru/reader/rsvp'/name).read_text(encoding='utf-8')
settings=java('SettingsActivity.java')
reader=java('ReaderActivity.java')
comic=java('ComicReaderActivity.java')
lib=java('ComicLibrary.java')
manga=java('MangaLibStorage.java')
config=(r/'app/build.gradle').read_text()
assert "versionCode 23000; versionName '1.11.230-beta'" in config
# On the General tab typography must not appear; on Reading tab the whole block is first.
general=settings.split('if(currentTab==4){drawChteicoSettings();return;}',1)[1].split('private void drawTypographySettings',1)[0]
assert 'preview=new TextView(this)' not in general
reading=settings.split('void drawRsvpSettings(){',1)[1].split('void drawHighlightSettings()',1)[0]
assert reading.index('drawTypographySettings();') < reading.index('readingSectionDivider();') < reading.index('modeSelector=col()')
block=settings.split('private void drawTypographySettings(){',1)[1].split('private static String lineSpacingLabel',1)[0]
assert block.index('preview=new TextView(this)')<block.index('text("Размер шрифта"')<block.index('text("Шрифт"')<block.index('text("Межстрочный интервал"')
assert 'ReaderTypography.apply(item,size,lineSpacingPercent)' in reader
assert 'oldLineSpacing!=lineSpacingPercent' in reader
# A fresh ReaderActivity must not restore the old manual viewport on top of the speech index.
assert 'viewportWord=-1;followSuspended=false;' in reader
assert 'finishInitialPosition(initialList,initialEpoch,startup)' in reader
assert 'alignPosition(target,epoch,token,0,anchor,false,viewPages||viewportWord>=0)' in reader
assert 'POSITION_LIMIT' in reader and 'POSITION_COMMITTED' in reader
assert 'positionReaderAtWord(index,viewportNavigationEpoch,0,false,false)' in reader
# Manga restoration needs stable chapter ID, page ratio, and protection against late JS restores.
assert 'chapterId' in lib and 'pageFraction' in lib
assert 'ch.stableId="mangalib:"+j.id()' in manga
assert 'ComicRestorePolicy.resolveChapter' in comic
assert 'onPositionChanged(int token,int page,int offset,double fraction)' in comic
assert 'restore(offset,index,ratio)' in comic
assert 'restoreWhenReady(offset,index,ratio,token)' in comic
assert '__comicRestoreCancelled' in comic
assert '1800L' not in comic
assert 'COMIC_RESTORE' in comic
print('PASS source integration: reading tab, position restoration, comic cancellation and logging')
