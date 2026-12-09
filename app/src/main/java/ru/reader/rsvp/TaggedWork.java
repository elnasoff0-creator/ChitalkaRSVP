package ru.reader.rsvp;
import android.content.Context;
import android.content.Intent;
import java.util.*;
final class TaggedWork {
 final String type,id,title,detail; final int progress; final long order; final boolean favorite;
 TaggedWork(Context c,String type,String id,String title,String detail,int progress){this.type=type;this.id=id;this.title=title;this.detail=detail;this.progress=progress;order=WorkTagsStore.later(c,type,id);favorite=WorkTagsStore.favorite(c,type,id);}
 int icon(){return "audio".equals(type)?R.drawable.ic_tab_music:"comic".equals(type)?R.drawable.ic_drawer_comic:R.drawable.ic_book;}
 static ArrayList<TaggedWork> all(Context c){ArrayList<TaggedWork> a=new ArrayList<>();android.content.SharedPreferences p=c.getSharedPreferences("reader",0);
 try{org.json.JSONArray rows=new org.json.JSONArray(p.getString("library","[]"));for(int i=0;i<rows.length();i++){org.json.JSONObject o=rows.optJSONObject(i);if(o==null)continue;String id=o.optString("uri");if(id.isEmpty())continue;int n=o.optInt("wordCount"),progress=o.optInt("progress");if(n>0&&(progress>0||p.getInt("book_shared_word:"+id,-1)>=0))progress=Math.min(100,(int)((UnifiedReadingProgress.read(p,id,o.optInt("index"))+1L)*100/n));a.add(new TaggedWork(c,"text",id,BookTitleStore.title(c,BookTitleStore.TEXT,id,o.optString("title","Книга")),o.optString("author"),progress));}}catch(Exception ignored){}
 for(AudioLibrary.Book b:AudioLibrary.load(c))a.add(new TaggedWork(c,"audio",b.id,b.name,"Аудиокнига",p.getBoolean("audio_finished_v230:"+b.id,false)?100:p.getInt("audio_progress:"+b.id,0)));
 for(ComicLibrary.Comic b:ComicLibrary.list(c))a.add(new TaggedWork(c,"comic",b.uri,b.title,"Комикс",b.progressPercent()));return a;}
 void open(Context c){c.getSharedPreferences("reader",0).edit().putString("last_media_kind",type).apply();Intent i;switch(type){case "audio":i=new Intent(c,AudioPlayerActivity.class).putExtra("audio_book_id",id).putExtra("count_usage",true).putExtra("resume_audio",true);break;case "comic":i=new Intent(c,ComicReaderActivity.class).putExtra("comic_uri",id);break;default:i=new Intent(c,ReaderActivity.class).putExtra("book_uri",TranslationLinks.resume(c,id));}c.startActivity(i);}
}
