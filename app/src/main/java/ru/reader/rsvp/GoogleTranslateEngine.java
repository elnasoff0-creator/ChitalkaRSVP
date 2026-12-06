package ru.reader.rsvp;

import okhttp3.*;
import org.json.JSONArray;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/** Experimental public web endpoint, inspired by Readest; not Cloud Translation SLA. */
final class GoogleTranslateEngine implements TranslationEngine {
    public int maxChars(){return 1200;}
    public String translate(String text,String source,String target,BooleanSupplier cancelled)throws Exception{
        HttpUrl url=HttpUrl.get("https://translate.googleapis.com/translate_a/single").newBuilder().addQueryParameter("client","gtx").addQueryParameter("dt","t").addQueryParameter("sl",source).addQueryParameter("tl",target).addQueryParameter("q",text).build();
        JSONArray data=new JSONArray(TranslationHttpClient.execute(new Request.Builder().url(url).header("User-Agent","PROChitalka/1.11.220").build(),cancelled));
        JSONArray segments=data.optJSONArray(0);if(segments==null)throw new IOException("Некорректный ответ Google");StringBuilder result=new StringBuilder();for(int i=0;i<segments.length();i++){JSONArray segment=segments.optJSONArray(i);if(segment!=null&&!segment.isNull(0))result.append(segment.optString(0));}
        if(result.toString().trim().isEmpty())throw new IOException("Google вернул пустой перевод");return result.toString();
    }
}
