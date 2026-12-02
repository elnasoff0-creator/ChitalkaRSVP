from pathlib import Path
root=Path(__file__).resolve().parents[1]; j=root/'app/src/main/java/ru/reader/rsvp'; read=lambda n:(j/(n+'.java')).read_text()
r=read('ReaderActivity'); f=read('ReaderInlineFrame'); tv=read('ReaderMarginMarksTextView'); selection=read('ReaderSelectionController'); dialog=read('AnchoredActionDialog'); settings=read('SettingsActivity')
assert 'LineHeightSpan' not in f and 'setSpan(' not in f and 'setLineSpacing(' not in f
assert 'InlineLineGeometry.Map' in tv and 'sourceHeight+inlineMap.total()' in tv and 'drawSection(canvas' in tv and 'canvas.translate(0,shift)' in tv
assert 'getLineBottom(line.getKey())+text.inlineShift(line.getKey())' in f
assert 'getLineForVertical(' not in r and r.count('ReaderInlineFrame.lineForY(')>=6 and 'ReaderInlineFrame.shift(value,line)' in r
assert 'drawMagnifier(canvas,positions)' in selection and 'source.draw(canvas)' in selection and 'canvas.scale(1.5f,1.5f)' in selection and 'new Bitmap' not in selection
assert 'active>=0&&pointerId>=0' in selection and 'host.startedHandleDrag();invalidate()' in selection and 'stopFrame();active=-1;pointerId=-1;invalidate()' in selection
assert 'ReaderSheets.overflow(this,v,' in r and 'liveMenu(v)' in r
assert 'new AnchoredActionDialog' in read('PalettePopupMenu') and 'new AnchoredActionDialog' in read('UiNavigationSheet')
assert 'animate(1f,220,null)' in dialog and 'animate(0f,180,this::finishClose)' in dialog and 'card.setClipBounds' in dialog and 'animateGrowth' in dialog
assert 'owner.dispatchTouchEvent(copy)' in dialog and 'if(!outside)return super.dispatchTouchEvent(event)' in dialog and 'addOnScrollChangedListener' in dialog
assert 'anchored&&v instanceof android.widget.ScrollView' in read('SheetDragLayout') and 'MAX_HEIGHT' not in read('CompactActionMenu')
assert settings.count('drawDownloadFoldersSection();')==1 and settings.index('headerWithHelp("Wi-Fi облако");')<settings.index('drawDownloadFoldersSection();')<settings.index('header("Версия и обновления");')
assert 'currentTab=3; revealDownloadFolders=true' in settings and 'downloadFoldersAnchor.getTop()' in settings
assert 'Настройки → Онлайн → Wi-Fi облако → Папки загрузок' in read('WebTransferUploadManager')
assert 'versionCode 21600' in (root/'app/build.gradle').read_text()
print('PASS: local line mapping, loupe drag lifetime, anchored menu geometry/scroll routes and relocated SAF folders (static; device test required)')
