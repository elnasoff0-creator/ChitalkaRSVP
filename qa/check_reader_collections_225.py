from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'
read=lambda name:(j/(name+'.java')).read_text()
r=read('ReaderActivity');menu=read('ReaderSheets');sheet=read('UiNavigationSheet');ui=read('ReaderCollectionUi');marks=read('BookmarksActivity');quotes=read('QuotesActivity');store=read('ReaderBookmarks');annotations=read('ReaderAnnotationsStore');image=read('ReaderBookImages');gallery=read('ReaderImageGallery')
checks=[
 "versionCode 22600; versionName '1.11.226-beta'" in (root/'app/build.gradle').read_text(),
 'toolbarBookName.setOnClickListener(v->showToc())' in r,
 'IMAGES("Изображения",R.drawable.ic_drawer_comic)' in menu,
 all('case '+action+':counts[i]=' in menu for action in ['NOTES','BOOKMARKS','QUOTES','IMAGES']),
 'imageGallery::count' in r and 'case IMAGES:imageGallery.show()' in r,
 'item.note!=null&&!item.note.trim().isEmpty()' in r,
 'bookmarkItems.size(),quoteCount' in r,
 'countForBook(bookAnnotationId())' in r and 'queryNumEntries' in read('ReaderQuotesStore'),
 'ReaderCollectionUi.countedIcon' in sheet and 'GradientDrawable.OVAL' in ui,
 'frame.removeCallbacks(update)' in ui,
 'ReaderCollectionUi.header(this,root' in marks and 'ReaderCollectionUi.header(this,root' in quotes,
 'AppToolbar.add(a,root,title)' in ui and 'ic_reader_collection_close' in ui,
 'new ColorPickerUi(a,UiColorScheme.neutral(a)).textSelector' in ui,
 all(k in marks for k in ['notes_sort_date','bookmarks_sort_date','m.created=item.updated','thenComparingInt']),
 'quotes_sort_date' in quotes,
 'updated_ms"}' in annotations and 'item.updated=cursor.getLong(10)' in annotations,
 'ReaderCollectionUi.swipes(list' in marks and 'ReaderCollectionUi.swipes(recycler' in quotes,
 'setOnLongClickListener' in marks and 'setOnLongClickListener' in quotes,
 'if(left)revealed=' in marks and 'confirmDelete(item)' in marks,
 'ReaderBookmarks.rename(this,bookUri,item.word,value)' in marks,
 'item.title=title;store(ctx,uri,all)' in store,
 'old.fromChar,old.toChar,old.excerpt,old.context,old.color,value' in marks,
 'Отменить' in marks and '7000' in marks,
 'action.accept(holder,dx<0)' in ui and 'ACTION_CANCEL' in ui and 'ACTION_POINTER_DOWN' in ui,
 'setItemAnimator(null)' in marks and 'setItemAnimator(null)' in quotes,
 'ReaderBookImages.scan(owner.getApplicationContext(),uri,text)' in gallery,
 'scanner.setPriority(Thread.MIN_PRIORITY)' in gallery and 'serial!=generation' in gallery,
 'imageGallery.clear()' in r and 'imageSerial==bookLoadSerial' in r,
 'entry.svg' in gallery and 'setBlockNetworkLoads(true)' in gallery and 'setJavaScriptEnabled(false)' in gallery,
 'ImageView.ScaleType.FIT_CENTER' in gallery,
 'MAX_IMAGE' in image and 'MAX_TOTAL' in image and 'MAX_ARCHIVE' in image,
 'result.seen.add(key)' in image and 'result.skipped++' in image,
 'getElementsByTagNameNS("*","itemref")' in image and 'getElementsByTagNameNS("*","binary")' in image,
 'word/_rels/document.xml.rels' in image and 'content.xml' in image,
 'getCanonicalFile()' in image and 'DocumentsContract.isTreeUri' in image,
 'REQUIRE_JSOUP=1 bash qa/test_reader_images_225.sh' in (root/'.github/workflows/release.yml').read_text(),
 'reader-image-index' in gallery and 'setInSampleSize' not in gallery and 'inSampleSize=sample' in gallery,
]
for i,c in enumerate(checks,1):assert c,f'collection contract {i}'
ET.parse(root/'app/src/main/res/drawable/ic_reader_collection_close.xml')
print(f'PASS: {len(checks)+1} collection / image integration source checks and vector XML')
