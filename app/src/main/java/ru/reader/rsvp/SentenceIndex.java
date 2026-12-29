package ru.reader.rsvp;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Immutable natural sentence boundaries shared by local and Edge TTS.
 * Transport targets are soft and must never turn into mid-sentence boundaries. */
final class SentenceIndex {
    private final ArrayList<SentenceChunks.Chunk> sentences;
    private final ArrayList<Integer> wordOffsets;
    private final String lazyText;
    private final java.util.TreeMap<Integer,SentenceChunks.Chunk> recent=new java.util.TreeMap<>();
    private final java.util.LinkedHashMap<Integer,Boolean> lru=new java.util.LinkedHashMap<>(128,.75f,true);
    private static final int MAX_RECENT=768;
    private SentenceIndex(ArrayList<SentenceChunks.Chunk> items,ArrayList<Integer> words){
        sentences=items;wordOffsets=words;lazyText=null;
    }
    private SentenceIndex(String text,ArrayList<Integer> words){
        sentences=null;wordOffsets=words;lazyText=text;
    }
    static SentenceIndex lazy(String text,ArrayList<Integer> words){
        return new SentenceIndex(text==null?"":text,words);
    }
    boolean isEmpty(){return lazyText==null?sentences.isEmpty():wordOffsets.isEmpty();}
    /** Cache only nearby exact source ranges. A late seek needs no earlier index. */
    private SentenceChunks.Chunk local(int word){
        if(wordOffsets.isEmpty())return null;
        int wanted=Math.max(0,Math.min(word,wordOffsets.size()-1));
        synchronized(recent){
            java.util.Map.Entry<Integer,SentenceChunks.Chunk> hit=recent.floorEntry(wanted);
            if(hit!=null&&wanted<hit.getValue().toWord){lru.get(hit.getKey());return hit.getValue();}
        }
        SentenceChunks.Chunk value=EdgeSentenceBoundary.aroundWord(lazyText,wordOffsets,wanted);
        if(value!=null)synchronized(recent){
            recent.put(value.fromWord,value);lru.put(value.fromWord,true);
            if(lru.size()>MAX_RECENT){Integer first=lru.keySet().iterator().next();lru.remove(first);recent.remove(first);}
        }
        return value;
    }
    int wordCount(){return wordOffsets.size();}
    /** Compatibility with already-segmented clients. Prefer fromText(source). */
    static SentenceIndex fromChunks(List<SentenceChunks.Chunk> source){
        ArrayList<SentenceChunks.Chunk> values=new ArrayList<>();
        if(source!=null)values.addAll(source);
        return new SentenceIndex(values,new ArrayList<>());
    }
    static SentenceIndex fromSourceChunks(ArrayList<SentenceChunks.Chunk> chunks,ArrayList<Integer> words){
        return new SentenceIndex(chunks,words);
    }
    static SentenceIndex fromText(String text){
        if(text==null)text="";
        return new SentenceIndex(EdgeSentenceBoundary.split(text),SentenceChunks.wordPositions(text));
    }
    int size(){return lazyText==null?sentences.size():EdgeSentenceBoundary.splitIndexed(lazyText,wordOffsets).size();}
    int atWord(int word){
        if(lazyText!=null){SentenceChunks.Chunk c=local(word);return c==null?-1:c.fromWord;}
        if(sentences.isEmpty())return -1;
        int low=0,high=sentences.size()-1;
        while(low<=high){int middle=(low+high)>>>1;
            SentenceChunks.Chunk s=sentences.get(middle);
            if(word<s.fromWord)high=middle-1;
            else if(word>=s.toWord)low=middle+1;
            else return middle;
        }
        return Math.max(0,Math.min(sentences.size()-1,low));
    }
    int wordAtChar(int charOffset){
        if(wordOffsets.isEmpty())return 0;
        int i=SentenceChunks.lowerBound(wordOffsets,Math.max(0,charOffset));
        if(i>=wordOffsets.size())return wordOffsets.size()-1;
        if(i>0&&wordOffsets.get(i)>charOffset)return i-1;
        return i;
    }
    SentenceChunks.Chunk atWordRange(int word){
        if(lazyText!=null)return local(word);
        int id=atWord(word);return id<0?null:sentences.get(id);
    }
    int startAt(int id){if(lazyText!=null){SentenceChunks.Chunk c=local(id);return c==null?0:c.fromWord;}return sentences.isEmpty()?0:sentences.get(Math.max(0,Math.min(id,sentences.size()-1))).fromWord;}
    int beginning(int word){return isEmpty()?Math.max(0,word):startAt(atWord(word));}
    int previous(int word){if(lazyText!=null){SentenceChunks.Chunk c=local(word);return c==null?0:beginning(Math.max(0,c.fromWord-1));}return sentences.isEmpty()?0:startAt(atWord(word)-1);}
    int next(int word){if(lazyText!=null){SentenceChunks.Chunk c=local(word);return c==null?0:c.toWord>=wordOffsets.size()?c.fromWord:beginning(c.toWord);}return sentences.isEmpty()?0:startAt(atWord(word)+1);}
}
