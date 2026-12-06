package ru.reader.rsvp;
import java.util.*;
public class Test220 {
    private static int n;
    static void yes(boolean value,String what){n++;if(!value)throw new AssertionError(what);}
    public static void main(String[] args){
        List<EdgeVoiceList.Voice> base=EdgeVoiceList.merge(Collections.emptyList(),Collections.emptyList(),EdgeVoiceList.DEFAULT);
        yes(base.size()==11,"11 built-in candidates");
        Set<String> ids=new HashSet<>();int multi=0;
        for(EdgeVoiceList.Voice v:base){yes(ids.add(v.id),"unique full id");yes(EdgeVoiceList.supportedId(v.id),"supported id");yes(EdgeVoiceList.fromId(v.id,"").name.equals(v.name),"display name remains stable");yes(!EdgeVoiceList.country(v).isEmpty(),"country");if(v.multilingual())multi++;}
        yes(multi==9,"nine multilingual candidates");
        yes(ids.contains("en-AU-WilliamMultilingualNeural"),"William multilingual");
        yes(ids.contains("fr-FR-RemyMultilingualNeural"),"Remy full identifier");
        for(String bad:new String[]{null,"","en-AU-WilliamNeural","en-US-AndrewNeural","ru-RU-<bad>Neural","fr-FR-RemyMultilingualNeural\n","../../voice","fr-FR-Fake:DragonHDLatestNeural"})yes(!EdgeVoiceList.supportedId(bad),"reject invalid or non-Russian monolingual: "+bad);
        EdgeVoiceList.Voice newVoice=EdgeVoiceList.fromId("en-GB-OllieMultilingualNeural","Male");yes(newVoice!=null&&newVoice.multilingual()&&newVoice.name.equals("Ollie")&&newVoice.locale.equals("en-GB"),"dynamic voice parsing");
        EdgeVoiceList.Voice three=EdgeVoiceList.fromId("fil-PH-SampleMultilingualNeural","Female");yes(three!=null&&three.locale.equals("fil-PH")&&three.name.equals("Sample"),"three-letter language code");
        yes(!EdgeVoiceList.supportedId("en-US-"+"A".repeat(80)+"MultilingualNeural"),"oversized SSML voice name rejected");
        List<EdgeVoiceList.Voice> updated=EdgeVoiceList.merge(Arrays.asList(newVoice,newVoice,base.get(0),null),Collections.emptyList(),EdgeVoiceList.DEFAULT);yes(updated.size()==12,"remote dedup, fallback retained");
        List<String> recent=Collections.emptyList();for(EdgeVoiceList.Voice voice:base)recent=EdgeVoiceList.recent(recent,voice.id);
        yes(recent.size()==5&&recent.get(0).equals(base.get(10).id),"recent bounded, MRU");recent=EdgeVoiceList.recent(recent,base.get(8).id);yes(recent.size()==5&&recent.get(0).equals(base.get(8).id)&&new HashSet<>(recent).size()==5,"recent dedup");
        yes(EdgeVoiceList.merge(Collections.emptyList(),Arrays.asList(newVoice.id),newVoice.id).size()==12,"selected dynamic voice survives catalog outage");
        yes(EdgeVoiceList.PREVIEW_TEXT.contains("Здравствуйте"),"Russian preview");
        for(EdgeVoiceList.Voice v:base){String env="<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='ru-RU'><voice name='"+v.id+"'><prosody pitch='+0Hz' rate='+0%' volume='+0%'></prosody></voice></speak>";yes(env.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=256,"SSML envelope allowance");}
        System.out.println("PASS: "+n+" v220 voice catalog, fallback, full IDs, MRU and SSML checks");
    }
}
