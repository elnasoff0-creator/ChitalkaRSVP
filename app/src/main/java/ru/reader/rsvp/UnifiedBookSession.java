package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;

/** One current book across normal, Cursor, RSVP and TTS. No Activity is retained.
 * Parse and build indexes once per book during an app process; services obtain
 * this immutable snapshot instead of reopening EPUB/FB2 on a mode switch.
 */
final class UnifiedBookSession {
    final String uri;
    final String revision;
    final BookLoader.Book book;
    final ReadingWordMap words;
    final BookChunkIndex blocks;
    private volatile SpeechIndexes speech;
    private volatile String contentHash;
    String contentHash(){String ready=contentHash;if(ready!=null)return ready;synchronized(this){if(contentHash==null)contentHash=TranslationProtocol.hash(book.text);return contentHash;}}
    private static final class SpeechIndexes {
        final java.util.ArrayList<Integer> positions;
        final java.util.ArrayList<SentenceChunks.Chunk> segments;
        final SentenceIndex sentences;
        SpeechIndexes(BookLoader.Book book,ReadingWordMap words){
            positions=new java.util.ArrayList<>(words.starts.length);
            for(int value:words.starts)positions.add(value);
            segments=EdgeSentenceBoundary.splitIndexed(book.text,positions);
            sentences=SentenceIndex.fromSourceChunks(segments,positions);
        }
    }
    synchronized void prepareSpeech(){if(speech==null)speech=new SpeechIndexes(book,words);}
    boolean speechReady(){return speech!=null;}
    java.util.ArrayList<Integer> ttsWordPositions(){prepareSpeech();return speech.positions;}
    java.util.ArrayList<SentenceChunks.Chunk> speechSegments(){prepareSpeech();return speech.segments;}
    SentenceIndex sentenceIndex(){prepareSpeech();return speech.sentences;}
    /** Bounded, seek-local grouping. Never indexes preceding chapters merely to
     * start speech at a late bookmark. The last open group is omitted until the
     * next window, so extending the window cannot change published clip keys. */
    java.util.ArrayList<SentenceChunks.Chunk> edgeWindow(
            EdgeSpeechTextTransform.Options options,EdgeSpeechLayout layout,int word){
        int at=sentenceIndex().atWord(Math.max(0,word));
        java.util.ArrayList<SentenceChunks.Chunk> sentences=speechSegments();
        java.util.ArrayList<SentenceChunks.Chunk> empty=new java.util.ArrayList<>();
        if(at<0||at>=sentences.size())return empty;
        int from=at;
        // Adaptive groups reset at paragraph/chapter boundaries. Include the
        // preceding paragraph to retain the same grouping as a full book.
        if(layout.liveMode==1){
            int limit=Math.max(0,at-512);
            while(from>limit){
                SentenceChunks.Chunk before=sentences.get(from-1),here=sentences.get(from);
                String gap=book.text.substring(before.toChar,here.fromChar);
                boolean chapter=book.chapters.size()>0&&
                    book.chapters.atChar(before.fromChar)!=book.chapters.atChar(here.fromChar);
                if(chapter||gap.contains("\n\n")||gap.contains("\r\n\r\n"))break;
                from--;
            }
            // No safe reset within a bounded search: use sentence grouping
            // locally rather than blocking on earlier chapters.
            if(from==limit&&from>0)layout=EdgeSpeechLayout.sentences();
        }
        int end=Math.min(sentences.size(),at+160);
        // Finish on a stable paragraph/chapter boundary where possible.
        if(layout.liveMode==1&&end<sentences.size()){
            int max=Math.min(sentences.size(),end+100);
            for(int i=end;i<max;i++){
                SentenceChunks.Chunk before=sentences.get(i-1),here=sentences.get(i);
                String gap=book.text.substring(before.toChar,here.fromChar);
                boolean chapter=book.chapters.size()>0&&
                    book.chapters.atChar(before.fromChar)!=book.chapters.atChar(here.fromChar);
                if(chapter||gap.contains("\n\n")||gap.contains("\r\n\r\n")){end=i;break;}
            }
        }
        java.util.ArrayList<SentenceChunks.Chunk> result=EdgeSpeechSegments.splitIndexed(
            book.text,book.chapters,
            value->options==null?EdgeSpeechSize.fits(value):options.fitsSpeech(value),
            layout,new java.util.ArrayList<>(sentences.subList(from,end)),ttsWordPositions());
        if(end<sentences.size()&&!result.isEmpty())result.remove(result.size()-1);
        return result;
    }
    private volatile ReaderTextReanchor openingMigration;
    int translateOpeningWord(int old){ReaderTextReanchor m=openingMigration;return m==null?old:m.word(old); }
    void finishOpeningMigration(){openingMigration=null;}
    private static volatile UnifiedBookSession active;
    private volatile java.util.ArrayList<SentenceChunks.Chunk> edgeGroups;
    private String edgeGroupsRevision="";
    synchronized java.util.ArrayList<SentenceChunks.Chunk> edgeGroups(){
        return edgeGroups(null,EdgeSpeechLayout.current());
    }
    synchronized java.util.ArrayList<SentenceChunks.Chunk> edgeGroups(EdgeSpeechTextTransform.Options options){
        return edgeGroups(options,EdgeSpeechLayout.current());
    }
    synchronized java.util.ArrayList<SentenceChunks.Chunk> edgeGroups(
            EdgeSpeechTextTransform.Options options,EdgeSpeechLayout layout){
        final String revision=(options==null?"raw":options.fingerprint())+
            "|"+layout.first+"|"+layout.normal+"|"+layout.legacyParagraphs+"|"+layout.liveMode;
        if(edgeGroups==null||!revision.equals(edgeGroupsRevision)){
            edgeGroups=EdgeSpeechSegments.splitIndexed(book.text,book.chapters,
                text->options==null?EdgeSpeechSize.fits(text):options.fitsSpeech(text),layout,
                speechSegments(),ttsWordPositions());
            edgeGroupsRevision=revision;
        }
        return edgeGroups;
    }
    /** A local stable paragraph prefix also works for late-chapter seeks.
     * Adaptive live groups restart at chapter/paragraph boundaries. Legacy
     * blocks do not have this guarantee and keep their original full-index path.
     */
    java.util.ArrayList<SentenceChunks.Chunk> startupEdgeGroups(EdgeSpeechTextTransform.Options options,
            EdgeSpeechLayout layout,int word){
        int at=sentenceIndex().atWord(word);
        if(at<0)return new java.util.ArrayList<>();
        java.util.ArrayList<SentenceChunks.Chunk> sentences=speechSegments();
        if(at>=sentences.size())return new java.util.ArrayList<>();
        if(at<=512)return EdgeSpeechSegments.startupPrefix(book.text,book.chapters,
            text->options==null?EdgeSpeechSize.fits(text):options.fitsSpeech(text),layout,
            sentences,ttsWordPositions(),at);
        if(layout.liveMode==0)return new java.util.ArrayList<>();
        // Sentence mode has no cross-sentence grouping, so it is safe to start
        // at the selected sentence even without a paragraph separator.
        if(layout.liveMode==2){
            int count=Math.min(sentences.size(),at+65);
            if(count==sentences.size())return new java.util.ArrayList<>();
            java.util.ArrayList<SentenceChunks.Chunk> prefix=EdgeSpeechSegments.splitIndexed(
                book.text,book.chapters,
                text->options==null?EdgeSpeechSize.fits(text):options.fitsSpeech(text),layout,
                new java.util.ArrayList<>(sentences.subList(at,count)),ttsWordPositions());
            if(!prefix.isEmpty())prefix.remove(prefix.size()-1);
            return prefix;
        }
        int from=-1;
        int limit=Math.max(1,at-512);
        for(int i=at;i>=limit;i--){
            // Look for a definite layout reset, not an arbitrary cut in a sentence.
            if(i<=0){from=0;break;}
            SentenceChunks.Chunk previous=sentences.get(i-1),current=sentences.get(i);
            String between=book.text.substring(previous.toChar,current.fromChar);
            if(between.contains("\n\n")||between.contains("\r\n\r\n")||
               book.chapters.size()>0&&book.chapters.atChar(previous.fromChar)!=book.chapters.atChar(current.fromChar)){
                from=i;break;
            }
        }
        if(from<0)return new java.util.ArrayList<>();
        int count=Math.min(sentences.size(),at+65);
        if(count==sentences.size())return new java.util.ArrayList<>();
        java.util.ArrayList<SentenceChunks.Chunk> prefix=EdgeSpeechSegments.splitIndexed(
            book.text,book.chapters,
            text->options==null?EdgeSpeechSize.fits(text):options.fitsSpeech(text),layout,
            new java.util.ArrayList<>(sentences.subList(from,count)),ttsWordPositions());
        if(!prefix.isEmpty())prefix.remove(prefix.size()-1);
        return prefix;
    }
    private UnifiedBookSession(String u,String rev,BookLoader.Book b,ReadingWordMap w){
        uri=u;revision=rev;book=b;words=w;blocks=new BookChunkIndex(b.text,w,560);
    }
    static UnifiedBookSession current(String uri){
        UnifiedBookSession s=active;
        return s!=null&&s.uri.equals(uri)?s:null;
    }
    static synchronized void invalidate(String uri){
        if(active!=null&&active.uri.equals(uri))active=null;
    }
    private static boolean isDocument(Context c,Uri u){return u.toString().toLowerCase(java.util.Locale.ROOT).matches(".*\\.(txt|docx|odt)$")||!c.getSharedPreferences("reader",0).getString("text_document_format:"+u,"").isEmpty();}
    static UnifiedBookSession open(Context context,Uri source)throws Exception {
        UnifiedBookSession ready=current(source.toString());
        if(ready!=null&&(!"file".equalsIgnoreCase(source.getScheme())&&!isDocument(context,source)||ready.revision.equals(ReaderBookCache.revision(context,source))))return ready;
        return openUncached(context,source);
    }
    private static synchronized UnifiedBookSession openUncached(Context context,Uri source)throws Exception {
        String uri=source.toString();
        // The previously opened immutable book is already ready for all reading modes.
        // Never traverse HTML chapter trees or hash the source while returning to the reader.
        UnifiedBookSession s=current(uri);
        if(s!=null&&(!"file".equalsIgnoreCase(source.getScheme())&&!isDocument(context,source)||s.revision.equals(ReaderBookCache.revision(context,source))))return s;
        // New downloads/imports explicitly invalidate this session after publishing.
        String fingerprint=ReaderBookCache.revision(context,source);
        // RBI6 carries normalized text, word offsets, a structural TOC and revision.
        // EPUB/FB2 need not be reopened after restart when the source is unchanged.
        ReaderBookCache.CachedBook cached=ReaderBookCache.load(context,source);
        BookLoader.Book book;
        ReadingWordMap map;
        ReaderTextReanchor openingMigration=null;
        if(cached!=null){
            book=new BookLoader.Book(cached.title,cached.author,cached.text,cached.chapters);
            map=cached.map;
        }else{
            ReaderBookCache.CachedBook previous=ReaderBookCache.loadLegacy(context,source);
            try{book=BookLoader.load(context,source,previous==null?null:previous.text);}
            catch(Exception unavailable){
                // A missing SAF grant must not destroy a readable old cache. Retry on a later open.
                if(previous==null||Thread.currentThread().isInterrupted())throw unavailable;
                if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("CACHE","RBI6_SOURCE_UNAVAILABLE; retained validated legacy index");
                BookLoader.Book fallback=new BookLoader.Book(previous.title,previous.author,previous.text,previous.chapters);
                return new UnifiedBookSession(uri,fingerprint,fallback,previous.map);
            }
            if(book.text==null||book.text.trim().isEmpty())
                throw new IllegalArgumentException("Нет текста книги");
            map=ReadingWordMap.parse(book.text);
            if(map.size()==0)throw new IllegalArgumentException("В книге нет слов");
            openingMigration=ReaderTextMigration.migrate(context,uri,previous,book,map);
            if(openingMigration!=null&&ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("CACHE","RBI6_MIGRATED old_words="+previous.map.size()+" new_words="+map.size()+" exact="+openingMigration.exact());
            book.legacyOffsets=null; // release the migration-only character map from the live Book.
            ReaderBookCache.store(context,source,book.title,book.author,book.text,map,book.chapters);
            fingerprint=ReaderBookCache.revision(context,source);
        }
        UnifiedBookSession prepared=new UnifiedBookSession(uri,fingerprint,book,map);
        prepared.openingMigration=openingMigration;
        // Serialize cache conversion and publication to prevent duplicate migrations.
        synchronized(UnifiedBookSession.class){active=prepared;}
        return prepared;
    }
}
