package ru.reader.rsvp;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** UI annotations only: never concatenate these strings with BookLoader.Book.text. */
final class InlineTranslationStore {
    static final class Item {
        final String id,provider,target,source,glossary;final int from,to,anchor;String value,error;boolean complete;
        Item(String id,int from,int to,int anchor,String provider,String target,String source,String glossary,String value,boolean complete,String error){this.id=id;this.from=from;this.to=to;this.anchor=anchor;this.provider=provider;this.target=target;this.source=source;this.glossary=glossary;this.value=value;this.complete=complete;this.error=error;}
        String label(){return (provider.equals("yandex")?"Яндекс Онлайн":"Google Онлайн")+" · "+target;}
    }
    static String key(String uri,String hash){return TranslationProtocol.hash(uri+"\n"+hash);}
    static String id(int from,int to,TranslationSettings settings,String text){return TranslationProtocol.key(settings.provider,settings.source,settings.target,settings.glossary,from+"|"+to+"|"+text);}
    static List<Item> load(Context c,String key,String text){ArrayList<Item> out=new ArrayList<>();try{JSONArray a=new JSONArray(c.getSharedPreferences("inline_translations_v214",0).getString(key,"[]"));for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);int from=o.getInt("from"),to=o.getInt("to"),anchor=o.getInt("anchor");if(from<0||to<=from||anchor<to||anchor>text.length())continue;out.add(new Item(o.getString("id"),from,to,anchor,o.getString("provider"),o.getString("target"),o.optString("source","auto"),o.optString("glossary",""),o.optString("value"),o.optBoolean("complete"),o.optString("error")));}}catch(Exception ignored){}return out;}
    static void save(Context c,String key,List<Item> items){try{JSONArray a=new JSONArray();for(Item i:items)a.put(new JSONObject().put("id",i.id).put("from",i.from).put("to",i.to).put("anchor",i.anchor).put("provider",i.provider).put("target",i.target).put("source",i.source).put("glossary",i.glossary).put("value",i.value).put("complete",i.complete).put("error",i.error));c.getSharedPreferences("inline_translations_v214",0).edit().putString(key,a.toString()).apply();}catch(Exception ignored){}}
}
