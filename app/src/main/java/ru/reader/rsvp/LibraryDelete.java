package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import androidx.documentfile.provider.DocumentFile;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;

/** Explicit deletion: only files enumerated for this work, never a user's parent folder. */
final class LibraryDelete {
    static void deleteFile(Context c,String value)throws Exception{
        String id=DownloadOperationCoordinator.token(value);{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("FILE_DELETE","START file="+id);}
        try{deleteFileImpl(c,value);{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("FILE_DELETE","COMPLETE file="+id);}}
        catch(Exception e){{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("FILE_DELETE","ERROR file="+id+" type="+e.getClass().getSimpleName());}throw e;}
    }
    private static void deleteFileImpl(Context c,String value)throws Exception{
        Uri uri=Uri.parse(value);
        if("file".equalsIgnoreCase(uri.getScheme())){
            File f=new File(uri.getPath()).getCanonicalFile();
            if(!SafeDownloadTransfer.appOwned(c,f))throw new IOException("Исходный файл вне каталога приложения: требуется доступ SAF");
            if(f.exists()&&(!f.isFile()||!f.delete()||f.exists()))throw new IOException("Не удалось удалить "+f.getName());
        }else if("content".equalsIgnoreCase(uri.getScheme())){
            DocumentFile doc=DocumentFile.fromSingleUri(c,uri);
            if(doc==null||!doc.exists())throw new IOException("Файл недоступен или нет разрешения SAF");
            if(!doc.isFile()||!doc.canWrite()||!doc.delete()||doc.exists())throw new IOException("Хранилище не разрешило удалить файл");
        }else throw new IOException("Неподдерживаемый тип файла");
    }
    static void deleteTree(File f)throws IOException{
        if(f==null||!f.exists())return;
        File[] children=f.listFiles();if(children!=null)for(File child:children)deleteTree(child);
        if(!f.delete()||f.exists()){{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("FILE_DELETE","ERROR tree="+DownloadOperationCoordinator.token(f.getPath()));}throw new IOException("Не удалось удалить "+f.getName());}
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("FILE_DELETE","COMPLETE tree="+DownloadOperationCoordinator.token(f.getPath()));}
    }
    static void forgetProgress(Context c,String uri){
        SharedPreferences p=c.getSharedPreferences("reader",0);SharedPreferences.Editor ed=p.edit();
        for(String prefix:new String[]{"position:","tts_word:","viewport:","book_words:","book_shared_word:","book_shared_chapter:","book_title:","book_author:","bookmarks_v2:","bookmark:","book_usage:","reader_chapter_labels_v162:","reading_position:","reader_scroll:","tts_pos:"})ed.remove(prefix+uri);
        ed.commit();
    }
    static void preflight(Context c,String value)throws Exception{
        Uri u=Uri.parse(value);
        if("file".equalsIgnoreCase(u.getScheme())){File f=new File(u.getPath()).getCanonicalFile();if(!SafeDownloadTransfer.appOwned(c,f)||(f.exists()&&(!f.isFile()||!f.canWrite())))throw new IOException("Нет доступа к исходному файлу");}
        else if("content".equalsIgnoreCase(u.getScheme())){DocumentFile d=DocumentFile.fromSingleUri(c,u);if(d==null||!d.isFile()||!d.canWrite())throw new IOException("Нет разрешения на удаление файла");}
        else throw new IOException("Неподдерживаемый тип файла");
    }
    static void removeTextRecord(Context c,String uri)throws Exception{
        SharedPreferences p=c.getSharedPreferences("reader",0);org.json.JSONArray old=new org.json.JSONArray(p.getString("library","[]")),next=new org.json.JSONArray();
        for(int i=0;i<old.length();i++){org.json.JSONObject row=old.optJSONObject(i);if(row!=null&&!uri.equals(row.optString("uri")))next.put(row);}
        SharedPreferences.Editor ed=p.edit().putString("library",next.toString());if(uri.equals(p.getString("uri","")))ed.remove("uri");if(!ed.commit())throw new IOException("Не удалось обновить библиотеку");WorkTagsStore.remove(c,"text",uri);
    }
    static void text(Context c,String uri,String title)throws Exception{
        // A shared download batch is not implicitly deleted with a single library entry.
        for(DownloadsRepository.Item d:WebPageImporter.source(c,uri).isEmpty()?DownloadsRepository.load(c,null):new ArrayList<DownloadsRepository.Item>()){
            if(DownloadsRepository.EDGE.equals(d.type))continue;
            if(uri.equals(d.bookUri))throw new IOException("Удалите связанную загрузку в разделе Загрузки, чтобы безопасно удалить её файлы");
            if(d.link!=null)for(LinkDownloadStore.Entry f:d.link.files)if(uri.equals(f.savedUri))throw new IOException("Файл связан с пакетной загрузкой. Управляйте им в разделе Загрузки");
        }
        preflight(c,uri);
        DownloadsRepository.Item edge=WebPageImporter.source(c,uri).isEmpty()?DownloadsRepository.loadOne(c,"edge:"+uri):DownloadsRepository.webMutation(c,uri);
        if(edge==null)throw new IOException("Не найдена книга");
        DownloadOperationCoordinator.run(c,edge,()->{
            String original=BookUriMigration.legacy(c,uri);
            if(EdgeFolderPicker.available(c)&&(!WebPageImporter.temporary(c,uri)||EdgeFullBookStore.find(c,uri,title)!=null)&&!EdgeChapterArchive.deleteSavedBook(c,uri))throw new IOException("Не удалось удалить подготовленные аудиоглавы");
            if(!EdgeFolderPicker.available(c)&&EdgeFullBookStore.find(c,uri,title)!=null)throw new IOException("Восстановите доступ к папке Edge TTS");
            EdgeFullBookStore.Job job=EdgeFullBookStore.find(c,uri,title);
            if(job!=null)deleteTree(job.directory);
            deleteTree(EdgeBookStorage.bookFolder(c,uri,title));
            if(!WebPageImporter.source(c,uri).isEmpty())WebPageImporter.delete(c,uri);else deleteFile(c,uri);
            ReaderBookCache.invalidate(c,Uri.parse(uri));UnifiedBookSession.invalidate(uri);
            CoverLoader.target(c,uri).delete();CoverImageLoader.invalidateBook(c,uri);MainActivity.invalidateBookCover(uri);
            try(ReaderAnnotationsStore store=new ReaderAnnotationsStore(c)){store.deleteBook(original);if(!original.equals(uri))store.deleteBook(uri);}
            forgetProgress(c,uri);if(!original.equals(uri))forgetProgress(c,original);
            BookTitleStore.forget(c,BookTitleStore.TEXT,uri);BookTitleStore.forget(c,BookTitleStore.DOWNLOAD,"edge:"+uri);
            DownloadsRepository.hideEdge(c,uri);DownloadArchiveStore.removedFiles(c,"edge:"+uri);removeTextRecord(c,uri);
        });
    }
    static void audio(Context c,AudioLibrary.Book b)throws Exception{
        AudioPlaybackService.stopForMutation(b.id,"");
        HashSet<String> shared=new HashSet<>();for(AudioLibrary.Book other:AudioLibrary.load(c))if(!b.id.equals(other.id))shared.addAll(other.uris);
        for(String uri:b.uris)if(shared.contains(uri))throw new IOException("Файл используется другой аудиокнигой");
        String id=b.id.startsWith("url:")?"audio:"+b.id.substring(4):b.id.startsWith("direct:")?"link:"+b.id.substring(7):"";
        DownloadsRepository.Item item=id.isEmpty()?null:DownloadsRepository.loadOne(c,id);
        if(item!=null&&item.link!=null)for(LinkDownloadStore.Entry f:item.link.files)if(!"mp3".equals(f.format))throw new IOException("Смешанная загрузка: удалите выбранные файлы в разделе Загрузки");
        for(String uri:b.uris)preflight(c,uri);
        if(item!=null)DownloadOperationCoordinator.run(c,item,()->{
            for(String uri:b.uris)deleteFile(c,uri);
            if(item.job!=null)BookImportManager.remove(c,item.job,true);
            if(item.link!=null)LinkDownloadStore.remove(c,item.link.id);
            DownloadArchiveStore.removedFiles(c,item.id);
        });else for(String uri:b.uris)deleteFile(c,uri);
        ArrayList<AudioLibrary.Book> all=AudioLibrary.load(c);all.removeIf(x->x.id.equals(b.id));AudioLibrary.save(c,all);
        SharedPreferences p=c.getSharedPreferences("reader",0);SharedPreferences.Editor ed=p.edit();
        for(String prefix:new String[]{"audio_segment:","audio_pos:","audio_cover:","audio_progress:","audio_finished_v230:"})ed.remove(prefix+b.id);
        if(b.id.equals(p.getString("audio_last_book","")))ed.remove("audio_last_book");ed.commit();
        BookTitleStore.forget(c,BookTitleStore.AUDIO,b.id);WorkTagsStore.remove(c,"audio",b.id);
    }
    static void comic(Context c,ComicLibrary.Comic item)throws Exception{
        if(item.uri.startsWith("mangalib:")){
            DownloadsRepository.Item d=DownloadsRepository.loadOne(c,"manga:"+item.uri.substring(9));
            if(d==null)throw new IOException("Загрузка манги не найдена");
            DownloadOperationCoordinator.run(c,d,()->{DownloadArchiveStore.Entry e=new DownloadArchiveStore.Entry();e.id=d.id;e.type=d.type;e.source=d.source;e.bookUri=d.bookUri;DownloadArchiveDelete.delete(c,e);DownloadArchiveStore.removedFiles(c,d.id);});
        }else{
            DocumentFile single=ComicLibrary.single(c,item);
            if("pdf".equals(item.kind)||single!=null&&single.isFile())deleteFile(c,item.uri);
            else{
                DocumentFile root=ComicLibrary.tree(c,item);if(root==null||!root.isDirectory())throw new IOException("Папка комикса недоступна");
                HashSet<String> files=new HashSet<>();
                for(ComicLibrary.Chapter chapter:ComicLibrary.chapters(c,item)){
                    if(chapter.pdfUri!=null)files.add(chapter.pdfUri.toString());
                    if(chapter.archiveFile!=null)files.add(chapter.archiveFile.getUri().toString());
                    if(chapter.htmlFile!=null)throw new IOException("HTML-комикс со связанными ресурсами: безопасное удаление папки пока не поддерживается");
                    if("images".equals(chapter.type))for(String path:chapter.imagePaths){DocumentFile f=root;for(String part:path.split("/")){if(f==null)break;f=f.findFile(part);}if(f==null||!f.isFile())throw new IOException("Не найдена страница");files.add(f.getUri().toString());}
                }
                if(files.isEmpty())throw new IOException("Не найдены файлы комикса");
                for(String file:files)preflight(c,file);for(String file:files)deleteFile(c,file);
            }
        }
        ComicCovers.invalidate(c,item.uri);ComicLibrary.remove(c,item.uri);BookTitleStore.forget(c,BookTitleStore.COMIC,item.uri);
    }
}
