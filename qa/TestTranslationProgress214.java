package ru.reader.rsvp;

import java.util.*;

public final class TestTranslationProgress214 {
    private static void yes(boolean value,String why){if(!value)throw new AssertionError(why);}
    public static void main(String[] args){
        String raw="Chapter 1\n\nFirst paragraph.\n\nSecond paragraph.\nChapter 2\n\nThird paragraph.\n\nFourth paragraph.\nChapter 3\nLast paragraph.\n";
        int second=raw.indexOf("Chapter 2"),third=raw.indexOf("Chapter 3");
        BookChapterIndex chapters=BookChapterIndex.build(Arrays.asList(new BookChapterIndex.Chapter("Chapter 1",0,0,0),new BookChapterIndex.Chapter("Chapter 2",second,0,0),new BookChapterIndex.Chapter("Chapter 3",third,0,0)),raw.length());
        List<TranslationBlockPlan.Block> all=TranslationBlockPlan.blocks(raw,chapters,0,raw.length());
        yes(all.size()==8,"blocks exclude blank paragraphs");
        int at=raw.indexOf("Third paragraph"),row=TranslationBlockPlan.at(all,at);List<Integer> order=TranslationBlockPlan.order(all,at,chapters);
        yes(order.get(0)==row,"active paragraph first");yes(order.size()==all.size()&&new HashSet<>(order).size()==all.size(),"all blocks exactly once");
        yes(order.indexOf(TranslationBlockPlan.at(all,third))<order.indexOf(0),"next chapter before earlier ones");
        int end=raw.indexOf('\n',at)+1;yes(TranslationBlockPlan.paragraphEnd(raw,at+4)==end,"inline anchored after paragraph");yes(TranslationBlockPlan.paragraphEnd(raw,end)==end,"line break included without skipping next paragraph");
        ReadingWordMap map=ReadingWordMap.parse(raw);BookChunkIndex old=new BookChunkIndex(raw,map,560);yes(old.size()==1,"old default unchanged");BookChunkIndex split=new BookChunkIndex(raw,map,560,Arrays.asList(second,end,third));
        yes(split.size()==4,"forced boundaries split only UI chunks");StringBuilder restored=new StringBuilder();for(int i=0;i<split.size();i++){BookChunkIndex.Chunk c=split.get(i);restored.append(raw.substring(c.startChar,c.endChar));for(int w=c.startWord;w<c.endWord;w++)yes(split.chunkForWord(w)==i,"word preserved");}yes(raw.equals(restored.toString()),"UI chunks reconstruct original exactly");yes(map.size()==ReadingWordMap.parse(raw).size(),"no translation annotation words inserted");
        for(int p=0;p<raw.length();p++){List<Integer> o=TranslationBlockPlan.order(all,p,chapters);yes(o.size()==all.size()&&new HashSet<>(o).size()==all.size(),"coverage across whitespace and boundaries "+p);}
        String unicode="Ёж 🐱.\n\nНовая строка.";List<TranslationBlockPlan.Block> u=TranslationBlockPlan.blocks(unicode,BookChapterIndex.empty(),0,unicode.length());yes(u.size()==2&&u.get(0).text.equals("Ёж 🐱."),"Unicode unchanged");
        System.out.println("PASS: actual progressive block offsets, priority, blank paragraphs, complete coverage, Unicode, inline paragraph anchors and unchanged original word map");
    }
}
