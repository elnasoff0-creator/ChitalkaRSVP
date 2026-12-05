from pathlib import Path
root=Path(__file__).resolve().parents[1]; j=root/'app/src/main/java/ru/reader/rsvp'
read=lambda n:(j/(n+'.java')).read_text()
r=read('ReaderActivity'); live=read('ReaderLiveTranslation'); inline=read('ReaderInlineFrame'); gesture=read('InlineTranslationGesture'); settings=read('TranslationSettingsActivity')
assert not (j/'ProgressiveTranslationActivity.java').exists()
assert 'new ReaderLiveTranslation' in r and 'liveTranslation.attach(textList,layoutManager)' in r
assert 'list.setAdapter(rows)' in live and 'host.liveTypography' in live and 'notifyItemRangeChanged' in live
assert 'mayAutoOpenLive' in live and 'readerWasPaused' in r
assert 'LineHeightSpan' not in inline and 'setInlineReservations' in inline and 'getLineForOffset' in inline and 'getLineBottom' in inline and 'InlineLineGeometry.anchor(item.to' in r
assert 'setTextIsSelectable(true)' not in r and 'new InlineTranslationGesture' in r and 'ArchiveSwipeMath.reveal' in gesture
assert 'menu.getMenu().add("Удалить")' in r and 'menu.getMenu().add("Копировать")' in r
assert 'collapsing=null' in inline and 'preserveInlineViewport' in r
assert 'AppToolbar.add' in settings and 'ReaderButtonColors' in settings and 'UiColorScheme.selectionOutline' in settings and 'SelectionMark.attach' in settings and 'SwipeDialogs.Builder' in settings
assert 'versionCode 21700' in (root/'app/build.gradle').read_text()
print('PASS: v215 in-reader translation, source-offset rows, native line reservations, gesture/menu isolation, lifecycle and themed settings wiring (static)')
