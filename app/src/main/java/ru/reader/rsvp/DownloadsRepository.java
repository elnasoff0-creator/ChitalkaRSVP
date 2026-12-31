package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Read-only projection of two INDEPENDENT downloader stores. Never copies downloaded MP3. */
final class DownloadsRepository {
    static final String TRANSLATION="translation",AUDIO="audiobook",EDGE="edge",LINK="direct_link",MANGA="mangalib",RANOBE="ranobelib",RANOBES="ranobes",WIFI="wifi";
    static final String HIDDEN_EDGE="hidden_edge_downloads_v1";
    static final class Item {
        String type="",id="",title="",sourceTitle="",cover="",source="",bookUri="",status="",description="";
        String voice="",author="",narrator="",provider="",format="";
        int done,total,coveragePercent;
        long downloadedBytes,totalBytes;
        boolean ready,running,paused,failed,unknownTotal,previewOnly,confirmedReady;
        File folder;
        BookImportManager.Job job;
        LinkDownloadStore.Batch link;
        EdgeFullBookStore.Job fullJob;
    }
    private DownloadsRepository(){}
    static synchronized void storeEdgeMeta(File bookDir,String bookUri,String title,int words){
        try{
            if(bookDir==null||!bookDir.isDirectory())return;
            JSONObject existing=readJson(new File(bookDir,"book.json"));
            if(words<=0 && existing!=null && bookUri.equals(existing.optString("bookUri")))
                words=existing.optInt("words",0);
            JSONObject data=new JSONObject();data.put("bookUri",bookUri);data.put("title",title);
            data.put("words",words);data.put("savedAt",System.currentTimeMillis());
            android.util.AtomicFile file=new android.util.AtomicFile(new File(bookDir,"book.json"));
            FileOutputStream out=null;
            try{out=file.startWrite();out.write(data.toString().getBytes(StandardCharsets.UTF_8));file.finishWrite(out);}
            catch(Exception e){if(out!=null)file.failWrite(out);throw e;}
        }catch(Exception e){if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_SAVE","BOOK_META_FAILED "+e.getClass().getSimpleName());}
    }
    private static JSONObject readJson(File f){try{
        if(!f.isFile()||f.length()>4*1024*1024L||f.length()<2)return null;
        byte[] bytes=new byte[(int)f.length()];int offset=0;
        try(FileInputStream in=new FileInputStream(f)){int n;while(offset<bytes.length&&(n=in.read(bytes,offset,bytes.length-offset))>0)offset+=n;}
        return new JSONObject(new String(bytes,0,offset,StandardCharsets.UTF_8));
    }catch(Exception ignored){return null;}}
    private static JSONArray readArray(File f){try{
        if(!f.isFile()||f.length()>4*1024*1024L)return new JSONArray();
        byte[] data=new byte[(int)f.length()];int count=0;
        try(FileInputStream in=new FileInputStream(f)){int n;while(count<data.length&&(n=in.read(data,count,data.length-count))>0)count+=n;}
        return new JSONArray(new String(data,0,count,StandardCharsets.UTF_8));
    }catch(Exception ignored){return new JSONArray();}}
    private static Item fromAudio(Context context,BookImportManager.Job job){
        Item item=new Item();item.type=AUDIO;item.job=job;item.id="audio:"+job.source;
        item.source=job.source;item.title=job.title.isEmpty()?"Аудиокнига":job.title;
        item.provider="Книга в ухе";item.format="MP3";item.author=job.author;item.narrator=job.narrator;
        String localCover=AudiobookCoverStore.localUri(context,job);
        item.cover=localCover.isEmpty()?job.cover:localCover;
        item.folder=BookImportManager.directory(context,job);
        item.paused=job.paused||"paused".equals(job.status);
        item.failed="error".equals(job.status);
        item.running="running".equals(job.status)&&!job.paused;
        for(int i=0;i<job.states.size();i++){
            int state=job.states.get(i);if(state<0)continue;
            item.total++;
            File file=BookImportManager.trackFile(context,job,i);
            if(state==100&&!BookImportManager.relocated(job,i).isEmpty()){item.done++;}
            else if(state==100&&file.isFile()&&file.length()>1024){item.done++;item.downloadedBytes+=file.length();}
            else if(file.isFile())item.downloadedBytes+=file.length();
        }
        item.ready=item.total>0&&item.done==item.total;
        item.confirmedReady=item.ready;
        if(item.ready){item.running=false;item.status="Скачано";}
        else if(item.failed)item.status="Ошибка";
        else if(item.running)item.status="Скачивается";
        else if(item.paused)item.status="Приостановлено";
        else if(job.cancelled)item.status="Отменено";
        else item.status="Ожидает";
        item.description="Глав: "+item.done+" из "+item.total;
        if(item.downloadedBytes>0)item.description+=" · "+String.format(Locale.ROOT,"%.1f МБ",item.downloadedBytes/1048576.0);
        return item;
    }
    private static Item fromEdge(Context ctx,File bookDir,String uri,String title,int totalWords,EdgeStreamingService live){
        File audio=new File(bookDir,"EdgeTTS");
        EdgeFullBookStore.Job full=EdgeFullBookStore.find(ctx,uri,title);
        ArrayList<EdgeOfflineIndex.Segment> saved=EdgeAudioManager.segments(audio);
        // Old releases may have completed MP3 files but no surviving sentence index.
        long localBytes=0;int localFiles=0;
        HashSet<String> counted=new HashSet<>();
        for(EdgeOfflineIndex.Segment segment:saved)if(counted.add(segment.key)){localFiles++;localBytes+=segment.bytes;}
        if(saved.isEmpty()){
            File[] mp3=audio.listFiles(f->f.getName().matches("[a-f0-9]{64}\\.mp3")&&EdgeAudioManager.ready(f));
            if(mp3!=null)for(File f:mp3){localFiles++;localBytes+=f.length();}
        }
        if(localFiles==0&&saved.isEmpty()&&full==null&&(live==null||!uri.equals(live.bookUri())||live.snapshot().isEmpty()))return null;
        Item item=new Item();item.type=EDGE;item.bookUri=uri;item.id="edge:"+uri;
        item.title=title.isEmpty()?"Текстовая книга":title;item.cover=uri;item.folder=audio;item.provider="Edge TTS";item.format="MP3";
        EdgeOfflineIndex.Stats coverage=EdgeOfflineIndex.stats(saved,0,Math.max(0,totalWords));
        item.done=coverage.files;
        item.total=saved.size();
        item.coveragePercent=coverage.percent();
        item.downloadedBytes=Math.max(coverage.bytes,localBytes);
        item.done=Math.max(item.done,localFiles);item.total=Math.max(item.total,localFiles);
        item.ready=coverage.complete();item.unknownTotal=totalWords<=0;
        if(item.ready){
            ArrayList<String> toc=EdgeTocSnapshot.load(ctx,uri);
            EdgeChapterArchive.ChapterSnapshot committed=EdgeChapterArchive.snapshot(ctx,uri,title);
            if(toc==null||toc.isEmpty())item.confirmedReady=!committed.states.isEmpty();
            else{
                item.confirmedReady=true;
                for(int n=0;n<toc.size();n++)if(committed.state(n)==0){item.confirmedReady=false;break;}
            }
        }
        if(live!=null&&uri.equals(live.bookUri())){
            item.running=live.isActive();item.voice=live.voice();
            if(totalWords<=0)item.total=Math.max(item.total,live.snapshot().size());
        }
        if(full!=null){
            item.fullJob=full;item.voice=full.voice;
            // The service updates durable counts after each completed fragment.
            // Avoid hundreds of file stats and parsing a large manifest on every UI refresh.
            item.total=full.total;
            item.done=Math.min(item.total,Math.max(0,full.done));
            item.ready=coverage.complete();
            item.running=EdgeFullBookService.isServiceAlive()&&(
                EdgeFullBookStore.RUNNING.equals(full.status)||EdgeFullBookStore.QUEUED.equals(full.status)||
                EdgeFullBookStore.WAITING.equals(full.status)||EdgeFullBookStore.SAVING.equals(full.status));
            item.paused=EdgeFullBookStore.PAUSED.equals(full.status)
                ||(!EdgeFullBookService.isServiceAlive()&&(
                    EdgeFullBookStore.RUNNING.equals(full.status)||EdgeFullBookStore.QUEUED.equals(full.status)||
                    EdgeFullBookStore.WAITING.equals(full.status)||EdgeFullBookStore.SAVING.equals(full.status)));
            item.failed=EdgeFullBookStore.FAILED.equals(full.status);
            item.unknownTotal=item.total==0;
            if(item.ready)item.status="Завершено";
            else if(item.failed)item.status="Ошибка подготовки";
            else if(item.paused)item.status="Приостановлено";
            else if(item.running&&EdgeFullBookStore.WAITING.equals(full.status))item.status="Ожидание Edge TTS";
            else if(item.running&&EdgeFullBookStore.SAVING.equals(full.status))item.status="Сохранение главы";
            else if(item.running)item.status="Подготовка аудиокниги";
            else item.status="Частично подготовлено";
            item.description="Сохранено "+coverage.percent()+"% текста · "+coverage.files+" MP3 · "+String.format(Locale.ROOT,"%.1f МБ",coverage.bytes/1048576.0)+" · подготовка "+item.done+"/"+item.total;
            if(item.failed&&!full.error.isEmpty())item.description+=" · "+full.error;
            return item;
        }
        item.status=item.ready?"Подготовлено":item.running?"Скачивается":item.done>0?"Частично подготовлено":"Ожидает";
        item.description=(totalWords>0?"Сохранено "+coverage.percent()+"% текста · ":"")+localFiles+" фрагм. · "+String.format(Locale.ROOT,"%.1f МБ",item.downloadedBytes/1048576.0);
        if(item.voice.isEmpty())item.voice="";
        return item;
    }
    private static Item fromLink(LinkDownloadStore.Batch b){
        Item item=new Item();item.type=LINK;item.id="link:"+b.id;item.link=b;
        // Prefer the actual file name (book metadata when available) over a generic batch title.
        if(b.files.isEmpty())item.title=b.title;
        else {
            LinkDownloadStore.Entry first=b.files.get(0);
            item.title=first.displayTitle.isEmpty()?first.name:first.displayTitle;
            if(b.files.size()>1)item.title+=" · ещё "+(b.files.size()-1)+" файлов";
        }
        item.provider="По ссылке";item.format=b.files.isEmpty()?"":b.files.get(0).format.toUpperCase(Locale.ROOT);item.status="Скачивание по ссылке";item.total=b.files.size();item.done=b.completed();
        item.ready=item.total>0&&item.done==item.total;
        item.confirmedReady=item.ready;
        item.running="running".equals(b.status);item.paused="paused".equals(b.status);
        item.failed="error".equals(b.status);item.unknownTotal=true;
        if(item.ready)item.status="Скачано";else if(item.failed)item.status="Ошибка";
        else if(item.running)item.status="Скачивается";else if(item.paused)item.status="Приостановлено";
        else if("cancelled".equals(b.status))item.status="Отменено";else item.status="Ожидает";
        item.description="Файлов: "+item.done+" из "+item.total+" · "+b.treeLabel+(b.subfolder.isEmpty()?"":" / "+b.subfolder);
        for(LinkDownloadStore.Entry e:b.files)item.downloadedBytes+=e.bytes;
        return item;
    }
    /** One persistent transfer per card, with a real byte-based progress bar. */
    private static Item fromWifi(WebTransferDownloadStore.Entry record){
        Item item=new Item();item.type=WIFI;item.id=record.id;item.title=record.displayName.isEmpty()?record.name:record.displayName;
        item.source=record.id;item.sourceTitle=record.name;item.provider="Wi-Fi";
        item.bookUri=record.uri;item.cover=!record.cover.isEmpty()?record.cover:record.uri.isEmpty()?"":"wifi-cover:"+record.name.substring(record.name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT)+":"+record.uri;
        int dot=record.name.lastIndexOf('.');item.format=record.fileCount>0?"Папка · "+record.fileCount+" файлов":dot>=0?record.name.substring(dot+1).toUpperCase(Locale.ROOT):"";
        item.totalBytes=Math.max(0,record.total);item.downloadedBytes=Math.max(0,record.received);
        item.coveragePercent=record.total>0?(int)Math.min(100,(double)record.received*100/record.total):0;
        item.total=100;item.done=item.coveragePercent;
        String state=record.state;
        item.ready=WebTransferDownloadStore.DONE.equals(state);
        item.confirmedReady=item.ready;
        item.running=WebTransferDownloadStore.WAITING.equals(state)||WebTransferDownloadStore.RUNNING.equals(state)
            ||WebTransferDownloadStore.IMPORTING.equals(state);
        item.failed=WebTransferDownloadStore.ERROR.equals(state)||WebTransferDownloadStore.DUPLICATE.equals(state);
        item.paused=WebTransferDownloadStore.CANCELLED.equals(state);
        item.status=item.ready?"Готово":WebTransferDownloadStore.IMPORTING.equals(state)?"Импорт в библиотеку":
            WebTransferDownloadStore.WAITING.equals(state)?"Ожидает":WebTransferDownloadStore.RUNNING.equals(state)?"Передача":
            WebTransferDownloadStore.CANCELLED.equals(state)?"Отменено":WebTransferDownloadStore.DUPLICATE.equals(state)?"Дубликат":"Ошибка";
        item.description=String.format(Locale.ROOT,"Wi-Fi · %.1f из %.1f МБ",item.downloadedBytes/1048576.0,item.totalBytes/1048576.0);
        if(record.message!=null&&!record.message.isEmpty())item.description+=" · "+record.message;
        return item;
    }
    static ArrayList<Item> load(Context ctx,EdgeStreamingService live){return load(ctx,live,null);}
    /** Rehydrate a single job; never traverse unrelated download providers. */
    static Item webMutation(Context ctx,String uri){
        Item item=new Item();item.type=EDGE;item.id="edge:"+uri;item.bookUri=uri;
        item.title=WebPageImporter.title(ctx,uri);item.sourceTitle=item.title;item.cover=uri;
        item.provider="Edge TTS";item.format="MP3";item.folder=new File(EdgeBookStorage.bookFolder(ctx,uri,item.title),"EdgeTTS");
        return item;
    }
    static Item loadExisting(Context ctx,String id){
        if(id==null||id.isEmpty())return null;
        if(id.startsWith("edge:"))id="edge:"+BookUriMigration.current(ctx,id.substring(5));
        for(Item item:load(ctx,null,id))if(id.equals(item.id))return item;
        return null;
    }
    static Item loadOne(Context ctx,String id){
        if(id==null||id.isEmpty())return null;
        Item existing=loadExisting(ctx,id);if(existing!=null)return existing;
        // ReaderActivity may navigate here before any audio has been generated.
        // The selected book is real, not a fabricated download job.
        if(id.startsWith("edge:")&&id.length()>5){
            String uri=id.substring(5);
            String title=ctx.getSharedPreferences("reader",0)
                .getString("book_title:"+uri,"Книга");
            Item item=new Item();item.type=EDGE;item.id=id;item.bookUri=uri;
            item.title=title;item.sourceTitle=title;item.cover=uri;
            item.provider="Edge TTS";item.format="MP3";item.status="Не подготовлено";
            item.description="Озвучка ещё не загружена";
            item.folder=new File(EdgeBookStorage.bookFolder(ctx,uri,title),"EdgeTTS");
            item.fullJob=EdgeFullBookStore.find(ctx,uri,title);
            return item;
        }
        return null;
    }
    private static ArrayList<Item> load(Context ctx,EdgeStreamingService live,String onlyId){
        final boolean allTypes=onlyId==null;
        ArrayList<Item> all=new ArrayList<>();
        if(allTypes||onlyId.startsWith("wifi:")){
            WebTransferDownloadStore.recover(ctx,WebTransferService.current()!=null);
            for(WebTransferDownloadStore.Entry record:WebTransferDownloadStore.all(ctx))
                if(allTypes||onlyId.equals(record.id))all.add(fromWifi(record));
        }
        for(BookImportManager.Job j:allTypes||onlyId.startsWith("audio:")?BookImportManager.load(ctx):new ArrayList<BookImportManager.Job>())
            if(allTypes||("audio:"+j.source).equals(onlyId))all.add(fromAudio(ctx,j));
        for(LinkDownloadStore.Batch b:allTypes||onlyId.startsWith("link:")?LinkDownloadStore.load(ctx):new ArrayList<LinkDownloadStore.Batch>())
            if(allTypes||("link:"+b.id).equals(onlyId))all.add(fromLink(b));
        // One download card per manga, NOT per chapter.  Existing chapter records,
        // CBZ files and retry state are unchanged; only the dashboard projection is grouped.
        // A stable MangaLib slug is the identity; the human title is the displayed label.
        java.util.LinkedHashMap<String,MangaLibDownloadGroup> mangaGroups=new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String,Item> mangaRows=new java.util.LinkedHashMap<>();
        for(MangaLibStorage.Job j:allTypes||onlyId.startsWith("manga:")?MangaLibStorage.jobs(ctx):new ArrayList<MangaLibStorage.Job>()){
            if(!allTypes&&!("manga:"+j.slug.trim().toLowerCase(Locale.ROOT)).equals(onlyId))continue;
            String slug=j.slug==null?"":j.slug.trim();
            if(slug.isEmpty())continue; // malformed legacy jobs cannot be routed to a series
            String key=slug.toLowerCase(Locale.ROOT);
            MangaLibDownloadGroup group=mangaGroups.get(key);
            Item item=mangaRows.get(key);
            if(group==null){
                group=new MangaLibDownloadGroup();mangaGroups.put(key,group);
                item=new Item();item.type=MANGA;item.id="manga:"+key;
                item.title=j.series==null||j.series.trim().isEmpty()?slug:j.series;item.provider="MangaLib";item.format="CBZ";
                item.bookUri=MangaLibStorage.comicUri(slug);item.source=slug;
                mangaRows.put(key,item);
            }
            if((item.title==null||item.title.isEmpty()||item.title.equals(slug))
                &&j.series!=null&&!j.series.trim().isEmpty())item.title=j.series;
            group.add(j.volume,j.done,j.total,j.bytes,j.status);
        }
        for(String key:mangaRows.keySet()){
            Item item=mangaRows.get(key);MangaLibDownloadGroup group=mangaGroups.get(key);
            File coverFile=MangaDownloadCover.file(ctx,item.source);
            if(coverFile.isFile()&&coverFile.length()>100)item.cover=coverFile.toURI().toString();
            item.done=group.pagesDone;item.total=group.pagesKnown;
            item.unknownTotal=group.unknownChapters>0;
            // When total page count is unknown, show completion by chapters instead
            // of a misleading pages-based percentage.
            item.coveragePercent=group.chapters==0?0:100*group.finished/group.chapters;
            item.downloadedBytes=group.downloadedBytes;
            item.ready=group.complete();item.running=group.active()&&!item.ready;
            item.paused=group.paused&&!item.running;
            item.failed=group.failed&&!item.running;
            item.status=group.status();item.description=group.description();
            all.add(item);
        }
        // One RanobeLIB row per title, not a separate download card per chapter.
        java.util.LinkedHashMap<String,Item> novels=new java.util.LinkedHashMap<>();
        for(RanobeLibStorage.Job job:allTypes||onlyId.startsWith("ranobe:")?RanobeLibStorage.jobs(ctx):new ArrayList<RanobeLibStorage.Job>()){
            if(!allTypes&&!("ranobe:"+job.slug).equals(onlyId))continue;
            if(job.slug.isEmpty())continue;
            Item entry=novels.get(job.slug);
            if(entry==null){entry=new Item();entry.id="ranobe:"+job.slug;
                entry.type=RANOBE;entry.source=job.slug;entry.title=job.title;entry.provider="RanobeLIB";entry.format="HTML";entry.author=job.author;
                entry.bookUri=RanobeLibStorage.bookUri(ctx,job.slug);
                entry.folder=RanobeLibStorage.folder(ctx,job.slug);
                novels.put(job.slug,entry);
            }
            if(entry.title.isEmpty())entry.title=job.title;
            entry.total++;
            if("complete".equals(job.status)&&RanobeLibStorage.stored(ctx,job.file))entry.done++;
            else if("running".equals(job.status)||"queued".equals(job.status))entry.running=true;
            else if("paused".equals(job.status))entry.paused=true;
            else if("failed".equals(job.status)||"blocked".equals(job.status))entry.failed=true;
            entry.downloadedBytes+=job.bytes;
        }
        for(Item novel:novels.values()){
            File cover=RanobeLibStorage.cover(ctx,novel.source);
            if(cover.isFile()&&cover.length()>100)novel.cover=cover.toURI().toString();
            else novel.cover=RanobeLibStorage.savedTitle(ctx,novel.source).cover;
            novel.ready=novel.total>0&&novel.done==novel.total;
            novel.coveragePercent=novel.total==0?0:novel.done*100/novel.total;
            if(novel.ready){novel.running=false;novel.status="Скачано";}
            else if(novel.running)novel.status="Скачивается";
            else if(novel.paused)novel.status="Приостановлено";
            else if(novel.failed)novel.status="Ошибка глав";
            else novel.status="Ожидает";
            novel.description="Глав: "+novel.done+" из "+novel.total+" · HTML";
            all.add(novel);
        }
        // Ranobes.net uses the same *category* download destination, with a
        // distinct per-site identity and an independent chapter cache.
        java.util.LinkedHashMap<String,Item> ranobesRows=new java.util.LinkedHashMap<>();
        for(RanobesStorage.Job j:allTypes||onlyId.startsWith("ranobes:")?RanobesStorage.jobs(ctx):new ArrayList<RanobesStorage.Job>()){
            if(!allTypes&&!("ranobes:"+j.sourceKey()).equals(onlyId))continue;
            String key=j.sourceKey();Item entry=ranobesRows.get(key);
            if(entry==null){entry=new Item();entry.id="ranobes:"+key;entry.type=RANOBES;
                entry.source=key;entry.title=j.bookTitle;entry.author=j.author;
                entry.provider="Ranobes.net";entry.format="HTML";
                entry.bookUri=RanobesStorage.bookUri(ctx,key);entry.cover=RanobesStorage.coverUri(ctx,key);
                ranobesRows.put(key,entry);}
            entry.total++;entry.downloadedBytes+=j.bytes;
            if("complete".equals(j.status))entry.done++;
            else if("running".equals(j.status)||"queued".equals(j.status))entry.running=true;
            else if("paused".equals(j.status))entry.paused=true;
            else if("failed".equals(j.status)||"blocked".equals(j.status))entry.failed=true;
        }
        for(Item entry:ranobesRows.values()){
            entry.ready=entry.total>0&&entry.done==entry.total;
            entry.coveragePercent=entry.total>0?entry.done*100/entry.total:0;
            entry.status=entry.ready?"Скачано":entry.running?"Скачивается":entry.paused?"Приостановлено":entry.failed?"Ошибка глав":"Ожидает";
            entry.description="Глав: "+entry.done+" из "+entry.total+" · "+(entry.source.endsWith(":ru")?"Русский МП":"Оригинал");
            all.add(entry);
        }
        if(allTypes||onlyId.startsWith("translation:"))for(JSONObject j:TranslationDownloadStore.all(ctx)){
            String source=j.optString("source");String jobId="translation:"+TranslationDownloadStore.id(source);
            if(!allTypes&&!jobId.equals(onlyId))continue;
            Item item=new Item();item.type=TRANSLATION;item.id=jobId;item.source=source;
            item.bookUri=j.optString("bookUri");item.title=j.optString("title","Перевод");
            item.author=j.optString("author");item.cover=source;item.provider=j.optString("provider","Переводчик");item.format="HTML · перевод";
            item.total=j.optJSONArray("chapters")==null?0:j.optJSONArray("chapters").length();
            item.done=TranslationDownloadStore.done(j);item.coveragePercent=item.total==0?0:100*item.done/item.total;
            String status=j.optString("status",TranslationDownloadStore.PAUSED);
            item.ready=item.total>0&&item.done==item.total&&!item.bookUri.isEmpty();
            item.running=TranslationDownloadStore.RUNNING.equals(status)||TranslationDownloadStore.QUEUED.equals(status);
            item.paused=TranslationDownloadStore.PAUSED.equals(status);item.failed=TranslationDownloadStore.FAILED.equals(status);
            item.status=item.ready?"Переведено":item.running?"Переводится":item.failed?"Ошибка перевода":item.paused?"Приостановлено":"Ожидает";
            item.description="Глав: "+item.done+" из "+item.total+" · "+j.optString("language")+" → "+j.optString("target");
            all.add(item);
        }
        if(allTypes||onlyId.startsWith("edge:")){
        HashMap<String,JSONObject> index=new HashMap<>();
        try{
            JSONArray books=new JSONArray(ctx.getSharedPreferences("reader",0).getString("library","[]"));
            for(int i=0;i<books.length();i++){
                JSONObject book=books.optJSONObject(i);if(book!=null&&!book.optString("uri").isEmpty())index.put(book.optString("uri"),book);
            }
        }catch(Exception ignored){}
        SharedPreferences pref=ctx.getSharedPreferences("reader",0);
        Set<String> hidden=new HashSet<>(pref.getStringSet(HIDDEN_EDGE,java.util.Collections.emptySet()));
        for(String old:new HashSet<>(hidden))hidden.add(BookUriMigration.current(ctx,old));
        File root=EdgeBookStorage.booksRoot(ctx);
        File[] dirs=root.listFiles(f->f.isDirectory());Set<String> included=new HashSet<>();
        if(dirs!=null)for(File dir:dirs){
            JSONObject meta=readJson(new File(dir,"book.json"));
            if(meta==null)continue;
            String original=meta.optString("bookUri","");
            String uri=BookUriMigration.current(ctx,original);
            if(uri.isEmpty()||(!allTypes&&!("edge:"+uri).equals(onlyId))||hidden.contains(uri)||hidden.contains(original)||included.contains(uri))continue;
            Item item=fromEdge(ctx,dir,uri,meta.optString("title",""),meta.optInt("words",0),live);
            if(item!=null){included.add(uri);all.add(item);}
        }
        // Persisted jobs must remain visible after Android evicts the MP3 work cache.
        for(EdgeFullBookStore.Job persisted:EdgeFullBookStore.list(ctx)){
            String uri=BookUriMigration.current(ctx,persisted.uri);
            if(uri.isEmpty()||(!allTypes&&!("edge:"+uri).equals(onlyId))||included.contains(uri)||hidden.contains(uri)||hidden.contains(persisted.uri))continue;
            File work=EdgeBookStorage.bookFolder(ctx,uri,persisted.title);
            Item restored=fromEdge(ctx,work,uri,persisted.title,0,live);
            if(restored!=null){included.add(uri);all.add(restored);}
        }
        // A completed SAF chapter must remain discoverable even after Android
        // evicts temporary audio files from our internal cache.
        for(EdgeChapterArchive.SavedBook stored:(!allTypes&&onlyId.startsWith("edge:")&&WebPageImporter.temporary(ctx,onlyId.substring(5)))?new ArrayList<EdgeChapterArchive.SavedBook>():EdgeChapterArchive.savedBooks(ctx)){
            if(stored.uri.isEmpty()||(!allTypes&&!("edge:"+stored.uri).equals(onlyId)))continue;
            if(hidden.contains(stored.uri)){if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("DOWNLOADS","EDGE_HIDDEN");continue;}
            if(DownloadArchiveStore.hiddenIds(ctx).contains("edge:"+stored.uri)&&ReaderDiagnosticLog.enabled())
                ReaderDiagnosticLog.event("DOWNLOADS","EDGE_ARCHIVED_OR_DISMISSED");
            Item saved=null;
            for(Item existing:all)if(EDGE.equals(existing.type)&&stored.uri.equals(existing.bookUri)){saved=existing;break;}
            if(saved==null){
                saved=new Item();saved.type=EDGE;saved.id="edge:"+stored.uri;
                saved.bookUri=stored.uri;saved.title=stored.title;saved.cover=stored.uri;saved.provider="Edge TTS";saved.format="MP3";
                saved.fullJob=EdgeFullBookStore.find(ctx,stored.uri,stored.title);
                all.add(saved);included.add(stored.uri);
            }
            ArrayList<String> toc=EdgeTocSnapshot.load(ctx,stored.uri);
            if(toc==null||toc.isEmpty())toc=EdgeTocSnapshot.load(ctx,BookUriMigration.legacy(ctx,stored.uri));
            int chapterTotal=toc==null?0:toc.size();
            int chapterPercent=chapterTotal>0?(int)Math.min(100,100L*(stored.verified?stored.readyChapters:stored.chapters)/chapterTotal):0;
            saved.downloadedBytes=Math.max(saved.downloadedBytes,stored.bytes);
            if(stored.verified){
                boolean complete=chapterTotal>0?stored.readyChapters==chapterTotal:hasFinishedBook(saved.fullJob,stored.readyChapters);
                saved.ready=complete;saved.confirmedReady=complete;
                saved.coveragePercent=complete?100:chapterTotal>0&&!saved.running?Math.min(99,chapterPercent):Math.max(Math.min(99,saved.coveragePercent),Math.min(99,chapterPercent));
                if(!saved.running){
                    saved.done=stored.chapters;saved.total=Math.max(stored.chapters,chapterTotal);
                    saved.unknownTotal=chapterTotal==0;
                    saved.status=complete?"Завершено":stored.readyChapters<stored.chapters?"Требуется проверка словаря":"Частично подготовлено";
                }
            }else if(!saved.running){
                saved.ready=false;saved.confirmedReady=false;
                saved.done=stored.chapters;saved.total=Math.max(stored.chapters,chapterTotal);
                saved.coveragePercent=Math.min(99,chapterPercent);
                saved.status="Требуется проверка сохранённых глав";
            }
            saved.description=(stored.verified?"Готовые MP3-главы: ":"Ранее сохранённые главы: ")+stored.chapters+
                (chapterTotal>0?" из "+chapterTotal:"")+" · "+String.format(Locale.ROOT,"%.1f МБ",saved.downloadedBytes/1048576.0);
        }
        // Migration: older versions only stored Edge queue.json and a MainActivity library entry.
        for(JSONObject book:index.values()){
            String uri=BookUriMigration.current(ctx,book.optString("uri",""));if(uri.isEmpty()||(!allTypes&&!("edge:"+uri).equals(onlyId))||included.contains(uri)||hidden.contains(uri))continue;
            String title=book.optString("title","Книга");
            File dir=EdgeBookStorage.bookFolder(ctx,uri,title);
            Item item=fromEdge(ctx,dir,uri,title,0,live);
            if(item!=null){included.add(uri);all.add(item);}
        }
        } // Edge-only discovery
        // Apply user-visible aliases after scanning native stores. Folder paths,
        // job IDs and original source titles remain untouched.
        for(Item item:all){item.sourceTitle=item.title;item.title=BookTitleStore.downloadTitle(ctx,item);}
        if(!allTypes)all.removeIf(item->!onlyId.equals(item.id));
        all.sort((a,b)->{
            if(a.ready!=b.ready)return a.ready?1:-1;
            long left=a.folder==null?0:a.folder.lastModified();
            long right=b.folder==null?0:b.folder.lastModified();
            return Long.compare(right,left);
        });
        return all;
    }
    /** A partial external folder is never incorrectly treated as a finished book. */
    private static boolean hasFinishedBook(EdgeFullBookStore.Job job,int published){
        if(job==null||!job.autoContinue||!EdgeFullBookStore.DONE.equals(job.status))return false;
        int expected=0;
        for(EdgeFullBookStore.Task task:job.tasks){
            if(task.chapter<0)continue;
            expected++;
            if(!EdgeFullBookStore.DONE.equals(task.status))return false;
        }
        return expected>0&&published>=expected;
    }
    static void hideEdge(Context ctx,String uri){
        SharedPreferences prefs=ctx.getSharedPreferences("reader",0);
        Set<String> values=new HashSet<>(prefs.getStringSet(HIDDEN_EDGE,java.util.Collections.emptySet()));
        values.add(uri);prefs.edit().putStringSet(HIDDEN_EDGE,values).apply();
        DownloadChangeBus.publish("edge:"+uri);
    }
    static void showEdge(Context ctx,String uri){
        SharedPreferences prefs=ctx.getSharedPreferences("reader",0);
        Set<String> values=new HashSet<>(prefs.getStringSet(HIDDEN_EDGE,java.util.Collections.emptySet()));
        if(values.removeIf(old->BookUriMigration.legacy(ctx,old).equals(BookUriMigration.legacy(ctx,uri))))prefs.edit().putStringSet(HIDDEN_EDGE,values).apply();
        DownloadChangeBus.publish("edge:"+uri);
    }
}
