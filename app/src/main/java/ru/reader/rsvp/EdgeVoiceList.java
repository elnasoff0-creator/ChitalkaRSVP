package ru.reader.rsvp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Voice identity is the complete ShortName, never a translated display label. */
final class EdgeVoiceList {
    static final String DEFAULT="ru-RU-SvetlanaNeural";
    static final String PREVIEW_TEXT="Здравствуйте! Это проверка русского произношения. Сегодня прекрасный день для чтения книги.";
    static final int RECENT_LIMIT=5, MAX_VOICES=200;
    static final class Voice {
        final String id,name,locale,gender;
        Voice(String id,String name,String locale,String gender){this.id=id;this.name=name;this.locale=locale;this.gender=gender;}
        boolean multilingual(){return id.endsWith("MultilingualNeural");}
    }
    private static Voice v(String id,String name,String gender){return new Voice(id,name,id.substring(0,id.indexOf('-',id.indexOf('-')+1)),gender);}
    private static final Voice[] BASE={
        v(DEFAULT,"Светлана","Female"),v("ru-RU-DmitryNeural","Дмитрий","Male"),
        v("en-AU-WilliamMultilingualNeural","William","Male"),v("en-US-BrianMultilingualNeural","Brian","Male"),
        v("en-US-AvaMultilingualNeural","Ava","Female"),v("en-US-AndrewMultilingualNeural","Andrew","Male"),
        v("en-US-EmmaMultilingualNeural","Emma","Female"),v("fr-FR-VivienneMultilingualNeural","Vivienne","Female"),
        v("fr-FR-RemyMultilingualNeural","Rémy","Male"),v("de-DE-SeraphinaMultilingualNeural","Seraphina","Female"),
        v("de-DE-FlorianMultilingualNeural","Florian","Male")};
    static boolean supportedId(String id){return id!=null&&id.length()<=80&&id.matches("[a-z]{2,3}-[A-Z]{2}-[A-Za-z0-9]+Neural")&&(id.startsWith("ru-RU-")||id.endsWith("MultilingualNeural"));}
    static Voice fromId(String id,String gender){
        if(!supportedId(id))return null;
        for(Voice voice:BASE)if(voice.id.equals(id))return voice;
        int last=id.indexOf('-',id.indexOf('-')+1);if(last<0)return null;
        String name=id.substring(last+1).replaceFirst("(?:Multilingual)?Neural$","");
        return new Voice(id,name,id.substring(0,last),"Male".equalsIgnoreCase(gender)?"Male":"Female".equalsIgnoreCase(gender)?"Female":"");
    }
    static List<Voice> merge(List<Voice> remote,List<String> history,String selected){
        Map<String,Voice> all=new LinkedHashMap<>();
        for(Voice voice:BASE)all.put(voice.id,voice);
        for(Voice voice:remote)if(voice!=null&&supportedId(voice.id)&&all.size()<MAX_VOICES)all.putIfAbsent(voice.id,voice);
        for(String id:history){Voice voice=fromId(id,"");if(voice!=null)all.putIfAbsent(id,voice);}
        Voice active=fromId(selected,"");if(active!=null)all.putIfAbsent(active.id,active);
        return new ArrayList<>(all.values());
    }
    static List<String> recent(List<String> previous,String chosen){
        ArrayList<String> out=new ArrayList<>();if(supportedId(chosen))out.add(chosen);
        for(String id:previous)if(supportedId(id)&&!out.contains(id)&&out.size()<RECENT_LIMIT)out.add(id);
        return out;
    }
    static String country(Voice v){
        String name=Locale.forLanguageTag(v.locale).getDisplayCountry(new Locale("ru"));return name.isEmpty()?v.locale:name;
    }
    private EdgeVoiceList(){}
}
