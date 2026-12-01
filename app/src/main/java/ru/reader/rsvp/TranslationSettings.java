package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;

final class TranslationSettings {
    static final String PROVIDER="translation_provider",SOURCE="translation_source",TARGET="translation_target",CONSENT="translation_network_allowed",WIFI="translation_wifi_only",GLOSSARY="translation_glossary";
    final String provider,source,target,glossary;final boolean allowed,wifi;
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("reader",0);}
    static TranslationSettings read(Context c){SharedPreferences p=prefs(c);return new TranslationSettings(p.getString(PROVIDER,"google"),p.getString(SOURCE,"auto"),p.getString(TARGET,"ru"),p.getString(GLOSSARY,""),p.getBoolean(CONSENT,false),p.getBoolean(WIFI,false));}
    TranslationSettings(String p,String s,String t,String g,boolean a,boolean w){provider="yandex".equals(p)?"yandex":"google";source=language(s,true);target=language(t,false);glossary=g==null?"":g;allowed=a;wifi=w;}
    TranslationSettings russian(){return new TranslationSettings(provider,"en","ru",glossary,allowed,wifi);}
    static String language(String value,boolean auto){String v=value==null?"":value.trim().toLowerCase(Locale.ROOT);return v.matches("[a-z]{2,3}(-[a-z]{2,8})?")&&(!v.equals("auto")||auto)?v:auto?"auto":"ru";}
    String label(){return provider.equals("yandex")?"Яндекс Онлайн":"Google Онлайн";}
}
