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
    private final Object positionsLock=new Object();
    private volatile java.util.ArrayList<Integer> positions;
    private volatile SentenceIndex localSentences;
    private static final class SpeechIndexes {
        final java.util.ArrayList<SentenceChunks.Chunk> segments;
        SpeechIndexes(BookLoader.Book book,java.util.ArrayList<Integer> words){
            segments=EdgeSentenceBoundary.splitIndexed(book.text,words);
        }
    }
    // Local Android TTS / explicit whole-book work still need a full list.
    synchronized void prepareSpeech(){if(speech==null)speech=new SpeechIndexes(book,ttsWordPositions());}
    boolean speechReady(){return speech!=null;}
    java.util.ArrayList<Integer> ttsWordPositions(){
        java.util.ArrayList<Integer> ready=positions;if(ready!=null)return ready;
        synchronized(positionsLock){
            if(positions==null){
                ready=new java.util.ArrayList<>(words.starts.length);
                for(int value:words.starts)ready.add(value);
                positions=ready;
            }
            return positions;
        }
    }
    java.util.ArrayList<SentenceChunks.Chunk> speechSegments(){prepareSpeech();return speech.segments;}
    SentenceIndex sentenceIndex(){
        SentenceIndex ready=localSentences;if(ready!=null)return ready;
        // A separate short lock: never wait for the full speech/group index.
        synchronized(words){
            if(localSentences==null)localSentences=SentenceIndex.lazy(book.text,ttsWordPositions());
            return localSentences;
        }
    }
    private boolean resetBetween(SentenceChunks.Chunk before,SentenceChunks.Chunk after){
        String gap=book.text.substring(before.toChar,after.fromChar);
        return gap.contains("\n\n")||gap.contains("\r\n\r\n")||
            (book.chapters.size()>0&&book.chapters.atChar(before.fromChar)!=book.chapters.atChar(after.fromChar));
    }
    /** Seek-local natural sentence window, irrespective of total book length. */
    java.util.ArrayList<SentenceChunks.Chunk> edgeWindow(
            EdgeSpeechTextTransform.Options options,EdgeSpeechLayout layout,int word){
        SentenceIndex index=sentenceIndex();
        java.util.ArrayList<SentenceChunks.Chunk> sentences=new java.util.ArrayList<>();
        SentenceChunks.Chunk target=index.atWordRange(word);
        if(target==null)return sentences;
        SentenceChunks.Chunk first=target;
        if(layout.liveMode==1){
            // Preserve the established adaptive grouping from a real paragraph
            // reset, with the same bounded fallback as v233.
            int steps=0;
            while(first.fromWord>0&&steps<512){
                SentenceChunks.Chunk prior=index.atWordRange(first.fromWord-1);
                if(prior==null||prior.fromWord>=first.fromWord||resetBetween(prior,first))break;
                first=prior;steps++;
            }
            if(steps==512&&first.fromWord>0){layout=EdgeSpeechLayout.sentences();first=target;}
        }
        SentenceChunks.Chunk next=first;
        int following=0;
        while(next!=null){
            sentences.add(next);
            if(next.fromWord>=target.fromWord)following++;
            if(next.toWord>=index.wordCount()){next=null;break;}
            SentenceChunks.Chunk after=index.atWordRange(next.toWord);
            if(after==null||after.fromWord<=next.fromWord){next=null;break;}
            next=after;
            if(following>=21&&(layout.liveMode!=1||resetBetween(sentences.get(sentences.size()-1),next)||following>=121))break;
        }
        java.util.ArrayList<SentenceChunks.Chunk> result=EdgeSpeechSegments.splitIndexed(book.text,book.chapters,
            value->options==null?EdgeSpeechSize.fits(value):options.fitsSpeech(value),
            layout,sentences,ttsWordPositions());
        // Sentence layout is stable even at a window edge. Adaptive grouping
        // drops its possibly open tail only if there is another sentence.
        if(layout.liveMode==1&&next!=null&&!result.isEmpty()&&!resetBetween(sentences.get(sentences.size()-1),next))
            result.remove(result.size()-1);
        return result;
    }
    java.util.ArrayList<SentenceChunks.Chunk> edgeWindow(EdgeSpeechTextTransform.Options options,
            EdgeSpeechLayout layout,int word,java.util.Set<Integer> readest){
        if(readest.isEmpty())return edgeWindow(options,layout,word);
        java.util.ArrayList<SentenceChunks.Chunk> sentence=edgeWindow(options.withoutPauseRules(),EdgeSpeechLayout.sentences(),word);
        if(readest.size()==Math.max(1,book.chapters.size()))return sentence;
        return EdgeReadestChapterPlan.mix(edgeWindow(options,layout,word),sentence,book.chapters,readest);
    }
    /** A complete single chapter plan, only for background publication. */
    java.util.ArrayList<SentenceChunks.Chunk> readestChapterGroups(EdgeSpeechTextTransform.Options options,int chapter){
        java.util.ArrayList<Integer> offsets=ttsWordPositions();
        int start=chapter==0?0:SentenceChunks.lowerBound(offsets,book.chapters.get(chapter).startChar);
        int end=chapter+1<book.chapters.size()?SentenceChunks.lowerBound(offsets,book.chapters.get(chapter+1).startChar):offsets.size();
        java.util.ArrayList<SentenceChunks.Chunk> parts=new java.util.ArrayList<>();
        SentenceIndex index=sentenceIndex();
        for(int word=start;word<end;){
            SentenceChunks.Chunk part=index.atWordRange(word);
            if(part==null||part.toWord<=word)break;
            parts.add(part);
            word=part.toWord;
        }
        java.util.ArrayList<SentenceChunks.Chunk> groups=EdgeSpeechSegments.splitIndexed(book.text,book.chapters,options::fitsSpeech,EdgeSpeechLayout.sentences(),parts,offsets);
        groups.removeIf(part->part.fromWord<start||part.fromWord>=end);
        return groups;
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
    private UnifiedBookSession(String u,String rev,BookLoader.Book b,ReadingWordMap w){
        uri=u;revision=rev;book=b;words=w;blocks=new BookChunkIndex(b.text,w,560);
    }
    static UnifiedBookSession cachedForArchive(Context context,String uri){
        UnifiedBookSession existing=current(uri);if(existing!=null)return existing;
        Uri source=Uri.parse(uri);ReaderBookCache.CachedBook cached=ReaderBookCache.load(context,source);
        if(cached==null)return null; // never parse all source books at application startup
        return new UnifiedBookSession(uri,ReaderBookCache.revision(context,source),
            new BookLoader.Book(cached.title,cached.author,cached.text,cached.chapters),cached.map);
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
