package ru.reader.rsvp;

import java.util.ArrayList;
import java.util.List;

/** Immutable range index; RecyclerView renders one short chunk instead of an entire book. */
public final class BookChunkIndex {
    public static final class Chunk {
        public final int startWord, endWord, startChar, endChar;
        Chunk(int startWord,int endWord,int startChar,int endChar){
            this.startWord=startWord;this.endWord=endWord;this.startChar=startChar;this.endChar=endChar;
        }
    }
    private final Chunk[] chunks;
    private final int[] wordToChunk;
    public BookChunkIndex(String text,ReadingWordMap map,int targetWords){this(text,map,targetWords,java.util.Collections.emptySet());}
    public BookChunkIndex(String text,ReadingWordMap map,int targetWords,java.util.Collection<Integer> forcedChars){this(text,map,targetWords,forcedChars,java.util.Collections.emptySet());}
    public BookChunkIndex(String text,ReadingWordMap map,int targetWords,java.util.Collection<Integer> forcedChars,java.util.Collection<Integer> imageChars){
        if(text==null)text="";
        int count=map.size();
        wordToChunk=new int[count];
        List<Chunk> result=new ArrayList<>();
        java.util.TreeSet<Integer> forced=new java.util.TreeSet<>();
        for(int offset:forcedChars){int lo=0,hi=count;while(lo<hi){int m=(lo+hi)>>>1;if(map.starts[m]<offset)lo=m+1;else hi=m;}if(lo>0&&lo<count)forced.add(lo);}
        java.util.HashSet<Integer> imageBoundaries=new java.util.HashSet<>();
        for(int offset:imageChars){int lo=0,hi=count;while(lo<hi){int m=(lo+hi)>>>1;if(map.starts[m]<offset)lo=m+1;else hi=m;}imageBoundaries.add(lo);if(lo>0&&lo<count)forced.add(lo);}
        int word=0;
        int target=Math.max(80,Math.min(1200,targetWords));
        while(word<count){
            int end=Math.min(count,word+target);
            // Prefer paragraph boundaries nearby, but enforce a hard size cap.
            if(end<count){
                int min=Math.max(word+target/2,end-target/3);
                for(int i=end;i>=min;i--){
                    if(text.substring(map.ends[i-1],map.starts[i]).contains("\n")){
                        end=i;break;
                    }
                }
            }
            Integer boundary=forced.higher(word);if(boundary!=null&&boundary<end)end=boundary;
            if(end<=word)end=Math.min(count,word+target);
            int first=map.starts[word];
            int last=end<count?map.starts[end]:text.length();
            // The image already owns its 6 dp margin. Do not render trailing blank lines
            // in the TextView above it, including an illustration after the final word.
            if(imageBoundaries.contains(end))last=map.ends[end-1];
            int chunkId=result.size();
            for(int i=word;i<end;i++)wordToChunk[i]=chunkId;
            result.add(new Chunk(word,end,first,last));
            word=end;
        }
        chunks=result.toArray(new Chunk[0]);
    }
    /** Build the same UI blocks from existing word offsets without duplicating
     * every word as a String. The TTS screen already owns these global offsets. */
    public BookChunkIndex(String text,java.util.List<Integer> positions,int targetWords){
        if(text==null)text="";
        int count=positions==null?0:positions.size();
        wordToChunk=new int[count];
        List<Chunk> result=new ArrayList<>();
        int word=0;
        int target=Math.max(80,Math.min(1200,targetWords));
        while(word<count){
            int end=Math.min(count,word+target);
            if(end<count){
                int min=Math.max(word+target/2,end-target/3);
                for(int i=end;i>=min;i--){
                    // A paragraph boundary between two word starts is sufficient.
                    int left=positions.get(i-1),right=positions.get(i);
                    if(text.substring(left,right).indexOf('\n')>=0){
                        end=i;break;
                    }
                }
            }
            if(end<=word)end=Math.min(count,word+target);
            int first=positions.get(word);
            int last=end<count?positions.get(end):text.length();
            int chunkId=result.size();
            for(int i=word;i<end;i++)wordToChunk[i]=chunkId;
            result.add(new Chunk(word,end,first,last));
            word=end;
        }
        chunks=result.toArray(new Chunk[0]);
    }
    /** Book-wide character lookup independent of nearest-word rounding in whitespace. */
    public int chunkForCharacter(int position){
        if(chunks.length==0)return 0;
        int lo=0,hi=chunks.length-1;
        while(lo<=hi){
            int mid=(lo+hi)>>>1;
            Chunk block=chunks[mid];
            if(position<block.startChar)hi=mid-1;
            else if(mid+1<chunks.length&&position>=chunks[mid+1].startChar)lo=mid+1;
            else return mid;
        }
        return Math.max(0,Math.min(chunks.length-1,lo));
    }
    public int size(){return chunks.length;}
    public Chunk get(int chunk){return chunks[Math.max(0,Math.min(chunks.length-1,chunk))];}
    public int chunkForWord(int word){return wordToChunk.length==0?0:wordToChunk[Math.max(0,Math.min(wordToChunk.length-1,word))];}
}
