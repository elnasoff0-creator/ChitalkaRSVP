package ru.reader.rsvp;
import java.nio.*;
import java.util.*;
final class Test219 {
    static int checks;
    static void yes(boolean value,String what){checks++;if(!value)throw new AssertionError(what);}
    public static void main(String[] args){
        for(String text:new String[]{"!","?","...","…","... !","!?","— — —","***","◆ ◆ ◆","«»","\u200b","\u00a0"})
            yes(EdgeSpeechTextTransform.nonSpeech(text),"skip "+text);
        for(String text:new String[]{"— Э...!?","+10000","3.14","А. С. Пушкин","Я","1","+","%","€","温度","а́","Что?!","... ! В тот день"})
            yes(!EdgeSpeechTextTransform.nonSpeech(text),"keep "+text);
        String raw="Так вот какова мощь «Медного меча +10000»... !\n\nВ тот день гильдию посетили.";
        ArrayList<SentenceChunks.Chunk> parts=EdgeSentenceBoundary.split(raw);
        yes(parts.size()==3,"old archive sentence ranges retained");
        yes(parts.get(1).text.equals("!")&&parts.get(2).fromWord==parts.get(1).toWord,"original offsets stable");
        EdgeSpeechTextTransform.Options options=new EdgeSpeechTextTransform.Options("off",",","");
        yes(options.apply(parts.get(1).text).skipSynthesis(),"detached punctuation not a network request");
        yes(!options.apply(parts.get(2).text).skipSynthesis(),"next sentence kept");
        yes(EdgeReadestPolicy.gapAfter(raw,parts.get(0).toChar,parts.get(0).text,false)==300,"detached expressive pause");
        yes(EdgeReadestPolicy.gapAfter("Да. ! Нет.",3,"Да.",false)==300,"lookahead !");
        yes(EdgeReadestPolicy.gapAfter("Да. Нет.",3,"Да.",false)==150,"ordinary gap");
        int rate=24000;byte[] pcm=new byte[rate*4];for(int i=4800;i<rate;i++){pcm[2*i]=(byte)0x80;pcm[2*i+1]=12;}
        var b=EdgeReadestPolicy.bounds(pcm,rate,1);yes(b.safe,"PCM bounds");
        byte[] cropped=Arrays.copyOfRange(pcm,b.first*2,b.last*2);
        var entry=EdgePcmMemory.store("test",cropped,b);yes(entry!=null,"allocate");
        for(int speed=5;speed<=50;speed++){
            var wave=new EdgePcmMemory.Wave(entry,300,speed/10f);byte[] all=new byte[(int)wave.size];
            int total=0;Random rng=new Random(speed);while(total<all.length){int len=Math.min(all.length-total,1+rng.nextInt(3000));int n=wave.read(total,all,total,len);yes(n==len,"partial read");total+=n;}
            yes(new String(all,0,4,java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF"),"WAV header in memory");
            yes(ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN).getInt(40)==all.length-44,"valid length");
            yes(Arrays.equals(cropped,Arrays.copyOfRange(all,44,44+cropped.length)),"speech exactly retained");
            for(int i=44+cropped.length;i<all.length;i++)if(all[i]!=0)throw new AssertionError("nonzero padding");
            yes(wave.read(wave.size,new byte[1],0,1)==-1,"EOF");
        }
        EdgePcmMemory.retainForRetime(entry);EdgePcmMemory.release(entry);yes(EdgePcmMemory.bytes()==cropped.length,"reuse on speed switch");
        var same=EdgePcmMemory.acquire("test");yes(same==entry,"no decode for retime");EdgePcmMemory.release(same);yes(EdgePcmMemory.bytes()==0,"release after use");
        var large=EdgePcmMemory.store("large",new byte[EdgePcmMemory.LIMIT-2],b);yes(large!=null,"budget allocate");yes(EdgePcmMemory.store("too",new byte[3],b)==null,"pinned budget enforced");EdgePcmMemory.release(large);yes(EdgePcmMemory.bytes()==0,"budget restored");
        System.out.println("PASS: "+checks+" v219 punctuation, old index, in-memory PCM stream, retiming, memory budget checks");
    }
}
