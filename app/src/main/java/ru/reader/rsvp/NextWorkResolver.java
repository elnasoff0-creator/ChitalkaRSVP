package ru.reader.rsvp;
import android.content.Context;
import android.net.Uri;
import java.util.*;
final class NextWorkResolver {
 static TaggedWork next(Context c,String type,String current){return choose(TaggedWork.all(c),type,current,w->available(c,w));}
 static TaggedWork choose(List<TaggedWork> items,String type,String current,java.util.function.Predicate<TaggedWork> available){ArrayList<TaggedWork> ordered=new ArrayList<>(items);ordered.sort(Comparator.comparingLong(w->w.order));for(TaggedWork w:ordered)if(w.order>0&&w.type.equals(type)&&!w.id.equals(current)&&w.progress<100&&available.test(w))return w;return null;}
 private static boolean available(Context c,TaggedWork w){try{if("audio".equals(w.type)){AudioLibrary.Book b=AudioLibrary.find(c,w.id);return b!=null&&!b.uris.isEmpty()&&accessible(c,b.uris.get(0));}if("comic".equals(w.type)&&w.id.startsWith("mangalib:"))return !MangaLibStorage.seriesJobs(c,w.id.substring(9)).isEmpty();return accessible(c,w.id);}catch(Exception e){return false;}}
 private static boolean accessible(Context c,String raw){Uri u=Uri.parse(raw);if("file".equals(u.getScheme())||u.getScheme()==null)return u.getPath()!=null&&new java.io.File(u.getPath()).exists();if("content".equals(u.getScheme())){try(android.database.Cursor cursor=c.getContentResolver().query(u,new String[]{"_display_name"},null,null,null)){if(cursor!=null&&cursor.moveToFirst())return true;}catch(Exception ignored){}try{androidx.documentfile.provider.DocumentFile dir=androidx.documentfile.provider.DocumentFile.fromTreeUri(c,u);return dir!=null&&dir.exists();}catch(Exception ignored){return false;}}return false;}
}
