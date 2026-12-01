package ru.reader.rsvp;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;
import androidx.documentfile.provider.DocumentFile;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Actions on committed imports only. Never resolve a nested document as the grant root. */
final class WifiDownloadActions {
    private WifiDownloadActions(){}
    static WebTransferDownloadStore.Entry ready(Context c,String id)throws IOException {
        WebTransferDownloadStore.Entry e=WebTransferDownloadStore.one(c,id);
        if(e==null||!WebTransferDownloadStore.DONE.equals(e.state)||e.uri.isEmpty())throw new IOException("Загрузка не завершена или файлы недоступны");
        if(e.kind.isEmpty()&&e.fileCount==0)e.kind=WebTransferUploadManager.category(e.name);
        return e;
    }
    private static DocumentFile document(Context c,WebTransferDownloadStore.Entry e)throws IOException{
        Uri uri=Uri.parse(e.uri);DocumentFile doc=e.fileCount>0?SafTreeDirectory.resolve(c,uri):DocumentFile.fromSingleUri(c,uri);
        if(doc==null||!doc.exists())throw new IOException("Файл или папка недоступны");
        if(!doc.getUri().equals(uri)){
            if(!DocumentsContract.getDocumentId(uri).equals(DocumentsContract.getDocumentId(doc.getUri())))throw new IOException("Не совпадает адрес документа");
        }
        if(e.fileCount>0&&(!doc.isDirectory()||DocumentsContract.getDocumentId(uri).equals(DocumentsContract.getTreeDocumentId(uri))))throw new IOException("Нельзя изменять корень хранилища");
        if(e.fileCount==0&&!doc.isFile())throw new IOException("Ожидался файл");
        return doc;
    }
    static String audioId(WebTransferDownloadStore.Entry e){return e.audioId.isEmpty()?"webtransfer:"+e.uri:e.audioId;}
    static void open(Activity a,String id)throws Exception{
        WebTransferDownloadStore.Entry e=ready(a,id);DocumentFile doc=document(a,e);
        if(DownloadFolderPicker.AUDIO.equals(e.kind)){
            String audio=audioId(e);for(AudioLibrary.Book book:AudioLibrary.load(a))if(book.id.equals(audio)){
                a.startActivity(new Intent(a,AudioPlayerActivity.class).putExtra("audio_book_id",audio).putExtra("count_usage",true));return;}
            throw new IOException("Аудиокнига не найдена в библиотеке");
        }
        if(DownloadFolderPicker.MANGA.equals(e.kind)){
            if(ComicLibrary.find(a,e.uri)==null)throw new IOException("Комикс не найден в библиотеке");
            a.startActivity(new Intent(a,ComicReaderActivity.class).putExtra("comic_uri",e.uri));return;
        }
        if(!DownloadFolderPicker.BOOK.equals(e.kind))throw new IOException("Неизвестный тип произведения");
        if(doc.isFile()){openText(a,e.uri);return;}
        ArrayList<DocumentFile> books=new ArrayList<>();collectBooks(doc,books,0);
        if(books.isEmpty())throw new IOException("В папке нет поддерживаемых книг");
        if(books.size()==1){openText(a,books.get(0).getUri().toString());return;}
        books.sort((x,y)->AudioLibrary.naturalCompare(x.getName(),y.getName()));
        String[] names=new String[books.size()];for(int i=0;i<names.length;i++)names[i]=books.get(i).getName();
        new SwipeDialogs.Builder(a).setTitle("Выберите книгу").setItems(names,(d,i)->openText(a,books.get(i).getUri().toString())).setNegativeButton("Отмена",null).show();
    }
    private static void openText(Activity a,String uri){a.startActivity(new Intent(a,ReaderActivity.class).putExtra("book_uri",uri));}
    private static void collectBooks(DocumentFile root,ArrayList<DocumentFile> out,int depth){
        if(depth>16)return;for(DocumentFile f:root.listFiles())if(f.isDirectory())collectBooks(f,out,depth+1);else if(f.isFile()&&f.getName()!=null&&f.getName().matches("(?i).*\\.(epub|fb2|txt|docx|odt|html|htm)"))out.add(f);
    }
    static void openFiles(Activity a,String id)throws Exception{
        WebTransferDownloadStore.Entry e=ready(a,id);DocumentFile doc=document(a,e);
        Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(doc.getUri(),doc.isDirectory()?DocumentsContract.Document.MIME_TYPE_DIR:(doc.getType()==null?"*/*":doc.getType())).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{a.startActivity(i);}catch(android.content.ActivityNotFoundException ex){throw new IOException("Нет файлового менеджера для этого типа. Используйте «Путь к файлам».");}
    }
    static String path(Context c,String id)throws Exception{
        WebTransferDownloadStore.Entry e=ready(c,id);return document(c,e).getUri().toString();
    }
    static boolean rename(Context c,String id,String name){
        try{WebTransferDownloadStore.Entry e=ready(c,id);name=BookTitleStore.clean(name);if(name.isEmpty())return false;
            if(DownloadFolderPicker.AUDIO.equals(e.kind)&&!BookTitleStore.renameAudio(c,audioId(e),name))return false;
            if(DownloadFolderPicker.MANGA.equals(e.kind)&&!BookTitleStore.renameComic(c,e.uri,name))return false;
            if(DownloadFolderPicker.BOOK.equals(e.kind)&&e.fileCount==0&&!BookTitleStore.renameText(c,e.uri,name))return false;
            return WebTransferDownloadStore.rename(c,id,name);
        }catch(Exception ex){return false;}
    }
    private static void mapTree(DocumentFile dir,ArrayList<String> uris,int depth)throws IOException{
        if(depth>16)throw new IOException("Слишком глубокая вложенность");uris.add(dir.getUri().toString());
        if(dir.isDirectory())for(DocumentFile child:dir.listFiles())mapTree(child,uris,depth+1);
    }
    private static void copyTree(Context c,DocumentFile source,DocumentFile dest,Map<String,String> mapped,SafeDownloadTransfer.Result result,int depth)throws Exception{
        if(depth>16)throw new IOException("Слишком глубокая вложенность");
        mapped.put(source.getUri().toString(),dest.getUri().toString());
        for(DocumentFile f:source.listFiles()){
            String name=f.getName();if(name==null||name.isEmpty()||name.equals(".")||name.equals("..")||name.contains("/"))throw new IOException("Недопустимое имя файла");
            if(f.isDirectory())copyTree(c,f,SafeDownloadTransfer.directory(dest,name),mapped,result,depth+1);
            else if(f.isFile())mapped.put(f.getUri().toString(),SafeDownloadTransfer.copyUri(c,f.getUri().toString(),dest,name,result).getUri().toString());
            else throw new IOException("Неизвестный тип файла");
        }
    }
    static synchronized SafeDownloadTransfer.Result move(Context c,String id,Uri target)throws Exception{
        WebTransferDownloadStore.Entry e=ready(c,id);DocumentFile source=document(c,e),root=DocumentFile.fromTreeUri(c,target);
        if(root==null||!root.isDirectory()||!root.canWrite())throw new IOException("Папка недоступна для записи");
        if(SafTreeDirectory.containsOrSame(source.getUri(),root.getUri()))throw new IOException("Нельзя переносить папку в саму себя");
        if(source.isDirectory()){
            ArrayList<String> originalUris=new ArrayList<>();mapTree(source,originalUris,0);
            String targetId=DocumentsContract.getDocumentId(root.getUri());
            for(String raw:originalUris){Uri child=Uri.parse(raw);if(root.getUri().getAuthority().equals(child.getAuthority())&&targetId.equals(DocumentsContract.getDocumentId(child)))throw new IOException("Нельзя переносить папку в себя");}
        }
        String name=source.getName();if(name==null||name.isEmpty())throw new IOException("Неизвестное имя файла");
        if(root.findFile(name)!=null)throw new IOException("В папке назначения уже существует это имя");
        SafeDownloadTransfer.Result result=new SafeDownloadTransfer.Result();Map<String,String> mapped=new LinkedHashMap<>();
        if(source.isDirectory())copyTree(c,source,SafeDownloadTransfer.directory(root,name),mapped,result,0);
        else mapped.put(source.getUri().toString(),SafeDownloadTransfer.copyUri(c,e.uri,root,name,result).getUri().toString());
        String newUri=mapped.get(e.uri);if(newUri==null)newUri=mapped.get(source.getUri().toString());
        if(newUri==null)throw new IOException("Не удалось определить новый адрес");
        // Migrate only known library entries; no source is removed on a migration failure.
        String stableAudio=audioId(e);
        if(DownloadFolderPicker.AUDIO.equals(e.kind)){
            ArrayList<AudioLibrary.Book> all=AudioLibrary.load(c);boolean found=false;
            for(AudioLibrary.Book b:all)if(b.id.equals(stableAudio)){found=true;for(int i=0;i<b.uris.size();i++){
                String next=mapped.get(b.uris.get(i));if(next==null)throw new IOException("Не удалось сопоставить аудиоглаву");b.uris.set(i,next);}
                if(mapped.containsKey(b.coverUri))b.coverUri=mapped.get(b.coverUri);}
            if(!found)throw new IOException("Аудиокнига отсутствует в библиотеке");
            JSONArray audioRows=new JSONArray();for(AudioLibrary.Book b:all)audioRows.put(b.json());
            if(!c.getSharedPreferences("reader",0).edit().putString(AudioLibrary.STORE,audioRows.toString()).commit())throw new IOException("Не сохранена аудиотека");
        }else if(DownloadFolderPicker.MANGA.equals(e.kind)){
            ArrayList<ComicLibrary.Comic> all=ComicLibrary.list(c);boolean found=false;
            for(ComicLibrary.Comic comic:all)if(comic.uri.equals(e.uri)){found=true;comic.uri=newUri;if(mapped.containsKey(comic.chapterId))comic.chapterId=mapped.get(comic.chapterId);}
            if(!found)throw new IOException("Комикс отсутствует в библиотеке");
            JSONArray comicRows=new JSONArray();for(ComicLibrary.Comic comic:all)comicRows.put(comic.json());
            if(!c.getSharedPreferences("reader",0).edit().putString("comics_v1",comicRows.toString()).commit())throw new IOException("Не сохранена библиотека комиксов");
            BookTitleStore.moveComicId(c,e.uri,newUri);
            String cover=c.getSharedPreferences("reader",0).getString("wifi_comic_cover:"+e.uri,"");if(mapped.containsKey(cover))c.getSharedPreferences("reader",0).edit().putString("wifi_comic_cover:"+newUri,mapped.get(cover)).commit();
        }else if(DownloadFolderPicker.BOOK.equals(e.kind)){
            JSONArray books=new JSONArray(c.getSharedPreferences("reader",0).getString("library","[]"));ArrayList<String> old=new ArrayList<>();
            for(int i=0;i<books.length();i++){JSONObject b=books.optJSONObject(i);if(b!=null&&mapped.containsKey(b.optString("uri")))old.add(b.optString("uri"));}
            if(old.isEmpty())throw new IOException("Книга отсутствует в библиотеке");
            for(String uri:old)BookUriMigration.text(c,uri,mapped.get(uri));
        }else throw new IOException("Неизвестный тип произведения");
        String cover=e.cover;for(Map.Entry<String,String> pair:mapped.entrySet())if(cover.endsWith(":"+pair.getKey())){cover=cover.substring(0,cover.length()-pair.getKey().length())+pair.getValue();break;}
        if(!WebTransferDownloadStore.relocate(c,id,newUri,cover,DownloadFolderPicker.AUDIO.equals(e.kind)?stableAudio:""))throw new IOException("Не сохранён новый адрес загрузки");
        ArrayList<String> currentUris=new ArrayList<>();mapTree(source,currentUris,0);
        if(!mapped.keySet().containsAll(currentUris)||currentUris.size()!=mapped.size()){
            result.note="Копия проверена, исходная папка изменилась во время переноса и сохранена.";return result;
        }
        if(source.delete())result.deleted=result.copied+result.existing;else result.note="Копия проверена, исходник не удалён поставщиком хранилища.";
        return result;
    }
    static synchronized void delete(Context c,String id)throws Exception{
        WebTransferDownloadStore.Entry e=ready(c,id);DocumentFile doc=document(c,e);ArrayList<String> uris=new ArrayList<>();mapTree(doc,uris,0);uris.add(e.uri);
        if(!doc.delete())throw new IOException("Хранилище не разрешило удалить файлы");
        if(DownloadFolderPicker.AUDIO.equals(e.kind)){ArrayList<AudioLibrary.Book> all=AudioLibrary.load(c);all.removeIf(b->b.id.equals(audioId(e)));AudioLibrary.save(c,all);}
        else if(DownloadFolderPicker.MANGA.equals(e.kind))ComicLibrary.remove(c,e.uri);
        else if(DownloadFolderPicker.BOOK.equals(e.kind)){
            android.content.SharedPreferences p=c.getSharedPreferences("reader",0);JSONArray old=new JSONArray(p.getString("library","[]")),keep=new JSONArray();
            for(int i=0;i<old.length();i++){JSONObject b=old.optJSONObject(i);if(b!=null&&!uris.contains(b.optString("uri")))keep.put(b);}
            if(!p.edit().putString("library",keep.toString()).commit())throw new IOException("Не обновлена библиотека");
        }
        if(!WebTransferDownloadStore.remove(c,id))throw new IOException("Не удалена запись загрузки");
    }
}
