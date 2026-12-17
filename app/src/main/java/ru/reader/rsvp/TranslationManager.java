package ru.reader.rsvp;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/** One conservative request lane per provider, foreground waiters outrank Ranobes.
 * No automatic provider fallback, no unlimited retry. Cached results need no network. */
final class TranslationManager {
    private static final class Lane {boolean busy;int foreground;long next,blocked;TranslationEngine engine;Lane(TranslationEngine engine){this.engine=engine;}}
    private static final Lane GOOGLE=new Lane(new GoogleTranslateEngine()),YANDEX=new Lane(new YandexTranslateEngine());
    private static void enter(Lane lane,boolean interactive,BooleanSupplier cancel)throws Exception{synchronized(lane){if(interactive)lane.foreground++;try{while(lane.busy||(!interactive&&lane.foreground>0)){TranslationHttpClient.check(cancel);lane.wait(200);}TranslationHttpClient.check(cancel);lane.busy=true;}finally{if(interactive)lane.foreground--;}}}
    private static void leave(Lane lane){synchronized(lane){lane.busy=false;lane.notifyAll();}}
    interface Partial { void update(String value); }
    static String cached(Context c,TranslationSettings settings,String text){
        if(text.trim().isEmpty()||settings.source.equals(settings.target))return text;
        return new TranslationCache(c).get(TranslationProtocol.key(settings.provider,settings.source,settings.target,settings.glossary,text));
    }
    static void invalidate(Context c,TranslationSettings settings,String text){
        TranslationCache cache=new TranslationCache(c);
        cache.remove(TranslationProtocol.key(settings.provider,settings.source,settings.target,settings.glossary,text));
        TranslationEngine engine=settings.provider.equals("yandex")?YANDEX.engine:GOOGLE.engine;
        for(String fragment:TranslationProtocol.split(text,engine.maxChars()))cache.remove(TranslationProtocol.key(settings.provider,settings.source,settings.target,"",fragment));
    }
    static String translate(Context context,TranslationSettings settings,String text,boolean interactive,BooleanSupplier cancel)throws Exception{
        return translate(context,settings,text,interactive,cancel,null);
    }
    static String translate(Context context,TranslationSettings settings,String text,boolean interactive,BooleanSupplier cancel,Partial partial)throws Exception{
        if(text.trim().isEmpty()||settings.source.equals(settings.target))return text;
        TranslationHttpClient.check(cancel);TranslationCache cache=new TranslationCache(context);String key=TranslationProtocol.key(settings.provider,settings.source,settings.target,settings.glossary,text);String ready=cache.get(key);if(ready!=null){if(partial!=null)partial.update(ready);return ready;}
        Lane lane=settings.provider.equals("yandex")?YANDEX:GOOGLE;StringBuilder result=new StringBuilder();
        for(String fragment:TranslationProtocol.split(text,lane.engine.maxChars())){
            TranslationHttpClient.check(cancel);if(fragment.trim().isEmpty()){result.append(fragment);continue;}
            String fragmentKey=TranslationProtocol.key(settings.provider,settings.source,settings.target,"",fragment);String part=cache.get(fragmentKey);
            if(part==null){enter(lane,interactive,cancel);try{
                part=cache.get(fragmentKey);if(part==null){
                    if(!settings.allowed||!TranslationSettings.read(context).allowed)throw new IOException("Разрешите онлайн-перевод в настройках. Текст будет отправлен выбранному сервису.");
                    if(settings.wifi){ConnectivityManager cm=(ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);NetworkCapabilities nc=cm==null?null:cm.getNetworkCapabilities(cm.getActiveNetwork());if(nc==null||!nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))throw new IOException("Перевод разрешён только по Wi-Fi");}
                    long now=android.os.SystemClock.elapsedRealtime();if(lane.blocked>now)throw new IOException("Переводчик временно ограничил запросы. Повторите позднее.");
                    long wait=lane.next-now;while(wait>0){TranslationHttpClient.check(cancel);Thread.sleep(Math.min(200,wait));wait=lane.next-android.os.SystemClock.elapsedRealtime();}
                    String trimmed=fragment.trim();try{part=lane.engine.translate(trimmed,settings.source,settings.target,cancel);}catch(TranslationHttpClient.HttpFailure failure){if(failure.status==429||failure.status==403||failure.status==401)lane.blocked=android.os.SystemClock.elapsedRealtime()+Math.min(failure.retryAfter,7L*86400000L);throw failure;}finally{lane.next=android.os.SystemClock.elapsedRealtime()+350L;}
                    if(part.trim().isEmpty())throw new IOException("Получен пустой перевод");int a=fragment.indexOf(trimmed);part=fragment.substring(0,a)+part+fragment.substring(a+trimmed.length());cache.put(fragmentKey,part);
                }
            }finally{leave(lane);}}
            result.append(part);if(partial!=null)partial.update(TranslationGlossary.apply(result.toString(),settings.glossary));
        }
        // Glossary is a literal post-translation replacement list (source column = machine output).
        String translated=TranslationGlossary.apply(result.toString(),settings.glossary);cache.put(key,translated);return translated;
    }
}
