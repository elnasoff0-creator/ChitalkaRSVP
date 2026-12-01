package ru.reader.rsvp;

import okhttp3.*;
import org.json.*;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/** Experimental Yandex web session protocol. Retain one session; stop on denial. */
final class YandexTranslateEngine implements TranslationEngine {
    private String session="";private long expires;private final String uid=new java.math.BigInteger(63,new java.security.SecureRandom()).toString();
    public int maxChars(){return 250;}
    private HttpUrl.Builder params(String endpoint){return HttpUrl.get(endpoint).newBuilder().addQueryParameter("srv","tr-text").addQueryParameter("yu",uid).addQueryParameter("yum",Long.toString(System.currentTimeMillis()*1000L));}
    private Request request(HttpUrl url,RequestBody body){return new Request.Builder().url(url).header("User-Agent","PROChitalka/1.11.213").header("Origin","https://translate.yandex.ru").header("Referer","https://translate.yandex.ru/").post(body).build();}
    private String session(BooleanSupplier cancelled)throws Exception{
        if(!session.isEmpty()&&expires>System.currentTimeMillis()+1000)return session;
        JSONObject response=new JSONObject(TranslationHttpClient.execute(request(params("https://translate.yandex.ru/props/api/v1.0/sessions").build(),new FormBody.Builder().build()),cancelled));
        JSONObject s=response.getJSONObject("session");String id=s.getString("id");long until=(s.getLong("creationTimestamp")+s.getLong("maxAge"))*1000L;
        if(id.isEmpty()||until<=System.currentTimeMillis())throw new IOException("Не удалось получить сессию Яндекса");session=id;expires=until;return session;
    }
    public String translate(String text,String source,String target,BooleanSupplier cancelled)throws Exception{
        String sid=session(cancelled);HttpUrl.Builder url=params("https://translate.yandex.net/api/v1/tr.json/translate").addQueryParameter("sid",sid+"-5-0").addQueryParameter("target_lang",target).addQueryParameter("reason","paste").addQueryParameter("format","text").addQueryParameter("strategy","0").addQueryParameter("disable_cache","false").addQueryParameter("ajax","1");if(!source.equals("auto"))url.addQueryParameter("source_lang",source);
        JSONObject data=new JSONObject(TranslationHttpClient.execute(request(url.build(),new FormBody.Builder().add("options","0").add("text",text).build()),cancelled));int code=data.optInt("code",0);
        if(code!=200)throw new TranslationHttpClient.HttpFailure(code,60000L);
        JSONArray items=data.getJSONArray("text");StringBuilder result=new StringBuilder();for(int i=0;i<items.length();i++)result.append(items.getString(i));if(result.toString().trim().isEmpty())throw new IOException("Яндекс вернул пустой перевод");return result.toString();
    }
}
