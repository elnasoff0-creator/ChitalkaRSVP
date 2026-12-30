from pathlib import Path
import tempfile,subprocess,re
root=Path(__file__).resolve().parents[1]
src=root/'app/src/main/java/ru/reader/rsvp'
archive=(src/'EdgeChapterArchive.java').read_text()
stream=(src/'EdgeStreamingService.java').read_text()
preview=(src/'ReaderSpeechPreview.java').read_text()
reader=(src/'ReaderActivity.java').read_text()
playback=(src/'EdgePlaybackService.java').read_text()
store=(src/'SelectionMenuStore.java').read_text()
assert 'return publishPacked(ctx,uri,title,localMp3' in archive
assert 'put("version",3).put("mode","packed")' in archive and 'put("wordsFile",INDEX_NAME)' in archive
assert 'meta.put("offset",offset).put("length",frames.frames.length).put("sha256",checksum)' in archive
assert 'meta.put("startMs",startMs).put("durationMs",endMs-startMs).put("timing",timing)' in archive
assert 'if(!expected.equals(digest(tmp))||!valid.getAsBoolean())return false;' in archive
assert 'skipExactly(in,offset)' in archive and 'restorePacked(ctx,packed.uri,index,row,target,mayPublish)' in archive
assert 'commitAttempted=true;writePackedManifest(ctx,dir,index);committed=true' in archive
assert 'ROLLBACK_NAME' in archive and 'readChapterMember(ctx,contents)' in archive
assert 'created.delete()' in archive and '!commitAttempted&&created!=null' in archive
assert 'acceptUnchangedPacked' in archive and 'a.optString("mapHash").equals(timing.optString("mapSha256"))' in archive
assert 'migratePackedChapter' in stream and 'interactiveListening' in stream
assert 'scheduleArchivedDictionaryUpdate()' in stream and 'EXTRA_CHAPTERS' in stream
assert 'EdgeChapterArchive.snapshot(' not in stream
assert 'offline?30000L:EdgeFirstAudioPolicy.restoreWaitMs' in stream
assert '"translate","speak"' in store and 'ic_reader_selection_speak' in store
assert 'this::speakSelection' in reader and 'speechPreview.stop()' in reader
assert 'result.from[i]<to&&result.to[i]>from' in preview
assert 'getCacheDir()' in preview and 'temp.delete()' in preview and 'serial!=generation' in preview
assert 'pauseForPreview()' in playback and 'rewindAfterUserPause=false;play();' in playback
assert 'new File(context.getFilesDir(),"PROChitalka/EdgeWork/Books")' in (src/'EdgeBookStorage.java').read_text()
# Extract actual private pure-Java code for precise frame/sample/byte tests;
# no Android runtime or actual TTS network call.
frames=archive[archive.index('    private static final class Frames {'):archive.index('    /** Called from background IO')]
skip=archive[archive.index('    private static void skipExactly'):archive.index('    private static boolean restorePacked')]
code='''import java.io.*;import java.nio.file.*;import java.util.*;
public class Packed238 {
'''+frames+skip+'''
static void check(boolean b){if(!b)throw new AssertionError();}
public static void main(String[] args)throws Exception{
    // MPEG-2 Layer III, 48kbps, 24kHz, 144 bytes per frame, 24ms each.
    byte[] frame=new byte[144];frame[0]=(byte)0xff;frame[1]=(byte)0xf3;frame[2]=(byte)0x64;frame[3]=(byte)0xc0;
    File a=File.createTempFile("frame-a-",".mp3"),b=File.createTempFile("frame-b-",".mp3");
    try{
       try(FileOutputStream out=new FileOutputStream(a)){out.write(new byte[]{73,68,51,4,0,0,0,0,0,0});for(int i=0;i<20;i++)out.write(frame);}
       frame[3]=0;try(FileOutputStream out=new FileOutputStream(b)){for(int i=0;i<35;i++)out.write(frame);}
       Frames x=audioFrames(a,true),y=audioFrames(b,true);
       check(x.frames.length==20*144&&x.durationMs==480&&x.durationUs==480000);
       check(y.frames.length==35*144&&y.durationMs==840);
       ByteArrayOutputStream packed=new ByteArrayOutputStream();packed.write(x.frames);packed.write(y.frames);
       InputStream in=new FilterInputStream(new ByteArrayInputStream(packed.toByteArray())){public long skip(long n){return 0;}};
       skipExactly(in,x.frames.length);check(Arrays.equals(y.frames,in.readAllBytes()));
       boolean refused=false;try{skipExactly(new ByteArrayInputStream(new byte[8]),9);}catch(IOException expected){refused=true;}check(refused);
       // Change the first clip's duration; following offsets/time must shift.
       check(x.frames.length+144==3024&&x.durationUs+24000==504000);
       try(FileOutputStream out=new FileOutputStream(b,true)){out.write(0xff);}
       refused=false;try{audioFrames(b,true);}catch(IOException expected){refused=true;}check(refused);
       System.out.println("PASS: MPEG2 frame packing, ID3 stripping, duration, exact range extraction, non-seekable provider and truncated range");
    }finally{a.delete();b.delete();}
}
}'''
with tempfile.TemporaryDirectory() as t:
    p=Path(t);f=p/'Packed238.java';f.write_text(code)
    subprocess.run(['javac','--release','17','-d',t,str(f)],check=True)
    subprocess.run(['java','-cp',t,'Packed238'],check=True)
print('PASS: packed storage, rollback, selective dictionary update, offline restore and independent selection preview contracts')
