package ru.reader.rsvp;

import java.util.ArrayList;
import java.util.Locale;

/** Complete natural sentences for Edge WebSocket synthesis. Unlike the Android
 * TTS transport chunks, these boundaries NEVER use a character or word cap.
 * Long sentences are kept intact; EdgeSpeechEngine reports any actual service
 * byte-limit failure rather than inserting unnatural mid-sentence pauses.
 */
final class EdgeSentenceBoundary {
    private EdgeSentenceBoundary(){}
    private static boolean mark(char ch){return ch=='.'||ch=='!'||ch=='?'||ch=='…';}
    private static boolean closing(char ch){return ch=='»'||ch=='”'||ch=='"'||ch=='\''||ch==')'||ch==']'||ch=='’';}
    private static boolean abbreviation(String text,int position){
        if(text.charAt(position)!='.')return false;
        int start=position;
        while(start>0&&!Character.isWhitespace(text.charAt(start-1)))start--;
        String word=text.substring(start,position+1).toLowerCase(Locale.ROOT)
            .replaceAll("^[\\(\\[\\{«\"]+","");
        return word.matches("(?:т|д|п|е|г|ул|им|рис|стр|др|пр|см|ст|вв|гг|mr|mrs|ms|dr|prof)\\.")
            ||word.matches("[а-яёa-z]\\.");
    }
    private static void add(ArrayList<SentenceChunks.Chunk> out,String text,
            ArrayList<Integer> words,int from,int to){
        while(from<to&&Character.isWhitespace(text.charAt(from)))from++;
        while(to>from&&Character.isWhitespace(text.charAt(to-1)))to--;
        int first=SentenceChunks.lowerBound(words,from);
        int last=SentenceChunks.lowerBound(words,to);
        if(first<last)out.add(new SentenceChunks.Chunk(from,to,first,last,text.substring(from,to)));
    }
    static ArrayList<SentenceChunks.Chunk> split(String input){
        String text=input==null?"":input;
        return splitIndexed(text,SentenceChunks.wordPositions(text));
    }
    /** Same boundary predicate for forward splitting and seek-local lookup. */
    private static int paragraphEnd(String text,int i){
        int n=text.length();char ch=text.charAt(i);
        if(ch=='\n'&&i+1<n&&text.charAt(i+1)=='\n')return i+2;
        if(ch=='\r'&&i+3<n&&text.charAt(i+1)=='\n'&&text.charAt(i+2)=='\r'&&text.charAt(i+3)=='\n')return i+4;
        return -1;
    }
    private static int punctuationEnd(String text,int i){
        int n=text.length();char ch=text.charAt(i);
        if(!mark(ch))return -1;
        if(ch=='.'&&i>0&&i+1<n&&Character.isDigit(text.charAt(i-1))&&Character.isDigit(text.charAt(i+1)))return -1;
        int after=i+1;
        while(after<n&&mark(text.charAt(after)))after++;
        while(after<n&&closing(text.charAt(after)))after++;
        if(after<n&&!Character.isWhitespace(text.charAt(after)))return -1;
        if(ch=='.'&&abbreviation(text,i))return -1;
        return after;
    }
    /** Find a genuine preceding boundary, never invent a cut inside a long
     * sentence. Backward traversal stops locally even for a late bookmark. */
    private static int startBefore(String text,int at){
        for(int i=Math.min(at-1,text.length()-1);i>=0;i--){
            int paragraph=paragraphEnd(text,i);
            if(paragraph>0&&paragraph<=at)return paragraph;
            int punctuation=punctuationEnd(text,i);
            if(punctuation>0&&punctuation<=at)return punctuation;
        }
        return 0;
    }
    static SentenceChunks.Chunk aroundWord(String text,ArrayList<Integer> words,int word){
        if(words.isEmpty())return null;
        int at=words.get(Math.max(0,Math.min(word,words.size()-1)));
        int start=startBefore(text,at);
        ArrayList<SentenceChunks.Chunk> result=splitFrom(text,words,start,1);
        return result.isEmpty()?null:result.get(0);
    }
    static ArrayList<SentenceChunks.Chunk> splitIndexed(String text,ArrayList<Integer> words){
        return splitFrom(text,words,0,Integer.MAX_VALUE);
    }
    private static ArrayList<SentenceChunks.Chunk> splitFrom(String text,ArrayList<Integer> words,int from,int limit){
        ArrayList<SentenceChunks.Chunk> result=new ArrayList<>();
        int start=from,n=text.length();
        for(int i=from;i<n;i++){
            int paragraph=paragraphEnd(text,i);
            if(paragraph>0){
                add(result,text,words,start,i);
                if(result.size()>=limit)return result;
                int after=paragraph;
                while(after<n&&Character.isWhitespace(text.charAt(after)))after++;
                start=after;i=after-1;continue;
            }
            int after=punctuationEnd(text,i);
            if(after<0)continue;
            add(result,text,words,start,after);
            if(result.size()>=limit)return result;
            while(after<n&&Character.isWhitespace(text.charAt(after)))after++;
            start=after;i=after-1;
        }
        add(result,text,words,start,n);
        return result;
    }
}
