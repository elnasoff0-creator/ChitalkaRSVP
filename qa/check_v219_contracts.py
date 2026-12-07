from pathlib import Path
root=Path(__file__).resolve().parents[1]; j=root/'app/src/main/java/ru/reader/rsvp'; read=lambda n:(j/(n+'.java')).read_text()
s=read('EdgeStreamingService');p=read('EdgePlaybackService');a=read('EdgeReadestAudio');f=read('ReaderFontWeight');t=read('EdgeTtsClient');x=read('EdgeSpeechTextTransform')
assert 'nextPlayable(current.end)' in s and 'canAdvanceAcrossIgnored(previous.end,start)' in s
assert 'SKIP_NON_SPEECH' in s and 'skipSynthesis()' in x and 'nonSpeech(spoken)' in x
assert 'File.createTempFile("prepared_"' not in a and 'DISK_LIMIT' not in a and 'EdgePcmMemory.store' in a
assert 'new EdgePcmDataSource.Factory' in p and 'retainForRetime' in p and 'EdgePcmMemory.clearUnused()' in p
assert 'pcmVersion' in a and 'rememberArchived(audio,row)' in read('EdgeChapterArchive') and '.pcm.json' in a
assert 'BULK_REPLAY_LIMIT' in t and 'turns.get(key)' in t and 'selected.engine.promoteToPlay()' in t
assert 'MAX_STEP=99' in f and 'Исходное начертание' not in read('SettingsActivity') and 'NumericSettingInput.bind(weightValue,fontWeight' in read('SettingsActivity')
assert 'Noto Sans Variable' in read('ReaderFontLibrary') and 'NotoSans-v2.015' in (root/'qa/prepare_noto_font.py').read_text()
assert 'consecutiveLimits' in read('EdgeSpeechQueue')
print('PASS: v219 non-speech transitions, virtual PCM source and bounds, shared network turns, weight UI, backoff (source contracts)')
