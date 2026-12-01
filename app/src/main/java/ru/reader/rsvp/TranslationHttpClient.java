package ru.reader.rsvp;

import okhttp3.*;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** No hidden credentials, redirects or response-body logging. Never evade a 429/403. */
final class TranslationHttpClient {
    static final class HttpFailure extends IOException {final int status;final long retryAfter;HttpFailure(int status,long delay){super("Переводчик: HTTP "+status+(status==429?" — ограничение запросов":""));this.status=status;retryAfter=delay;}}
    private static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).callTimeout(30,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
    static String execute(Request request,BooleanSupplier cancelled)throws Exception{
        check(cancelled);Call call=HTTP.newCall(request); // synchronous, bounded worker only
        try(Response r=call.execute()){
            check(cancelled);if(!r.isSuccessful())throw new HttpFailure(r.code(),retryDelay(r.header("Retry-After")));
            if(r.body()==null)throw new IOException("Пустой ответ переводчика");
            java.io.InputStream in=r.body().byteStream();java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] buffer=new byte[4096];int n;
            while((n=in.read(buffer))!=-1){check(cancelled);if(out.size()+n>1024*1024)throw new IOException("Ответ переводчика слишком большой");out.write(buffer,0,n);}return out.toString("UTF-8");
        }finally{if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())call.cancel();}
    }
    static long retryDelay(String value){if(value!=null)try{return Math.max(1000,Math.multiplyExact(Long.parseLong(value.trim()),1000L));}catch(Exception ignored){}if(value!=null)try{java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z",java.util.Locale.US);return Math.max(1000,f.parse(value).getTime()-System.currentTimeMillis());}catch(Exception ignored){}return 60000;}
    static void check(BooleanSupplier cancelled)throws java.io.InterruptedIOException{if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("Перевод остановлен");}
}
