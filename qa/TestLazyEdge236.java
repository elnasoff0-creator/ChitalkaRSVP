package ru.reader.rsvp;
import java.util.*;
public final class TestLazyEdge236 {
    static void ok(boolean b,String label){if(!b)throw new AssertionError(label);}
    static void same(SentenceChunks.Chunk a,SentenceChunks.Chunk b,String label){
        ok(a!=null&&b!=null&&a.fromWord==b.fromWord&&a.toWord==b.toWord&&a.fromChar==b.fromChar&&a.toChar==b.toChar&&a.text.equals(b.text),label+" expected="+(a==null?"null":a.text)+" actual="+(b==null?"null":b.text));
    }
    static void compare(String text){
        ArrayList<Integer> words=SentenceChunks.wordPositions(text);
        SentenceIndex full=SentenceIndex.fromText(text),lazy=SentenceIndex.lazy(text,words);
        ArrayList<Integer> order=new ArrayList<>();for(int i=0;i<words.size();i++)order.add(i);
        Collections.shuffle(order,new Random(236));
        for(int word:order){
            same(full.atWordRange(word),lazy.atWordRange(word),"seek "+word);
            ok(full.beginning(word)==lazy.beginning(word),"beginning "+word);
            ok(full.previous(word)==lazy.previous(word),"previous "+word);
            ok(full.next(word)==lazy.next(word),"next "+word);
        }
        if(!words.isEmpty()){
            TtsSentenceHistory old=new TtsSentenceHistory(),now=new TtsSentenceHistory();
            old.bind(full);now.bind(lazy);
            for(int word:order){old.capturePause(word);now.capturePause(word);
                ok(old.previousOnResume(word)==now.previousOnResume(word),"pause previous");
                ok(old.currentOnResume(word)==now.currentOnResume(word),"pause current");
            }
        }
    }
    public static void main(String[] args)throws Exception{
        compare("Первое предложение. Второе?! «Третье...»\n\nГлава 2\r\n\r\nОбсудим т. д. и 3.14 потом. — Далее! ... Последнее.");
        compare("  Начало без точки\n\n  Текст.\t\t «Готово!»\r\n\r\nПример.\n\n");
        compare("слово ".repeat(1200)+"длинное окончание. Следующее предложение.");
        compare("Mr. Smith saw Dr. A. Grey at 5.2. He said: \"Yes?!\" No. A... End.");
        Random random=new Random(236);
        String[] bits={"обычное","слово.","т.","д.","!?","«да!»","3.14","\n\n","\r\n\r\n","…","...","—","«да?»","слово!?!","a.","b.?"};
        for(int n=0;n<100;n++){StringBuilder raw=new StringBuilder();for(int i=0;i<75;i++)raw.append(bits[random.nextInt(bits.length)]).append(' ');compare(raw.toString());}
        String book="Первое длинное предложение. Второе предложение!\n\n".repeat(150000);
        ArrayList<Integer> offsets=SentenceChunks.wordPositions(book);
        long t=System.nanoTime();SentenceIndex lazy=SentenceIndex.lazy(book,offsets);
        int target=offsets.size()-7;SentenceChunks.Chunk part=lazy.atWordRange(target);
        ok(part.fromWord<=target&&target<part.toWord,"late position");
        java.lang.reflect.Field f=SentenceIndex.class.getDeclaredField("recent");f.setAccessible(true);
        Map<?,?> cached=(Map<?,?>)f.get(lazy);
        ok(cached.size()==1,"late bookmark only indexed one sentence");
        for(int i=0;i<10000;i+=5)lazy.atWordRange(i);
        ok(cached.size()<=768,"bounded memory");
        System.out.println("PASS: lazy and eager natural boundaries/navigation match, late 750k-word seek, bounded cache; test elapsed_ms="+(System.nanoTime()-t)/1000000);
    }
}
