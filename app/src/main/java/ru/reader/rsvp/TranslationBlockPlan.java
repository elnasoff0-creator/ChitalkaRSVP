package ru.reader.rsvp;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Stable source offsets, independent of translated word count and network order. */
final class TranslationBlockPlan {
    static final class Block {
        final int start,end; final String text;
        Block(int start,int end,String text){this.start=start;this.end=end;this.text=text;}
    }
    static List<Block> blocks(String text,BookChapterIndex chapters,int start,int end){
        TreeSet<Integer> cuts=new TreeSet<>();cuts.add(start);cuts.add(end);
        for(int i=start;i<end;i++)if(text.charAt(i)=='\n')cuts.add(i+1);
        for(int i=0;i<chapters.size();i++){int p=chapters.get(i).startChar;if(p>start&&p<end)cuts.add(p);}
        ArrayList<Block> out=new ArrayList<>();int previous=-1;
        for(int cut:cuts){if(previous>=0){String raw=text.substring(previous,cut).trim();if(!raw.isEmpty())out.add(new Block(previous,cut,raw));}previous=cut;}
        return out;
    }
    static int at(List<Block> blocks,int character){
        int lo=0,hi=blocks.size();while(lo<hi){int m=(lo+hi)>>>1;if(blocks.get(m).end<=character)lo=m+1;else hi=m;}return Math.min(Math.max(0,blocks.size()-1),lo);
    }
    /** Current passage and the rest of its chapter, next chapters, preceding chapters. */
    static List<Integer> order(List<Block> blocks,int character,BookChapterIndex chapters){
        ArrayList<Integer> out=new ArrayList<>();if(blocks.isEmpty())return out;
        int at=at(blocks,character),first=0,last=blocks.size();BookChapterIndex.Chapter c=chapters.atChar(character);
        if(c!=null){first=at(blocks,c.startChar);last=c.endChar>=blocks.get(blocks.size()-1).end?blocks.size():at(blocks,c.endChar);}
        last=Math.max(at+1,last);first=Math.min(first,at);
        for(int i=at;i<last;i++)out.add(i);for(int i=first;i<at;i++)out.add(i);
        for(int i=last;i<blocks.size();i++)out.add(i);for(int i=0;i<first;i++)out.add(i);return out;
    }
    static int paragraphEnd(String text,int end){int at=Math.max(0,Math.min(text.length(),end));if(at==0||at==text.length()||text.charAt(at-1)=='\n')return at;int next=text.indexOf('\n',at);return next<0?text.length():next+1;}
}
