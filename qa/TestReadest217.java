package ru.reader.rsvp;
import java.io.File;
import java.nio.file.Files;
public final class TestReadest217 {
    static int checks;
    static void yes(boolean value,String what){checks++;if(!value)throw new AssertionError(what);}
    static void sample(byte[] b,int at,int v){b[at*2]=(byte)v;b[at*2+1]=(byte)(v>>8);}
    public static void main(String[] args)throws Exception{
        int rate=24000;
        for(int i=1;i<=200;i++){
            int head=rate/10+i, tail=rate/5+i, speech=rate/2;
            byte[] pcm=new byte[(head+speech+tail)*2];
            for(int n=head;n<head+speech;n++)if(n<head+speech/3||n>head+speech*2/3)sample(pcm,n,2000);
            EdgeReadestPolicy.Bounds b=EdgeReadestPolicy.bounds(pcm,rate,1);
            yes(b.safe&&b.first==head-480&&b.last==head+speech+1200,"edge bounds");
            yes(pcm[(head+speech/2)*2]==0,"internal pause preserved");
            for(int speed=5;speed<=50;speed++){
                float v=speed/10f;int gap=EdgeReadestPolicy.gapMs(150,v);int pad=EdgeReadestPolicy.appendedFrames(b,150,v);
                yes(Math.abs((70+pad*1000d/rate)/v-gap)<2.1,"speed gap scaled once");
                yes(EdgeReadestPolicy.sourceTime(EdgeReadestPolicy.playbackTime(300,b.startMs()),b.startMs(),b.endMs())==300,"source-time roundtrip");
            }
        }
        yes(!EdgeReadestPolicy.bounds(new byte[rate*2],rate,1).safe,"silence fallback");
        byte[] tiny=new byte[20];sample(tiny,4,3000);yes(!EdgeReadestPolicy.bounds(tiny,rate,1).safe,"short fallback");
        byte[] weak=new byte[rate*2];for(int i=5000;i<20000;i++)sample(weak,i,200);yes(!EdgeReadestPolicy.bounds(weak,rate,1).safe,"quiet fallback");
        for(String s:new String[]{"***","* * *","———","◆ ◆ ◆","==========","  "})yes(EdgeReadestPolicy.decorative(s),"decorative");
        for(String s:new String[]{"+25 °C","3.14","А. С. Пушкин","Он...","Что?!","...","(1)"})yes(!EdgeReadestPolicy.decorative(s),"meaningful");
        yes(EdgeReadestPolicy.baseGap("Куда?\"",false)==300,"closing quote");yes(EdgeReadestPolicy.baseGap("Да.",false)==150,"ordinary");yes(EdgeReadestPolicy.gapAfter("Да.\r\n\r\nНет.",3,"Да.",false)==300,"paragraph");
        String slug="261770--tsuihou-sareta-cheat-fuyo-majutsushi-wa-kimama-na-second-life-o-ouka-suru-ore-wa-buki-dake-ja-naku-arayuru-mono-ni-kyouka-point-o-fuyo-dekiru-shi-ore-no-ishi-de-itsudemo-kouka-o-kaijo-dekiru-kedo-nokotta-hitotachi-daijoubu";
        String link="https://ranobelib.me/ru/book/"+slug;
        yes(LibTitleSlug.fromLink(link,true).equals(slug),"original long RanobeLIB URL");
        yes(LibTitleSlug.fromLink("https://mangalib.me/ru/manga/"+slug+"?test=1",false).equals(slug),"MangaLIB URL");
        yes(LibTitleSlug.fromLink("https://ranobelib.me.evil.org/ru/book/"+slug,true).isEmpty(),"reject foreign host");
        yes(LibTitleSlug.valid("1--"+"a".repeat(1024))&&!LibTitleSlug.valid("1--"+"a".repeat(1025)),"length limits");
        yes(!LibTitleSlug.valid("1--../bad")&&!LibTitleSlug.valid("x--valid"),"invalid identifiers");
        yes(LibTitleSlug.localName(slug).length()<90&&LibTitleSlug.localName(slug).equals(LibTitleSlug.localName(slug)),"stable local key");
        yes(LibTitleSlug.localName("1--short").equals("1--short"),"legacy directory");
        File root=Files.createTempDirectory("slug217").toFile();File legacy=new File(root,slug);yes(legacy.mkdir(),"existing long directory");yes(LibTitleSlug.folder(root,slug).equals(legacy),"legacy preserved");legacy.delete();root.delete();
        yes(RanobeLibCoverUrls.fromCoverId(slug,"f7197afb-2b01-4747-8742-5da2c90092a1").contains(slug.substring(8)),"full long cover path");
        System.out.println("PASS: "+checks+" pure JVM assertions (PCM, timing, gaps, full slug, paths, cover)");
        System.out.println("RanobeLIB slug chars="+slug.length()+", title chars="+(slug.length()-8)+", URL chars="+link.length());
    }
}
