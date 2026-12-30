package ru.reader.rsvp;
import java.util.*;
import java.nio.file.*;
public final class TestTranslationAndAdaptive213 {
    static void yes(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception {
        String text=("A full sentence. Unicode ё \uD83D\uDE00! Next phrase. ").repeat(50);
        for(int limit:new int[]{2,17,250,1200}){
            List<String> pieces=TranslationProtocol.split(text,limit);yes(String.join("",pieces).equals(text),"lost text");for(String p:pieces){yes(p.length()<=limit,"size cap");yes(!Character.isHighSurrogate(p.charAt(p.length()-1)),"broken Unicode");}
        }
        String a=TranslationProtocol.key("google","en","ru","",text);
        yes(!a.equals(TranslationProtocol.key("yandex","en","ru","",text)),"provider identity");
        yes(!a.equals(TranslationProtocol.key("google","en","de","",text)),"target identity");
        yes(!a.equals(TranslationProtocol.key("google","en","ru","x;y",text)),"glossary identity");
        yes(TranslationProtocol.proportional(20,0,40,100,200)==150,"position mapping");
        yes(TranslationGlossary.apply("red dragon red", "red;blue\nred dragon;wyvern").equals("wyvern blue"),"longest first");
        yes(TranslationGlossary.parse("\uFEFFОригинал;Замена\r\n\"a;b\";\"c\"\"d\"\n").get(0)[1].equals("c\"d"),"CSV quotes");
        try{TranslationGlossary.parse("\"unclosed;bad");throw new AssertionError("accepted invalid CSV");}catch(IllegalArgumentException expected){}
        List<SelectionMenuStore.Item> menu=SelectionMenuStore.decode("quote:0,copy:1,quote:1,unknown:1");
        yes(menu.size()==8&&menu.get(7).id==7&&menu.get(7).enabled&&menu.get(0).id==5&&!menu.get(0).enabled&&menu.get(1).id==1,"stable preference merge");
        for(SelectionMenuStore.Item item:menu)item.enabled=false;
        yes(SelectionMenuStore.decode(SelectionMenuStore.encode(menu)).stream().noneMatch(i->i.enabled),"all off persists");
        yes(SelectionMenuStore.decode("").stream().allMatch(i->i.enabled),"reset");
        java.io.File folder=Files.createTempDirectory("live213").toFile();EdgeSpeechLayout layout=EdgeSpeechLayout.liveForFolder(folder,"adaptive");
        yes(layout.liveMode==1&&layout.normal>=200&&layout.normal<=400,"live layout");
        String raw="Первая фраза. Следующая фраза. Ещё одна фраза.\n\nНовый абзац. Вторая фраза. Третья фраза.";
        ArrayList<SentenceChunks.Chunk> sentences=SentenceChunks.split(raw);
        ArrayList<SentenceChunks.Chunk> groups=EdgeSpeechSegments.split(raw,BookChapterIndex.empty(),EdgeSpeechSize::fits,layout);
        yes(groups.get(0).text.equals(sentences.get(0).text),"first sentence grouped");
        yes(groups.stream().anyMatch(g->g.text.equals("Новый абзац.")),"paragraph opener grouped");
        int end=0;for(SentenceChunks.Chunk g:groups){yes(g.fromWord==end,"gap or overlap");yes(g.text.equals(raw.substring(g.fromChar,g.toChar)),"text changed");end=g.toWord;}yes(end==SentenceChunks.wordPositions(raw).size(),"lost words");
        yes(EdgeSpeechLayout.liveForFolder(folder,"adaptive").normal==layout.normal,"stable grouping");
        java.io.File legacy=Files.createTempDirectory("legacy213").toFile();Files.write(legacy.toPath().resolve("old.mp3"),new byte[]{1,2,3});yes(EdgeSpeechLayout.liveForFolder(legacy,"adaptive").liveMode==0,"legacy layout invalidated");
        yes(EdgeSpeechSegments.split(raw,BookChapterIndex.empty(),EdgeSpeechSize::fits,EdgeSpeechLayout.liveForFolder(folder,"sentences")).size()==sentences.size(),"sentence mode");
        yes(EdgeSpeechLayout.forFolder(Files.createTempDirectory("bulk213").toFile()).normal>=600,"bulk mode");
        yes(EdgePrefetchPlanner.selectLive(Collections.nCopies(40,100),5000,40).size()==24,"candidate cap");
        yes(EdgePrefetchPlanner.select(Collections.nCopies(40,100),5000,40).size()==6,"legacy planner cap");
        System.out.println("PASS: translation keys, UTF-16 boundaries, glossary, selection visibility/order, adaptive and legacy grouping, candidate windows");
    }
}
