package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import androidx.documentfile.provider.DocumentFile;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Completed chapter storage for Edge TTS.
 * SAF holds independent MP3 audio fragments and WordBoundary timing files
 * per completed chapter. The chapter index is the commit point. Old merged
 * chapter archives remain readable; new merged MP3s are exported ONLY by
 * explicit user action into the AudioLibrary, without affecting the Edge source.
 *
 * Never delete a working fragment unless the published files are verified.
 */
final class EdgeChapterArchive {
    private static final String TAG="EdgeChapterArchive";
    private static final String INDEX_NAME="chapter.index.json";
    static final String AUTO_MERGE_PREF="edge_auto_merge_chapter_mp3_v151";
    static boolean autoMerge(Context c){return false;} // Legacy preference is deliberately ignored in v173.
    private static ArrayList<SavedBook> bookCache;
    private static long bookCacheAt;
    private static final Map<String,ChapterSnapshot> chapterCache=new HashMap<>();
    private static final Map<String,Long> chapterCacheAt=new HashMap<>();
    private static final class LazyChapter {
        final JSONObject index;final java.util.Map<String,JSONObject> rows=new HashMap<>();
        final java.util.Map<String,SafMember> files=new HashMap<>();
        LazyChapter(JSONObject data,ArrayList<SafMember> clips){
            index=data;
            JSONArray segments=data.optJSONArray("segments");
            if(segments!=null)for(int i=0;i<segments.length();i++){
                JSONObject item=segments.optJSONObject(i);
                if(item!=null)rows.put(item.optString("key"),item);
            }
            if(clips!=null)for(SafMember file:clips)if(!file.directory)files.put(file.name,file);
        }
    }
    private static final java.util.HashSet<String> lazyMissingChapters=new java.util.HashSet<>();
    private static final java.util.LinkedHashMap<String,LazyChapter> lazyChapters=
        new java.util.LinkedHashMap<String,LazyChapter>(16,0.75f,true){
            @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,LazyChapter> entry){
                return size()>12;
            }
        };
    private static final java.util.Map<String,DocumentFile> locatedBooks=new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile long cacheEpoch;
    private static final Object[] SNAPSHOT_LOCKS=new Object[32];
    static {for(int i=0;i<SNAPSHOT_LOCKS.length;i++)SNAPSHOT_LOCKS[i]=new Object();}
    static synchronized void invalidate(){cacheEpoch++;bookCache=null;bookCacheAt=0;chapterCache.clear();chapterCacheAt.clear();lazyChapters.clear();lazyMissingChapters.clear();locatedBooks.clear();}
    static final class ChapterSnapshot {
        final Map<Integer,Integer> states=new HashMap<>(); // 0=none,1=fragments,2=merged
        final Map<Integer,Integer> dictionaryRevisions=new HashMap<>();
        final java.util.Set<Integer> readestChapters=new java.util.HashSet<>();
        int state(int chapter){Integer v=states.get(chapter);return v==null?0:v;}
        int dictionaryRevision(int chapter){Integer v=dictionaryRevisions.get(chapter);return v==null?-1:v;}
    }
    /** SAF snapshot I/O must not monopolize the global archive monitor.
     * A striped book lock serializes concurrent readers of the same index while
     * the metadata cache itself has only short synchronized critical sections.
     */
    static ChapterSnapshot snapshot(Context c,String uri,String title){
        String key=(EdgeFolderPicker.selected(c)==null?"":EdgeFolderPicker.selected(c).toString())+":"+uri;
        final Object lock=SNAPSHOT_LOCKS[(key.hashCode()&0x7fffffff)%SNAPSHOT_LOCKS.length];
        synchronized(lock){
            long epoch;
            synchronized(EdgeChapterArchive.class){
                ChapterSnapshot cached=chapterCache.get(key);
                if(cached!=null)return cached;
                epoch=cacheEpoch;
            }
            ChapterSnapshot result=new ChapterSnapshot();
            try{
                DocumentFile dir=chapters(c,uri,title,false);
                if(dir!=null)for(DocumentFile chapter:dir.listFiles()){
                    if(!chapter.isDirectory())continue;
                    DocumentFile idx=chapter.findFile(INDEX_NAME);
                    if(idx==null&&chapter.findFile(ROLLBACK_NAME)==null)continue;
                    JSONObject row=readChapterIndex(c,chapter);
                    if(!hash(BookUriMigration.legacy(c,uri)).equals(row.optString("bookId")))continue;
                    int number=row.optInt("chapter",0)-1;
                    if(number<0)continue;
                    boolean merged=mergedPresent(c,chapter,row);
                    boolean clips=fragmentsPresent(c,chapter,row);
                    if(merged||clips){
                        result.states.put(number,merged?2:1);
                        result.dictionaryRevisions.put(number,row.optInt("dictionaryRevision",-1));
                        if(row.optBoolean("readest",false))result.readestChapters.add(number);
                    }
                }
            }catch(Exception error){{if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"SAF chapter snapshot error",error);}}
            synchronized(EdgeChapterArchive.class){
                if(epoch==cacheEpoch&&!result.states.isEmpty()){
                    Map<Integer,Long> verified=new HashMap<>();
                    for(int n:result.states.keySet())verified.put(n,0L);
                    EdgeSavedBookRegistry.remember(c,uri,title,verified);
                    bookCache=null;
                }
                // A successful publish/rename can invalidate the cache while SAF is read.
                // Never publish a stale snapshot from an earlier index generation.
                if(epoch==cacheEpoch){chapterCache.put(key,result);
                    chapterCacheAt.put(key,android.os.SystemClock.elapsedRealtime());}
                return chapterCache.getOrDefault(key,result);
            }
        }
    }
    static EdgeArchiveLayoutIndex layoutIndex(Context c,String uri){
        return EdgeArchiveLayoutIndex.open(c,EdgeFolderPicker.selected(c),hash(BookUriMigration.legacy(c,uri)));
    }
    /** One provider query per directory, not per-file isFile/getName/length. */
    private static final class SafMember {
        final Uri uri;final String name;final boolean directory;final long size,modified;
        SafMember(Uri uri,String name,boolean directory,long size,long modified){
            this.uri=uri;this.name=name;this.directory=directory;this.size=size;this.modified=modified;
        }
    }
    private static ArrayList<SafMember> members(Context c,Uri dir)throws Exception{
        ArrayList<SafMember> result=new ArrayList<>();
        Uri children=android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
            dir,android.provider.DocumentsContract.getDocumentId(dir));
        String[] columns={"document_id","_display_name","mime_type","_size","last_modified"};
        try(android.database.Cursor cursor=c.getContentResolver().query(children,columns,null,null,null)){
            if(cursor==null)throw new IOException("SAF directory unavailable");
            if(cursor.getExtras()!=null&&cursor.getExtras().getBoolean("loading",false))throw new IOException("SAF directory still loading");
            while(cursor.moveToNext()){
                String id=cursor.getString(0),name=cursor.getString(1);
                if(id==null||name==null)continue;
                result.add(new SafMember(android.provider.DocumentsContract.buildDocumentUriUsingTree(dir,id),name,
                    "vnd.android.document/directory".equals(cursor.getString(2)),
                    cursor.isNull(3)?-1:cursor.getLong(3),cursor.isNull(4)?0:cursor.getLong(4)));
            }
        }
        return result;
    }
    private static SafMember member(ArrayList<SafMember> list,String name){
        for(SafMember f:list)if(name.equals(f.name))return f;return null;
    }
    private static JSONObject manifest(Context c,SafMember f)throws Exception{
        if(f==null||f.directory||f.size>32*1024*1024)throw new IOException("Invalid chapter manifest");
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        try(InputStream in=c.getContentResolver().openInputStream(f.uri)){
            if(in==null)throw new IOException("SAF manifest unavailable");
            byte[] b=new byte[8192];int n;
            while((n=in.read(b))!=-1){if(buf.size()+n>32*1024*1024)throw new IOException("Manifest too large");buf.write(b,0,n);}
        }
        return new JSONObject(buf.toString("UTF-8"));
    }
    private static EdgeArchiveLayoutIndex.Entry entry(JSONObject row,String identity,int number,String ref,long changed,long bytes){
        if(!identity.equals(row.optString("bookId"))||row.optInt("chapter",0)!=number+1)return null;
        int state=(row.optInt("version")==1||row.optInt("version")==3)?2:row.optInt("version")==2&&"fragments".equals(row.optString("mode"))?1:0;
        return state==0?null:new EdgeArchiveLayoutIndex.Entry(state,row.optBoolean("readest",false),changed,bytes,ref);
    }
    private static int chapterNumber(String name){
        int end=name.indexOf(" - ");if(end<3)return -1;
        try{return Integer.parseInt(name.substring(0,end))-1;}catch(NumberFormatException e){return -1;}
    }
    /** Only the requested chapter's manifest. No fragment or other chapter verification. */
    static EdgeArchiveLayoutIndex.Entry probeLayout(Context c,String uri,String title,int number){
        Uri tree=EdgeFolderPicker.selected(c);if(tree==null)return null;
        EdgeArchiveLayoutIndex store=layoutIndex(c,uri);
        EdgeArchiveLayoutIndex.Entry old=store.entries().get(number);
        long epoch=cacheEpoch;
        try{
            DocumentFile all=chapters(c,uri,title,false);
            if(all==null)return null;
            String identity=hash(BookUriMigration.legacy(c,uri));
            for(SafMember dir:members(c,all.getUri())){
                if(!dir.directory||chapterNumber(dir.name)!=number)continue;
                ArrayList<SafMember> contents=members(c,dir.uri);
                SafMember f=member(contents,INDEX_NAME);if(f==null)f=member(contents,ROLLBACK_NAME);
                if(f==null)continue;
                EdgeArchiveLayoutIndex.Entry e=entry(readChapterMember(c,contents),identity,number,f.uri.toString(),f.modified,f.size);
                if(e!=null&&epoch==cacheEpoch&&tree.equals(EdgeFolderPicker.selected(c))){store.update(number,old,e);return e;}
            }
        }catch(Exception e){if(ReaderDiagnosticLog.enabled())Log.w(TAG,"SAF layout probe",e);}
        return null;
    }
    /** Advisory persisted layout only. Compare metadata and reread changed manifests;
     * do not inspect MP3/WordBoundary files. Explicit downloads still use snapshot().
     */
    static void refreshLayout(Context c,String uri,String title,java.util.function.BooleanSupplier valid){
        Uri tree=EdgeFolderPicker.selected(c);if(tree==null||!valid.getAsBoolean())return;
        EdgeArchiveLayoutIndex store=layoutIndex(c,uri);
        Map<Integer,EdgeArchiveLayoutIndex.Entry> baseline=store.entries();
        long epoch=cacheEpoch,started=android.os.SystemClock.elapsedRealtime();
        int updated=0,reused=0;
        try{
            DocumentFile all=chapters(c,uri,title,false);
            java.util.Set<Integer> seen=new java.util.HashSet<>();
            String identity=hash(BookUriMigration.legacy(c,uri));
            if(all!=null)for(SafMember dir:members(c,all.getUri())){
                if(!valid.getAsBoolean()||epoch!=cacheEpoch||!tree.equals(EdgeFolderPicker.selected(c)))return;
                if(!dir.directory)continue;
                int number=chapterNumber(dir.name);if(number<0)continue;
                seen.add(number);
                // Failed reads preserve earlier hints; only a successful scan can remove missing entries.
                try{
                    ArrayList<SafMember> contents=members(c,dir.uri);
                    SafMember f=member(contents,INDEX_NAME);if(f==null)f=member(contents,ROLLBACK_NAME);
                    EdgeArchiveLayoutIndex.Entry old=baseline.get(number);
                    if(f!=null&&old!=null&&old.unchanged(f.uri.toString(),f.modified,f.size)){reused++;continue;}
                    EdgeArchiveLayoutIndex.Entry next=f==null?null:entry(readChapterMember(c,contents),identity,number,f.uri.toString(),f.modified,f.size);
                    if(valid.getAsBoolean()&&epoch==cacheEpoch&&tree.equals(EdgeFolderPicker.selected(c))&&store.update(number,old,next))updated++;
                }catch(Exception e){if(ReaderDiagnosticLog.enabled())Log.w(TAG,"SAF layout chapter "+number,e);}
            }
            if(valid.getAsBoolean()&&epoch==cacheEpoch&&tree.equals(EdgeFolderPicker.selected(c)))
                for(Map.Entry<Integer,EdgeArchiveLayoutIndex.Entry> item:baseline.entrySet())
                    if(!seen.contains(item.getKey()))store.update(item.getKey(),item.getValue(),null);
        }catch(Exception e){if(ReaderDiagnosticLog.enabled())Log.w(TAG,"SAF background layout",e);}
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_STARTUP","ARCHIVE_LAYOUT_BACKGROUND duration_ms="+
            (android.os.SystemClock.elapsedRealtime()-started)+" updated="+updated+" reused="+reused);
    }
    private EdgeChapterArchive(){}

    /** Display names for newly prepared MP3 chapters; no generic "Глава.mp3". */
    static String chapterAudioName(int chapter,BookChapterIndex toc){
        String number=String.format(Locale.ROOT,"%03d",chapter+1);
        if(toc==null||toc.size()==0||chapter<0||chapter>=toc.size())return number+".mp3";
        String title=safe(toc.get(chapter).title,88);
        return number+" - "+title+".mp3";
    }
    private static boolean simpleFileName(String name,String suffix){
        return name!=null&&name.endsWith(suffix)&&!name.contains("/")&&name.indexOf('\\')<0
            &&!name.contains("..")&&name.length()<180;
    }
    private static String audioName(JSONObject index){
        String name=index.optString("audioFile","");
        // Existing published chapters are still readable after this naming change.
        return simpleFileName(name,".mp3")?name:"Глава.mp3";
    }
    private static String wordsName(JSONObject index){
        if(index.optInt("version")==3)return INDEX_NAME;
        String name=index.optString("wordsFile","");
        return simpleFileName(name,".json")?name:"Глава.words.json";
    }
    /** A fragment chapter is complete only when every indexed MP3 and its word timings exist. */
    private static boolean fragmentsPresent(Context ctx,DocumentFile chapter,JSONObject index){
        if(!"fragments".equals(index.optString("mode")))return false;
        JSONArray parts=index.optJSONArray("segments");
        if(parts==null||parts.length()==0)return false;
        DocumentFile folder=chapter.findFile("fragments");
        if(folder==null||!folder.isDirectory())return false;
        java.util.HashSet<String> names=new java.util.HashSet<>();
        try{
            for(SafMember f:members(ctx,folder.getUri()))if(!f.directory)names.add(f.name);
        }catch(Exception unsupported){
            for(DocumentFile f:folder.listFiles())if(f!=null&&f.isFile()&&f.getName()!=null)names.add(f.getName());
        }
        for(int i=0;i<parts.length();i++){
            String no=String.format(Locale.ROOT,"%04d",i+1);
            JSONObject entry=parts.optJSONObject(i);
            if(entry==null)return false;
            if(!names.contains(entry.optString("audioFile",no+".mp3"))||
                !names.contains(entry.optString("wordsFile",no+".words.json")))return false;
        }
        return true;
    }
    private static boolean mergedPresent(Context ctx,DocumentFile chapter,JSONObject index){
        return index.optString("audioSha256","").length()==64
            &&indexedFile(ctx,chapter,index,"audioUri","audioFile",audioName(index))!=null
            &&(index.optInt("version")==3||indexedFile(ctx,chapter,index,"wordsUri","wordsFile",wordsName(index))!=null);
    }
    /** Reuse the exact document returned by SAF, which may rename created files. */
    private static DocumentFile indexedFile(Context ctx,DocumentFile dir,JSONObject index,
            String uriKey,String nameKey,String fallback){
        String name=index.optString(nameKey,fallback);
        DocumentFile found=dir.findFile(name);
        if(found!=null)return found;
        String stored=index.optString(uriKey,"");
        if(stored.isEmpty())return null;
        try{
            Uri fileUri=Uri.parse(stored);
            if(!dir.getUri().getAuthority().equals(fileUri.getAuthority()))return null;
            DocumentFile indexed=DocumentFile.fromSingleUri(ctx,fileUri);
            return indexed!=null&&indexed.exists()?indexed:null;
        }catch(Exception ignored){return null;}
    }

    private static String safe(String source,int max){
        String s=source==null?"Книга":source.trim().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]","_");
        if(s.isEmpty())s="Книга";
        if(s.length()>max)s=s.substring(0,max);
        return s;
    }
    private static String hash(String s){
        try{
            byte[] b=MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder r=new StringBuilder();for(int i=0;i<12;i++)r.append(String.format(Locale.ROOT,"%02x",b[i]&255));
            return r.toString();
        }catch(Exception e){return Integer.toHexString(s.hashCode());}
    }
    private static String digest(InputStream source)throws Exception {
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[32768];int n;
        while((n=source.read(buffer))!=-1)md.update(buffer,0,n);
        StringBuilder result=new StringBuilder();
        for(byte b:md.digest())result.append(String.format(Locale.ROOT,"%02x",b&255));
        return result.toString();
    }
    private static String digest(File file)throws Exception {
        try(InputStream in=new FileInputStream(file)){return digest(in);}
    }
    private static DocumentFile root(Context c)throws Exception {
        if(!EdgeFolderPicker.available(c))throw new Exception("Папка Edge TTS не выбрана или недоступна");
        DocumentFile root=DocumentFile.fromTreeUri(c,EdgeFolderPicker.selected(c));
        if(root==null||!root.canWrite())throw new Exception("Нет разрешения записи в папку Edge TTS");
        return root;
    }
    private static String text(Context c,DocumentFile doc,int limit)throws Exception {
        if(doc==null||!doc.isFile()||doc.length()>limit)throw new Exception("Отсутствует индекс главы");
        ByteArrayOutputStream buf=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;
        try(InputStream in=c.getContentResolver().openInputStream(doc.getUri())){
            if(in==null)throw new Exception("Нет доступа к индексу");
            while((n=in.read(b))!=-1){if(buf.size()+n>limit)throw new Exception("Индекс превышает лимит");buf.write(b,0,n);}
        }
        return buf.toString("UTF-8");
    }
    /** Book identity marker is small and has a stable filename. A new book has no
     * earlier data to replace; write directly instead of relying on SAF rename.
     */
    private static void writeBookMarker(Context ctx,DocumentFile dir,byte[] content)throws Exception {
        DocumentFile marker=dir.createFile("application/json",".edge-book.json");
        if(marker==null)throw new Exception("SAF: не удалось создать маркер книги");
        if(!".edge-book.json".equals(marker.getName())){
            marker.delete();
            throw new Exception("SAF изменил имя маркера книги: "+marker.getName());
        }
        try(OutputStream out=ctx.getContentResolver().openOutputStream(marker.getUri(),"w")){
            if(out==null)throw new Exception("SAF: нет потока записи маркера книги");
            out.write(content);out.flush();
        }catch(Exception error){try{marker.delete();}catch(Exception ignored){}throw error;}
    }
    /** New, uniquely named SAF document. Never rename a temporary MP3 or overwrite the
     * previous valid chapter. The returned URI is authoritative, not a guessed name.
     */
    private static DocumentFile writeNew(Context c,DocumentFile dir,String name,String mime,File source)
            throws Exception {
        DocumentFile output=dir.createFile(mime,uniqueName(name));
        if(output==null)throw new Exception("SAF: не удалось создать MP3 главы");
        try(InputStream input=new FileInputStream(source);
            OutputStream stream=c.getContentResolver().openOutputStream(output.getUri(),"w")){
            if(stream==null)throw new Exception("SAF: нет потока записи MP3");
            byte[] buffer=new byte[32768];int n;
            while((n=input.read(buffer))!=-1)stream.write(buffer,0,n);
            stream.flush();
        }catch(Exception error){try{output.delete();}catch(Exception ignored){}throw error;}
        return output;
    }
    private static DocumentFile writeNew(Context c,DocumentFile dir,String name,String mime,byte[] content)
            throws Exception {
        DocumentFile output=dir.createFile(mime,uniqueName(name));
        if(output==null)throw new Exception("SAF: не удалось создать "+name);
        try(OutputStream stream=c.getContentResolver().openOutputStream(output.getUri(),"w")){
            if(stream==null)throw new Exception("SAF: нет потока записи "+name);
            stream.write(content);stream.flush();
        }catch(Exception error){try{output.delete();}catch(Exception ignored){}throw error;}
        return output;
    }
    private static String uniqueName(String name){
        int dot=name.lastIndexOf('.');
        String token="-"+Long.toHexString(System.nanoTime());
        return dot>0?name.substring(0,dot)+token+name.substring(dot):name+token;
    }
    /** Commit point. Only a tiny JSON manifest is updated, after successful MP3 and
     * WordBoundary stream closure. On failure restore an earlier manifest if possible.
     */
    private static void writeManifest(Context ctx,DocumentFile dir,JSONObject index)throws Exception {
        DocumentFile manifest=dir.findFile(INDEX_NAME);
        boolean created=manifest==null;
        byte[] backup=null;
        if(manifest!=null)backup=text(ctx,manifest,32*1024*1024).getBytes(StandardCharsets.UTF_8);
        if(created)manifest=dir.createFile("application/json",INDEX_NAME);
        if(manifest==null)throw new Exception("SAF: не удалось создать индекс главы");
        if(!INDEX_NAME.equals(manifest.getName())){
            if(created)manifest.delete();
            throw new Exception("SAF изменил имя индекса главы: "+manifest.getName());
        }
        byte[] content=index.toString().getBytes(StandardCharsets.UTF_8);
        try(OutputStream out=ctx.getContentResolver().openOutputStream(manifest.getUri(),"wt")){
            if(out==null)throw new Exception("SAF: нет потока записи индекса");
            out.write(content);out.flush();
        }catch(Exception error){
            if(created){try{manifest.delete();}catch(Exception ignored){}}
            else if(backup!=null){
                try(OutputStream restore=ctx.getContentResolver().openOutputStream(manifest.getUri(),"wt")){
                    if(restore!=null){restore.write(backup);restore.flush();}
                }catch(Exception rollback){{if(ReaderDiagnosticLog.enabled()) Log.e(TAG,"Manifest restore failed",rollback);}}
            }
            throw error;
        }
        try{
            Uri tree=EdgeFolderPicker.selected(ctx);
            String identity=index.optString("bookId");
            int number=index.optInt("chapter",0)-1;
            if(tree!=null&&number>=0&&android.provider.DocumentsContract.getTreeDocumentId(tree).equals(
                    android.provider.DocumentsContract.getTreeDocumentId(manifest.getUri()))){
                EdgeArchiveLayoutIndex.Entry hint=entry(index,identity,number,manifest.getUri().toString(),0,0);
                if(hint!=null)EdgeArchiveLayoutIndex.open(ctx,tree,identity).put(number,hint);
            }
        }catch(RuntimeException ignored){} // Cache hint must never fail a completed commit.
    }
    private static final String ROLLBACK_NAME="chapter.index.rollback.json";
    private static JSONObject readChapterIndex(Context c,DocumentFile dir)throws Exception{
        DocumentFile primary=dir.findFile(INDEX_NAME);
        if(primary!=null)try{return new JSONObject(text(c,primary,32*1024*1024));}catch(Exception damaged){}
        DocumentFile rollback=dir.findFile(ROLLBACK_NAME);
        if(rollback==null)throw new IOException("Индекс главы недоступен");
        return new JSONObject(text(c,rollback,32*1024*1024));
    }
    private static JSONObject readChapterMember(Context c,ArrayList<SafMember> contents)throws Exception{
        SafMember primary=member(contents,INDEX_NAME);
        if(primary!=null)try{return manifest(c,primary);}catch(Exception damaged){}
        return manifest(c,member(contents,ROLLBACK_NAME));
    }
    /** Keep a durable, provider-side copy of the previous committed index until
     * the replacement index can be read back. Crash recovery can read the backup.
     */
    private static void writePackedManifest(Context c,DocumentFile dir,JSONObject index)throws Exception{
        DocumentFile primary=dir.findFile(INDEX_NAME),backup=dir.findFile(ROLLBACK_NAME);
        if(primary!=null||backup!=null){
            JSONObject previous=readChapterIndex(c,dir);
            byte[] data=previous.toString().getBytes(StandardCharsets.UTF_8);
            if(backup==null){
                backup=dir.createFile("application/json",ROLLBACK_NAME);
                if(backup==null||!ROLLBACK_NAME.equals(backup.getName()))throw new IOException("SAF rollback unavailable");
                try(OutputStream out=c.getContentResolver().openOutputStream(backup.getUri(),"wt")){
                    if(out==null)throw new IOException("SAF rollback unavailable");out.write(data);out.flush();
                }
            }else{
                // A backup from an interrupted commit is a valid fallback; restore
                // the known index to the primary before refreshing the backup.
                boolean primaryValid=false;
                if(primary!=null)try{primaryValid=new JSONObject(text(c,primary,32*1024*1024)).optInt("version",0)>0;}catch(Exception ignored){}
                if(!primaryValid)writeManifest(c,dir,previous);
                try(OutputStream out=c.getContentResolver().openOutputStream(backup.getUri(),"wt")){
                    if(out==null)throw new IOException("SAF rollback unavailable");out.write(data);out.flush();
                }
            }
            if(!previous.toString().equals(new JSONObject(text(c,backup,32*1024*1024)).toString()))
                throw new IOException("SAF rollback verification failed");
        }
        writeManifest(c,dir,index);
        DocumentFile committed=dir.findFile(INDEX_NAME);
        if(committed==null||!index.toString().equals(new JSONObject(text(c,committed,32*1024*1024)).toString()))
            throw new IOException("SAF manifest verification failed");
        if(backup!=null)backup.delete();
    }
    private static void deleteAfterCommit(DocumentFile folder,JSONObject previous,
            DocumentFile audio,DocumentFile words){
        if(previous==null)return;
        for(String oldName:new String[]{audioName(previous),wordsName(previous)}){
            if(INDEX_NAME.equals(oldName))continue;
            try{
                DocumentFile old=folder.findFile(oldName);
                if(old!=null&&!old.getUri().equals(audio.getUri())&&
                    !old.getUri().equals(words.getUri()))old.delete();
            }catch(Exception ignored){{if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Old generation cleanup deferred");}}
        }
    }
    private static DocumentFile book(Context c,String uri,String title,boolean create)throws Exception {
        DocumentFile r=root(c);
        String basename=safe(title,75),identity=hash(BookUriMigration.legacy(c,uri));
        String lookupKey=r.getUri().toString()+"|"+identity;
        DocumentFile located=locatedBooks.get(lookupKey);
        if(located!=null)return located;
        // Reuse a book folder even if the user renamed the book in the library.
        for(DocumentFile candidate:r.listFiles()){
            if(!candidate.isDirectory())continue;
            DocumentFile marker=candidate.findFile(".edge-book.json");
            if(marker!=null)try{
                if(identity.equals(new JSONObject(text(c,marker,4096)).optString("id"))){
                    locatedBooks.put(lookupKey,candidate);return candidate;
                }
            }catch(Exception ignored){}
        }
        if(!create)return null; // marker scan above is authoritative for existing books
        for(int n=1;n<=100;n++){
            String name=n==1?basename:basename+" ("+n+")";
            DocumentFile folder=r.findFile(name);
            if(folder==null){if(!create)continue;folder=r.createDirectory(name);
                if(folder==null)throw new Exception("Нельзя создать папку книги");}
            DocumentFile marker=folder.findFile(".edge-book.json");
            if(marker!=null){
                try{if(identity.equals(new JSONObject(text(c,marker,4096)).optString("id"))){
                    locatedBooks.put(lookupKey,folder);return folder;
                }}
                catch(Exception ignored){} // A foreign folder: don't overwrite it.
                continue;
            }
            if(!create)continue;
            JSONObject info=new JSONObject();info.put("id",identity);info.put("title",title);info.put("uri",uri);
            writeBookMarker(c,folder,info.toString().getBytes(StandardCharsets.UTF_8));
            locatedBooks.put(lookupKey,folder);return folder;
        }
        throw new Exception("Не удалось найти папку книги");
    }
    private static DocumentFile chapters(Context c,String uri,String title,boolean create)throws Exception {
        DocumentFile folder=book(c,uri,title,create);if(folder==null)return null;
        DocumentFile result=folder.findFile("Главы");
        return result==null&&create?folder.createDirectory("Главы"):result;
    }
    static int chapterFor(BookChapterIndex chapters,ArrayList<Integer> starts,int word){
        int charAt=word>=0&&word<starts.size()?starts.get(word):0;
        int id=0;
        if(chapters!=null)for(int i=0;i<chapters.size();i++){
            if(chapters.get(i).startChar<=charAt)id=i;else break;
        }
        return id;
    }
    /** MP3 audio frames; omit ID3 metadata so no extra headers break joined stream. */
    private static final class Frames {
        final byte[] frames;final long durationMs,durationUs;
        Frames(byte[] bytes,long micros){frames=bytes;durationUs=micros;durationMs=(micros+500)/1000;}
    }
    private static Frames audioFrames(File file)throws Exception {return audioFrames(file,false);}
    private static Frames audioFrames(File file,boolean strict)throws Exception {
        if(!file.isFile()||file.length()<1500||file.length()>24*1024*1024)
            throw new Exception("Неверный размер фрагмента "+file.getName());
        byte[] all=new byte[(int)file.length()];int read=0;
        try(InputStream in=new FileInputStream(file)){
            while(read<all.length){int n=in.read(all,read,all.length-read);if(n<0)break;read+=n;}
        }
        if(read!=all.length)throw new Exception("Повреждённый MP3");
        int start=0;
        if(read>=10&&all[0]=='I'&&all[1]=='D'&&all[2]=='3'){
            start=10+((all[6]&127)<<21)+((all[7]&127)<<14)+((all[8]&127)<<7)+(all[9]&127);
        }
        int end=read;
        if(end-start>128&&all[end-128]=='T'&&all[end-127]=='A'&&all[end-126]=='G')end-=128;
        ByteArrayOutputStream audio=new ByteArrayOutputStream();long micros=0;int p=start,errors=0;
        while(p+4<=end){
            int h=((all[p]&255)<<24)|((all[p+1]&255)<<16)|((all[p+2]&255)<<8)|(all[p+3]&255);
            int vers=(h>>>19)&3,layer=(h>>>17)&3,bit=(h>>>12)&15,sample=(h>>>10)&3;
            if((h&0xffe00000)!=0xffe00000||vers==1||layer!=1||bit==0||bit==15||sample==3){
                p++;errors++;if(strict||errors>256)throw new Exception("Неверные MP3-кадры");continue;
            }
            int[] rates=vers==3?new int[]{0,32,40,48,56,64,80,96,112,128,160,192,224,256,320}:
                new int[]{0,8,16,24,32,40,48,56,64,80,96,112,128,144,160};
            int[] samples={44100,48000,32000};
            int hz=samples[sample];if(vers==2)hz/=2;else if(vers==0)hz/=4;
            int samplesInFrame=vers==3?1152:576;
            int bytes=((vers==3?144:72)*rates[bit]*1000)/hz+((h>>>9)&1);
            if(bytes<24||p+bytes>end)break;
            audio.write(all,p,bytes);p+=bytes;micros+=(long)samplesInFrame*1000000L/hz;
        }
        if(strict&&p!=end)throw new IOException("Обрезанный MP3-кадр");
        if(audio.size()<1000||micros<200000)throw new Exception("Невозможно собрать звуковые кадры MP3");
        return new Frames(audio.toByteArray(),micros);
    }
    /** Called from background IO, for BOTH full-book and completed normal-reading chapters. */
    private static volatile String lastPublishError="";
    private static volatile String currentPublishStage="";
    static String publicationError(){return lastPublishError;}
    private static void publishStage(String stage){currentPublishStage=stage;}
    private static void publishFailure(Exception cause){
        String detail=cause.getMessage();
        if(detail==null||detail.trim().isEmpty())detail=cause.getClass().getSimpleName();
        lastPublishError=currentPublishStage+": "+detail;
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("EDGE_EXPORT","failed stage="+currentPublishStage+" type="+
            cause.getClass().getSimpleName());}
    }
    static synchronized int publish(Context ctx,String uri,String title,File localMp3,
        JSONArray queue,BookChapterIndex chapters,ArrayList<Integer> wordStarts){
        lastPublishError="";publishStage("Проверка папки и очереди");
        if(!EdgeFolderPicker.available(ctx)||queue==null||queue.length()==0){
            lastPublishError="Папка недоступна или очередь пуста";return 0;
        }
        try{
            Map<Integer,ArrayList<JSONObject>> groups=new HashMap<>();
            for(int i=0;i<queue.length();i++){
                JSONObject row=queue.optJSONObject(i);if(row==null)continue;
                int chapter=chapterFor(chapters,wordStarts,row.optInt("start",0));
                ArrayList<JSONObject> list=groups.get(chapter);
                if(list==null){list=new ArrayList<>();groups.put(chapter,list);}list.add(row);
            }
            publishStage("Открытие папки глав Android SAF");
            DocumentFile all=chapters(ctx,uri,title,true);
            if(all==null)throw new Exception("Нет папки глав");
            int published=0;
            for(Map.Entry<Integer,ArrayList<JSONObject>> group:groups.entrySet()){
                int chapter=group.getKey();ArrayList<JSONObject> parts=group.getValue();
                if(parts.isEmpty())continue;
                boolean complete=true;StringBuilder signature=new StringBuilder();
                long newestClipAt=0L;
                for(JSONObject row:parts){String key=row.optString("key","");
                    File f=new File(localMp3,key+".mp3");
                    if(!key.matches("[a-f0-9]{64}")||EdgeTimingRepair.pending(f)||!f.isFile()||f.length()<1500){complete=false;break;}
                    signature.append(key).append(':').append(f.length()).append(';');
                    newestClipAt=Math.max(newestClipAt,f.lastModified());
                }
                if(!complete){lastPublishError="Глава "+(chapter+1)+": не все MP3 находятся в кэше";continue;}
                publishStage("Подготовка главы "+(chapter+1));
                String titleChapter=chapters!=null&&chapter<chapters.size()?chapters.get(chapter).title:"Глава";
                String folderName=String.format(Locale.ROOT,"%03d - %s",chapter+1,safe(titleChapter,55));
                DocumentFile dir=all.findFile(folderName);
                if(dir==null)dir=all.createDirectory(folderName);
                if(dir==null)continue;
                String fingerprint=hash(signature.toString());
                String audioFile=chapterAudioName(chapter,chapters);
                String wordsFile=audioFile.substring(0,audioFile.length()-4)+".words.json";
                DocumentFile existing=dir.findFile(INDEX_NAME);
                JSONObject previousIndex=null;
                if(existing!=null){
                    try{JSONObject previous=new JSONObject(text(ctx,existing,32*1024*1024));
                        previousIndex=previous;
                        if(fingerprint.equals(previous.optString("fingerprint")) &&
                          newestClipAt<=previous.optLong("publishedAt",Long.MAX_VALUE) &&
                          mergedPresent(ctx,dir,previous)){
                            published++;continue;
                        }
                    }catch(Exception ignored){}
                }
                File temporary=File.createTempFile("edge-chapter-",".mp3",ctx.getCacheDir());
                long combinedBytes=0L;
                JSONArray segments=new JSONArray(),words=new JSONArray();long timeMs=0;
                int chapterChar=chapters!=null&&chapter<chapters.size()?chapters.get(chapter).startChar:0;
                publishStage("Объединение MP3 главы "+(chapter+1));
                MessageDigest chapterDigest=MessageDigest.getInstance("SHA-256");
                try(OutputStream combined=new FileOutputStream(temporary)){
                    for(JSONObject row:parts){
                        String key=row.getString("key"),clipText=row.optString("text","");
                        Frames fr=audioFrames(new File(localMp3,key+".mp3"));
                        JSONObject meta=new JSONObject();meta.put("key",key);meta.put("start",row.optInt("start"));
                        meta.put("end",row.optInt("end"));meta.put("text",clipText);
                        meta.put("offset",combinedBytes);meta.put("length",fr.frames.length);
                        meta.put("startMs",timeMs);meta.put("durationMs",fr.durationMs);
                        int clipChar=row.optInt("start",0)<wordStarts.size()?wordStarts.get(row.optInt("start",0)):chapterChar;
                        JSONArray originalWords=new JSONArray();
                        for(EdgeWordTimings.Word w:EdgeWordTimings.read(new File(localMp3,key+".mp3"),clipText)){
                            JSONArray original=new JSONArray();original.put(w.startMs);original.put(w.durationMs);
                            original.put(w.from);original.put(w.to);originalWords.put(original);
                            JSONArray normalized=new JSONArray();normalized.put(timeMs+w.startMs);normalized.put(w.durationMs);
                            normalized.put(clipChar-chapterChar+w.from);normalized.put(clipChar-chapterChar+w.to);
                            words.put(normalized);
                        }
                        meta.put("words",originalWords);
                        if(row.optBoolean("readest",false)){for(String field:new String[]{"readest","rate","pcmVersion","pcmSafe","rawMs","speechStartMs","speechEndMs","trimStartMs","trimEndMs","gapMs"})if(row.has(field))meta.put(field,row.get(field));}
                        segments.put(meta);
                        combined.write(fr.frames);chapterDigest.update(fr.frames);
                        combinedBytes+=fr.frames.length;timeMs+=fr.durationMs;
                    }
                    combined.flush();
                }catch(Exception e){temporary.delete();throw e;}
                JSONObject sidecar=new JSONObject();sidecar.put("version",2).put("durationMs",timeMs);
                sidecar.put("chapter",chapter+1);sidecar.put("words",words);
                JSONObject index=new JSONObject();index.put("version",1);index.put("bookId",hash(BookUriMigration.legacy(ctx,uri)));
                index.put("chapter",chapter+1);index.put("fingerprint",fingerprint);
                index.put("publishedAt",System.currentTimeMillis());
                index.put("length",combinedBytes);
                StringBuilder sha=new StringBuilder();
                for(byte digit:chapterDigest.digest())sha.append(String.format(Locale.ROOT,"%02x",digit&255));
                index.put("audioSha256",sha.toString());
                index.put("segments",segments);index.put("readest",parts.get(0).optBoolean("readest",false));
                // One streaming write per asset; no .pending rename, SAF reread or
                // whole-folder scan. Keep previous indexed MP3 until commit succeeds.
                DocumentFile newAudio=null,newWords=null;
                try{
                    publishStage("Однократная запись MP3 главы "+(chapter+1));
                    newAudio=writeNew(ctx,dir,audioFile,"audio/mpeg",temporary);
                    index.put("audioFile",newAudio.getName());
                    index.put("audioUri",newAudio.getUri().toString());
                    publishStage("Запись WordBoundary главы "+(chapter+1));
                    newWords=writeNew(ctx,dir,wordsFile,"application/json",
                        sidecar.toString().getBytes(StandardCharsets.UTF_8));
                    index.put("wordsFile",newWords.getName());
                    index.put("wordsUri",newWords.getUri().toString());
                    publishStage("Фиксация индекса главы "+(chapter+1));
                    writeManifest(ctx,dir,index);
                    EdgeSavedBookRegistry.committed(ctx,uri,title,chapter,0L);
                    if(index.optBoolean("readest",false))EdgeReadestChapterPlan.remember(ctx,uri,chapter);
                    published++;
                    deleteAfterCommit(dir,previousIndex,newAudio,newWords);
                }catch(Exception error){
                    if(newAudio!=null)try{newAudio.delete();}catch(Exception ignored){}
                    if(newWords!=null)try{newWords.delete();}catch(Exception ignored){}
                    throw error;
                }finally{temporary.delete();}
            }
            if(published>0){invalidate();DownloadChangeBus.publish("edge:"+uri);}
            return published;
        }catch(Exception ex){publishFailure(ex);{if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Could not publish chapter",ex);}return 0;}
    }
    /** Publish just the requested chapter; a broken neighbouring chapter cannot
     * invalidate a successfully generated chapter. No SAF lookup is needed here.
     */
    private static JSONArray oneChapter(JSONArray queue,BookChapterIndex toc,
            ArrayList<Integer> wordStarts,int chapter){
        if(chapter<0)return queue;
        JSONArray selected=new JSONArray();
        if(queue!=null)for(int i=0;i<queue.length();i++){
            JSONObject row=queue.optJSONObject(i);
            if(row!=null&&chapterFor(toc,wordStarts,row.optInt("start",0))==chapter)
                selected.put(row);
        }
        return selected;
    }
    static synchronized int publishOne(Context ctx,String uri,String title,File localMp3,
            JSONArray queue,BookChapterIndex toc,ArrayList<Integer> wordStarts,int chapter){
        return publishFragmentsOne(ctx,uri,title,localMp3,queue,toc,wordStarts,chapter);
    }
    static synchronized int publishFragmentsOne(Context ctx,String uri,String title,File localMp3,
            JSONArray queue,BookChapterIndex toc,ArrayList<Integer> wordStarts,int chapter){
        return publishPacked(ctx,uri,title,localMp3,oneChapter(queue,toc,wordStarts,chapter),toc,wordStarts,EdgeDictionaryStore.get(ctx).revisionNumber(),()->true);
    }
    /** Packed v3 chapters keep the exact local speech/timing identity, while the
     * external provider receives one MP3 and one commit manifest. Playback uses
     * independently verified, lazily extracted clips (same navigation and PCM pipeline).
     */
    private static String hex(byte[] bytes){
        StringBuilder out=new StringBuilder();for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();
    }
    private static JSONObject localTiming(File audio,String text)throws Exception{
        File side=EdgeWordTimings.sidecar(audio);
        if(!side.isFile()||side.length()<8||side.length()>2*1024*1024)throw new IOException("Нет WordBoundary");
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(InputStream in=new FileInputStream(side)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)data.write(b,0,n);}
        JSONObject result=new JSONObject(data.toString("UTF-8"));
        if(!EdgeWordTimings.hash(text).equals(result.optString("sha256"))||result.optJSONArray("words")==null||
                result.optJSONArray("words").length()==0)throw new IOException("Неверная разметка WordBoundary");
        return result;
    }
    static boolean packedSourceValid(File file,String text){
        try{localTiming(file,text);return audioFrames(file,true).frames.length>=1500;}
        catch(Exception bad){return false;}
    }
    // A provider can implement skip via seeking, or return a sequential stream.
    private static void skipExactly(InputStream in,long left)throws IOException{
        byte[] scratch=new byte[8192];
        while(left>0){long n=in.skip(left);if(n>0){left-=n;continue;}
            int got=in.read(scratch,0,(int)Math.min(left,scratch.length));if(got<0)throw new IOException("Truncated MP3");left-=got;}
    }
    private static boolean restorePacked(Context ctx,Uri uri,JSONObject index,JSONObject row,File folder,
            java.util.function.BooleanSupplier valid)throws Exception{
        return restorePacked(ctx,uri,null,index,row,folder,valid);
    }
    private static boolean restorePacked(Context ctx,Uri uri,File packed,JSONObject index,JSONObject row,File folder,
            java.util.function.BooleanSupplier valid)throws Exception{
        String key=row.optString("key"),expected=row.optString("sha256");
        long offset=row.optLong("offset",-1),length=row.optLong("length",-1),total=index.optLong("length",-1);
        JSONObject timing=row.optJSONObject("timing");
        if(!key.matches("[a-f0-9]{64}")||expected.length()!=64||offset<0||length<1500||length>24*1024*1024||
            total<length||offset>total-length||timing==null||!EdgeWordTimings.hash(row.optString("text")).equals(timing.optString("sha256"))||
            !valid.getAsBoolean())return false;
        File audio=new File(folder,key+".mp3"),words=EdgeWordTimings.sidecar(audio);
        if(EdgeTimingRepair.pending(audio))return false;
        if(audio.isFile()&&audio.length()>1500&&words.isFile()&&words.length()>0)return true;
        File tmp=File.createTempFile("packed-",".part",folder),side=File.createTempFile("packed-words-",".part",folder);
        try{
            try(InputStream in=packed==null?ctx.getContentResolver().openInputStream(uri):new FileInputStream(packed);OutputStream out=new FileOutputStream(tmp)){
                if(in==null)throw new IOException("SAF MP3 unavailable");skipExactly(in,offset);
                byte[] b=new byte[32768];long left=length;
                while(left>0){if(!valid.getAsBoolean())return false;int n=in.read(b,0,(int)Math.min(left,b.length));if(n<0)throw new IOException("Truncated fragment");out.write(b,0,n);left-=n;}
            }
            if(!expected.equals(digest(tmp))||!valid.getAsBoolean())return false;
            try(FileOutputStream out=new FileOutputStream(side)){out.write(timing.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
            if(!valid.getAsBoolean())return false;
            if(audio.isFile()&&audio.length()>1500){
                // Do not attach incompatible timing to an unrelated local generation.
                if(!expected.equals(digest(audio)))return false;
            }else if(!tmp.renameTo(audio))return false;
            if(!words.isFile()||words.length()==0)if(!side.renameTo(words))return false;
            if(row.optInt("pcmVersion",0)==2)EdgeReadestAudio.rememberArchived(audio,row);
            return audio.isFile()&&words.isFile();
        }finally{tmp.delete();side.delete();}
    }
    /** Builds a single chapter without loading the complete MP3 in memory.
     * Each local segment is bounded; SHA-256 validates the saved ranged fragment.
     * All unchanged keys may be rehydrated from old SAF before synthesis.
     */
    private static synchronized int publishPacked(Context ctx,String uri,String title,File local,JSONArray queue,
            BookChapterIndex toc,ArrayList<Integer> starts,int archivedRevision,java.util.function.BooleanSupplier valid){
        lastPublishError="";publishStage("Сборка единого MP3");
        int guardRevision=EdgeDictionaryStore.get(ctx).revisionNumber(),count=0;
        try{
            if(!valid.getAsBoolean()||queue==null||queue.length()==0||!EdgeFolderPicker.available(ctx))return 0;
            Map<Integer,ArrayList<JSONObject>> byChapter=new java.util.TreeMap<>();
            for(int i=0;i<queue.length();i++){
                JSONObject row=queue.optJSONObject(i);if(row==null)continue;
                int chapter=chapterFor(toc,starts,row.optInt("start",0));
                byChapter.computeIfAbsent(chapter,n->new ArrayList<>()).add(row);
            }
            DocumentFile all=chapters(ctx,uri,title,true);if(all==null)return 0;
            for(Map.Entry<Integer,ArrayList<JSONObject>> item:byChapter.entrySet()){
                if(!valid.getAsBoolean()||guardRevision!=EdgeDictionaryStore.get(ctx).revisionNumber())return count;
                int chapter=item.getKey();ArrayList<JSONObject> parts=item.getValue();
                parts.sort((x,y)->Integer.compare(x.optInt("start"),y.optInt("start")));
                String folderName=String.format(Locale.ROOT,"%03d - %s",chapter+1,safe(toc!=null&&chapter<toc.size()?toc.get(chapter).title:"Глава",55));
                DocumentFile dir=all.findFile(folderName);
                if(dir==null)for(SafMember candidate:members(ctx,all.getUri()))
                    if(candidate.directory&&chapterNumber(candidate.name)==chapter){dir=all.findFile(candidate.name);break;}
                if(dir==null)dir=all.createDirectory(folderName);
                if(dir==null)throw new IOException("Нет папки главы");
                JSONObject previous=null;DocumentFile old=dir.findFile(INDEX_NAME);
                if(old!=null||dir.findFile(ROLLBACK_NAME)!=null)previous=readChapterIndex(ctx,dir);
                // Never overwrite a Readest chapter with a classic playback plan.
                if(previous!=null&&previous.optBoolean("readest",false)&&!parts.get(0).optBoolean("readest",false)){count++;continue;}
                File temp=File.createTempFile("edge-packed-",".mp3",ctx.getCacheDir());
                DocumentFile created=null;boolean committed=false,commitAttempted=false;
                try{
                    long offset=0,time=0;JSONArray segments=new JSONArray();StringBuilder signature=new StringBuilder();
                    try(OutputStream out=new FileOutputStream(temp)){
                        for(JSONObject row:parts){
                            if(!valid.getAsBoolean()||guardRevision!=EdgeDictionaryStore.get(ctx).revisionNumber())return count;
                            String key=row.optString("key"),clipText=row.optString("text");
                            if(!key.matches("[a-f0-9]{64}"))throw new IOException("Неверный ключ фрагмента");
                            File audio=new File(local,key+".mp3");
                            if(!audio.isFile()||!EdgeWordTimings.sidecar(audio).isFile())
                                restoreClip(ctx,uri,title,local,chapter,key,valid);
                            if(EdgeTimingRepair.pending(audio))throw new IOException("Восстановление разметки");
                            JSONObject timing=localTiming(audio,clipText);
                            String wantedMap=row.optString("mapHash","");
                            if(archivedRevision==guardRevision&&!wantedMap.isEmpty()&&!wantedMap.equals(timing.optString("mapSha256",""))){
                                EdgeSpeechTextTransform.Options options=EdgeDictionaryStore.get(ctx).options();
                                if(row.optBoolean("readest",false))options=options.withoutPauseRules();
                                EdgeSpeechTextTransform.Result result=options.apply(clipText);
                                if(wantedMap.equals(result.mapHash())&&EdgeWordTimings.hash(result.spoken).equals(timing.optString("spokenSha256"))){
                                    EdgeWordTimings.TimingRead read=result.readTimings(audio);
                                    if(read.words.isEmpty())throw new IOException("Не удалось обновить WordBoundary");
                                    JSONArray mapped=new JSONArray();
                                    for(EdgeWordTimings.Word w:read.words){JSONArray v=new JSONArray();v.put(w.startMs);v.put(w.durationMs);v.put(w.from);v.put(w.to);mapped.put(v);}
                                    timing.put("words",mapped).put("mapSha256",wantedMap);
                                }
                            }
                            Frames frames=audioFrames(audio,true);
                            if(frames.frames.length<1500)throw new IOException("MP3 fragment too short");
                            String checksum=hex(MessageDigest.getInstance("SHA-256").digest(frames.frames));
                            JSONObject meta=new JSONObject(row.toString());
                            meta.put("offset",offset).put("length",frames.frames.length).put("sha256",checksum);
                            long startMs=(time+500)/1000,endMs=(time+frames.durationUs+500)/1000;
                            meta.put("startMs",startMs).put("durationMs",endMs-startMs).put("timing",timing);
                            meta.put("sentenceStartMs",startMs+timing.optJSONArray("words").optJSONArray(0).optLong(0));
                            // Classic compatible groups can encompass several natural sentences.
                            // Record only verified seeks, never invent a timestamp for missing words.
                            JSONArray wordRows=timing.optJSONArray("words"),sentenceStarts=new JSONArray();
                            ArrayList<EdgeWordTimings.Word> marks=new ArrayList<>();
                            for(int i=0;i<wordRows.length();i++){
                                JSONArray w=wordRows.optJSONArray(i);
                                if(w!=null&&w.length()==4)marks.add(new EdgeWordTimings.Word(w.optLong(0),w.optLong(1),w.optInt(2),w.optInt(3)));
                            }
                            for(SentenceChunks.Chunk sentence:EdgeSentenceBoundary.split(clipText)){
                                long seek=EdgeSentenceSeek.at(sentence.fromChar,clipText,marks);
                                if(seek>=0)sentenceStarts.put(new JSONObject().put("word",row.optInt("start")+sentence.fromWord).put("seekMs",startMs+seek));
                            }
                            meta.put("sentenceStarts",sentenceStarts);
                            out.write(frames.frames);segments.put(meta);
                            // Include the timing/PCM generation, not merely the dictionary revision.
                            signature.append(key).append(':').append(checksum).append(':').append(hash(meta.toString())).append(';');
                            offset+=frames.frames.length;time+=frames.durationUs;
                        }
                    }
                    String fingerprint=hash(signature.toString());
                    if(previous!=null&&previous.optInt("version")==3&&fingerprint.equals(previous.optString("fingerprint"))&&mergedPresent(ctx,dir,previous)){
                        if(previous.optInt("dictionaryRevision",-1)!=archivedRevision){previous.put("dictionaryRevision",archivedRevision);writePackedManifest(ctx,dir,previous);}
                        count++;continue;
                    }
                    JSONObject index=new JSONObject();
                    index.put("version",3).put("mode","packed").put("bookId",hash(BookUriMigration.legacy(ctx,uri)));
                    index.put("chapter",chapter+1).put("dictionaryRevision",archivedRevision).put("publishedAt",System.currentTimeMillis());
                    index.put("fingerprint",fingerprint).put("length",offset).put("durationMs",(time+500)/1000).put("audioSha256",digest(temp));
                    index.put("segments",segments).put("readest",parts.get(0).optBoolean("readest",false)).put("wordsFile",INDEX_NAME);
                    if(index.toString().getBytes(StandardCharsets.UTF_8).length>32*1024*1024)throw new IOException("Слишком большой индекс главы");
                    created=writeNew(ctx,dir,chapterAudioName(chapter,toc),"audio/mpeg",temp);
                    // Verify the exact external bytes before switching the manifest.
                    try(InputStream in=ctx.getContentResolver().openInputStream(created.getUri())){
                        if(in==null||!index.optString("audioSha256").equals(digest(in)))throw new IOException("SAF MP3 checksum mismatch");
                    }
                    if(!valid.getAsBoolean()||guardRevision!=EdgeDictionaryStore.get(ctx).revisionNumber())return count;
                    index.put("audioFile",created.getName()).put("audioUri",created.getUri().toString());
                    commitAttempted=true;writePackedManifest(ctx,dir,index);committed=true;count++;
                    EdgeSavedBookRegistry.committed(ctx,uri,title,chapter,created.length());
                    if(index.optBoolean("readest",false))EdgeReadestChapterPlan.remember(ctx,uri,chapter);
                    if(previous!=null&&dir.findFile(ROLLBACK_NAME)==null){
                        for(String name:new String[]{audioName(previous),wordsName(previous)})if(!INDEX_NAME.equals(name)){
                            DocumentFile stale=dir.findFile(name);
                            if(stale!=null&&!created.getUri().equals(stale.getUri()))stale.delete();
                        }
                        if("fragments".equals(previous.optString("mode"))){
                            DocumentFile fragments=dir.findFile("fragments");
                            if(fragments!=null){
                                JSONArray oldParts=previous.optJSONArray("segments");
                                if(oldParts!=null)for(int j=0;j<oldParts.length();j++){
                                    JSONObject r=oldParts.optJSONObject(j);if(r==null)continue;
                                    for(String name:new String[]{r.optString("audioFile"),r.optString("wordsFile")}){
                                        if(!simpleFileName(name,".mp3")&&!simpleFileName(name,".json"))continue;
                                        DocumentFile obsolete=fragments.findFile(name);if(obsolete!=null)obsolete.delete();
                                    }
                                }
                                if(fragments.listFiles().length==0)fragments.delete();
                            }
                        }
                    }
                }finally{temp.delete();if(!committed&&!commitAttempted&&created!=null)created.delete();}
            }
        }catch(Exception e){publishFailure(e);if(ReaderDiagnosticLog.enabled())Log.w(TAG,"Packed chapter",e);}
        finally{if(count>0){invalidate();DownloadChangeBus.publish("edge:"+uri);}}
        return count;
    }
    static synchronized boolean acceptUnchangedPacked(Context ctx,String uri,String title,JSONArray queue,
            BookChapterIndex toc,ArrayList<Integer> starts,int number,int revision){
        try{
            if(number<0||EdgeDictionaryStore.get(ctx).revisionNumber()!=revision)return false;
            LazyChapter old=lazyChapter(ctx,uri,title,number);
            if(old==null||old.index.optInt("version")!=3)return false;
            JSONArray before=old.index.optJSONArray("segments"),after=oneChapter(queue,toc,starts,number);
            if(before==null||before.length()!=after.length()||after.length()==0)return false;
            for(int i=0;i<after.length();i++){
                JSONObject a=after.optJSONObject(i),b=before.optJSONObject(i);
                if(a==null||b==null||!a.optString("key").equals(b.optString("key"))||
                    a.optInt("start")!=b.optInt("start")||a.optInt("end")!=b.optInt("end"))return false;
                JSONObject timing=b.optJSONObject("timing");
                if(timing==null||a.optString("mapHash").isEmpty()||!a.optString("mapHash").equals(timing.optString("mapSha256")))return false;
            }
            DocumentFile all=chapters(ctx,uri,title,false);if(all==null)return false;
            for(SafMember f:members(ctx,all.getUri())){
                if(!f.directory||chapterNumber(f.name)!=number)continue;
                DocumentFile dir=all.findFile(f.name);if(dir==null||!mergedPresent(ctx,dir,old.index))continue;
                if(EdgeDictionaryStore.get(ctx).revisionNumber()!=revision)return false;
                if(old.index.optInt("dictionaryRevision",-1)!=revision){
                    JSONObject updated=new JSONObject(old.index.toString());updated.put("dictionaryRevision",revision);
                    writePackedManifest(ctx,dir,updated);invalidate();DownloadChangeBus.publish("edge:"+uri);
                }
                return true;
            }
        }catch(Exception e){if(ReaderDiagnosticLog.enabled())Log.w(TAG,"Packed unchanged comparison",e);}
        return false;
    }
    /** Only previously saved v2 chapters are migration candidates. This path
     * never synthesizes speech or replaces an already packed chapter.
     */
    static synchronized boolean migratePackedChapter(Context ctx,String uri,String title,File local,
            BookChapterIndex toc,ArrayList<Integer> starts,int number,java.util.function.BooleanSupplier valid){
        try{
            if(!valid.getAsBoolean())return false;
            LazyChapter old=lazyChapter(ctx,uri,title,number);
            if(old==null||old.index.optInt("version")!=2)return false;
            JSONArray rows=old.index.optJSONArray("segments");if(rows==null||rows.length()==0)return false;
            File staging=new File(ctx.getCacheDir(),"edge-migration-"+Long.toHexString(System.nanoTime()));
            if(!staging.mkdirs())return false;
            try{
                for(int i=0;i<rows.length();i++){
                    if(!valid.getAsBoolean())return false;
                    JSONObject row=rows.optJSONObject(i);
                    if(row==null||!restoreClip(ctx,uri,title,staging,number,row.optString("key"),valid))return false;
                }
                return publishPacked(ctx,uri,title,staging,rows,toc,starts,old.index.optInt("dictionaryRevision",-1),valid)>0;
            }finally{File[] files=staging.listFiles();if(files!=null)for(File f:files)f.delete();staging.delete();}
        }catch(Exception e){if(ReaderDiagnosticLog.enabled())Log.w(TAG,"Packed migration",e);return false;}
    }
    /** Read only saved chapter manifests; no full audio verification. */
    static Map<Integer,Integer> savedReadestRevisions(Context ctx,String uri,String title,java.util.function.BooleanSupplier valid){
        Map<Integer,Integer> result=new java.util.TreeMap<>();
        try{
            DocumentFile all=chapters(ctx,uri,title,false);if(all==null)return result;
            String identity=hash(BookUriMigration.legacy(ctx,uri));
            for(SafMember dir:members(ctx,all.getUri())){
                if(!valid.getAsBoolean())break;
                if(!dir.directory)continue;int n=chapterNumber(dir.name);if(n<0)continue;
                ArrayList<SafMember> contents=members(ctx,dir.uri);
                SafMember f=member(contents,INDEX_NAME);if(f==null)f=member(contents,ROLLBACK_NAME);if(f==null)continue;
                JSONObject row=readChapterMember(ctx,contents);
                if(identity.equals(row.optString("bookId"))&&row.optBoolean("readest",false)&&row.optInt("chapter")==n+1)
                    result.put(n,row.optInt("dictionaryRevision",-1));
            }
        }catch(Exception e){if(ReaderDiagnosticLog.enabled())Log.w(TAG,"Dictionary archive revisions",e);}
        return result;
    }
    /** Rehydrate fragments from completed SAF chapters to a disposable internal cache. */
    static synchronized int restore(Context ctx,String uri,String title,File target){
        return restoreChapter(ctx,uri,title,target,-1);
    }
    /** Lazy restore: only this chapter when the current job lacks cached clips. */
    static synchronized int restoreChapter(Context ctx,String uri,String title,File target,
            int chapterNumber){
        if(!EdgeFolderPicker.available(ctx))return 0;
        try{
            DocumentFile all=chapters(ctx,uri,title,false);
            if(all==null)return 0;
            if(!target.isDirectory()&&!target.mkdirs())return 0;
            int restored=0;
            for(DocumentFile chapter:all.listFiles()){
                if(!chapter.isDirectory())continue;
                if(chapterNumber>=0 && (chapter.getName()==null ||
                    !chapter.getName().startsWith(String.format(Locale.ROOT,"%03d - ",chapterNumber+1))))
                    continue;
                DocumentFile idx=chapter.findFile(INDEX_NAME);
                if(idx==null&&chapter.findFile(ROLLBACK_NAME)==null)continue;
                JSONObject index=readChapterIndex(ctx,chapter);
                DocumentFile mp3=indexedFile(ctx,chapter,index,"audioUri","audioFile",audioName(index));
                if(!hash(BookUriMigration.legacy(ctx,uri)).equals(index.optString("bookId")))continue;
                if(index.optInt("version")==2&&"fragments".equals(index.optString("mode"))){
                    DocumentFile clips=chapter.findFile("fragments");
                    JSONArray rows=index.optJSONArray("segments");
                    if(clips==null||rows==null)continue;
                    for(int i=0;i<rows.length();i++){
                        JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                        String key=row.optString("key","");
                        if(!key.matches("[a-f0-9]{64}"))continue;
                        String name=String.format(Locale.ROOT,"%04d",i+1);
                        DocumentFile src=clips.findFile(row.optString("audioFile",name+".mp3"));
                        DocumentFile words=clips.findFile(row.optString("wordsFile",name+".words.json"));
                        if(src==null||words==null)continue;
                        File to=new File(target,key+".mp3");
                        if(EdgeTimingRepair.pending(to))continue;
                        // A complete repaired local pair can be newer than the SAF copy.
                        if(EdgeTimingRepair.repairedLocal(to)){restored++;continue;}
                        if(to.length()!=src.length()||!row.optString("sha256").equals(digest(to))){
                            File temp=new File(target,key+".fragment.part");
                            try(InputStream in=ctx.getContentResolver().openInputStream(src.getUri());
                                OutputStream out=new FileOutputStream(temp)){
                                if(in==null)throw new Exception("Недоступен исходный фрагмент");
                                byte[] buf=new byte[16384];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
                            }
                            if(!row.optString("sha256").equals(digest(temp))){temp.delete();continue;}
                            if(to.exists())to.delete();if(!temp.renameTo(to))throw new Exception("Не удалось восстановить MP3");
                        }
                        File sidecar=new File(target,key+".mp3.words.json");
                        try(InputStream in=ctx.getContentResolver().openInputStream(words.getUri());
                            OutputStream out=new FileOutputStream(sidecar)){
                            if(in==null)throw new Exception("Нет WordBoundary");
                            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
                        }
                        restored++;
                    }
                    continue;
                }
                if(index.optInt("version")==3&&mp3!=null){
                    JSONArray packed=index.optJSONArray("segments");
                    if(packed==null)continue;
                    boolean needsRestore=false;
                    for(int i=0;i<packed.length();i++){
                        JSONObject r=packed.optJSONObject(i);if(r==null)continue;String k=r.optString("key");
                        if(!k.matches("[a-f0-9]{64}"))continue;
                        File f=new File(target,k+".mp3");
                        if(!f.isFile()||f.length()<1500||!EdgeWordTimings.sidecar(f).isFile()){needsRestore=true;break;}
                    }
                    if(!needsRestore){restored+=packed.length();continue;}
                    File spool=File.createTempFile("edge-packed-restore-",".mp3",ctx.getCacheDir());
                    try{
                        try(InputStream in=ctx.getContentResolver().openInputStream(mp3.getUri());OutputStream out=new FileOutputStream(spool)){
                            if(in==null)throw new IOException("SAF MP3 unavailable");
                            byte[] buffer=new byte[32768];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
                        }
                        if(spool.length()!=index.optLong("length",-1)||!index.optString("audioSha256").equals(digest(spool)))continue;
                        for(int i=0;i<packed.length();i++){
                            JSONObject row=packed.optJSONObject(i);
                            if(row!=null&&restorePacked(ctx,mp3.getUri(),spool,index,row,target,ALWAYS_RESTORE))restored++;
                        }
                    }finally{spool.delete();}
                    continue;
                }
                if(index.optInt("version")!=1||mp3==null)continue;
                JSONArray parts=index.optJSONArray("segments");if(parts==null)continue;
                // A corrupted or truncated external MP3 must NEVER be trusted
                // as a source for offline playback or its WordBoundary mapping.
                String expected=index.optString("audioSha256","");
                if(expected.length()!=64)continue;
                try(InputStream verify=ctx.getContentResolver().openInputStream(mp3.getUri())){
                    if(verify==null||!expected.equals(digest(verify)))continue;
                }
                try(InputStream stream=ctx.getContentResolver().openInputStream(mp3.getUri())){
                    if(stream==null)continue;
                    long pos=0;
                    for(int i=0;i<parts.length();i++){
                        JSONObject row=parts.optJSONObject(i);if(row==null)break;
                        String key=row.optString("key","");int size=row.optInt("length",0);
                        long offset=row.optLong("offset",-1);
                        if(!key.matches("[0-9a-f]{64}")||size<1500||size>24*1024*1024||offset<pos)break;
                        byte[] buffer=new byte[16384];while(pos<offset){
                            int n=stream.read(buffer,0,(int)Math.min(buffer.length,offset-pos));
                            if(n<0)throw new Exception("Truncated MP3");pos+=n;
                        }
                        File file=new File(target,key+".mp3");boolean present=EdgeTimingRepair.pending(file)||EdgeTimingRepair.repairedLocal(file)||(file.isFile()&&file.length()==size);
                        File temp=new File(target,key+".restore.part");
                        try(OutputStream out=present?new ByteArrayOutputStream():new FileOutputStream(temp)){
                            int remaining=size;
                            while(remaining>0){int n=stream.read(buffer,0,Math.min(buffer.length,remaining));
                                if(n<0)throw new Exception("Incomplete MP3");
                                if(!present)out.write(buffer,0,n);remaining-=n;pos+=n;
                            }
                        }
                        if(!present){if(file.exists())file.delete();if(!temp.renameTo(file))throw new Exception("MP3 restore failed");}
                        if(EdgeTimingRepair.pending(file))continue;
                        JSONArray boundary=row.optJSONArray("words");
                        if(!EdgeTimingRepair.repairedLocal(file)&&boundary!=null&&boundary.length()>0){
                            ArrayList<EdgeWordTimings.Word> words=new ArrayList<>();
                            for(int k=0;k<boundary.length();k++){
                                JSONArray w=boundary.optJSONArray(k);if(w!=null&&w.length()==4)
                                    words.add(new EdgeWordTimings.Word(w.optLong(0),w.optLong(1),w.optInt(2),w.optInt(3)));
                            }
                            if(!present||!EdgeWordTimings.sidecar(file).isFile())
                                EdgeWordTimings.storeAligned(file,row.optString("text",""),words);
                        }
                        restored++;
                    }
                }
            }
            return restored;
        }catch(Exception ex){{if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Could not restore SAF audio",ex);}return 0;}
    }
    /** Load one chapter's manifest and document map once for the nearby clip window.
     * Immutable indices are invalidated on publish/delete/folder change, not by timer.
     */
    private static LazyChapter lazyChapter(Context ctx,String uri,String title,int chapterNumber)
            throws Exception {
        Uri tree=EdgeFolderPicker.selected(ctx);
        String cacheKey=String.valueOf(tree)+"|"+uri+"|"+chapterNumber;
        LazyChapter cached=lazyChapters.get(cacheKey);
        if(cached!=null)return cached;
        // A fresh book has no SAF chapter at all. Never traverse its folder for
        // every single text fragment until a publish/invalidation event arrives.
        if(lazyMissingChapters.contains(cacheKey))return null;
        DocumentFile all=chapters(ctx,uri,title,false);
        if(all==null){lazyMissingChapters.add(cacheKey);return null;}
        for(SafMember dir:members(ctx,all.getUri())){
            if(!dir.directory||chapterNumber(dir.name)!=chapterNumber)continue;
            ArrayList<SafMember> contents=members(ctx,dir.uri);
            SafMember f=member(contents,INDEX_NAME);if(f==null)f=member(contents,ROLLBACK_NAME);
            if(f==null)continue;
            JSONObject index=readChapterMember(ctx,contents);
            EdgeArchiveLayoutIndex.Entry hint=entry(index,hash(BookUriMigration.legacy(ctx,uri)),chapterNumber,f.uri.toString(),f.modified,f.size);
            if(hint==null)continue;
            layoutIndex(ctx,uri).put(chapterNumber,hint);
            SafMember clips=member(contents,"fragments");
            LazyChapter result=new LazyChapter(index,index.optInt("version")==2&&clips!=null&&clips.directory?members(ctx,clips.uri):contents);
            lazyChapters.put(cacheKey,result);
            return result;
        }
        lazyMissingChapters.add(cacheKey);
        return null;
    }
    /** v174: only a requested MP3+WordBoundary is restored. No full-book walk,
     * no repeated SHA-256 reads for a fragment already present in the local cache.
     * Called only on the chapter publisher executor, never on the main thread.
     */
    private static final java.util.function.BooleanSupplier ALWAYS_RESTORE=()->true;
    static synchronized boolean restoreClip(Context ctx,String uri,String title,File target,
            int chapterNumber,String key){
        return restoreClip(ctx,uri,title,target,chapterNumber,key,ALWAYS_RESTORE);
    }
    static synchronized boolean restoreClip(Context ctx,String uri,String title,File target,
            int chapterNumber,String key,java.util.function.BooleanSupplier mayPublish){
        if(key==null||!key.matches("[a-fA-F0-9]{64}")||!mayPublish.getAsBoolean())return false;
        File audio=new File(target,key+".mp3");
        File words=new File(target,key+".mp3.words.json");
        if(EdgeTimingRepair.pending(audio))return false;
        if(audio.isFile()&&audio.length()>1500&&words.isFile()&&words.length()>0)return true;
        try{
            if(!target.isDirectory()&&!target.mkdirs())return false;
            LazyChapter chapter=lazyChapter(ctx,uri,title,chapterNumber);
            if(chapter==null)return false;
            JSONObject index=chapter.index;
            if(index.optInt("version")==3){
                JSONObject row=chapter.rows.get(key);
                SafMember packed=chapter.files.get(index.optString("audioFile"));
                return row!=null&&packed!=null&&!packed.directory&&restorePacked(ctx,packed.uri,index,row,target,mayPublish);
            }
            if(index.optInt("version")==1){
                // Legacy whole-chapter restoration cannot be canceled safely.
                // Never let it race the foreground network synthesis.
                if(mayPublish!=null && mayPublish!=ALWAYS_RESTORE)return false;
                restoreChapter(ctx,uri,title,target,chapterNumber);
                return audio.isFile()&&audio.length()>1500;
            }
            if(index.optInt("version")!=2||!"fragments".equals(index.optString("mode")))return false;
            JSONObject row=chapter.rows.get(key);
            if(row==null)return false;
            SafMember source=chapter.files.get(row.optString("audioFile",""));
            SafMember timing=chapter.files.get(row.optString("wordsFile",""));
            if(source==null||timing==null)return false;
            if(!audio.isFile()||audio.length()!=source.size){
                File part=new File(target,key+".lazy.part");
                try(InputStream in=ctx.getContentResolver().openInputStream(source.uri);
                    OutputStream out=new FileOutputStream(part)){
                    if(in==null)throw new Exception("SAF MP3 недоступен");
                    byte[] buffer=new byte[32768];int n;
                    while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
                }
                if((source.size>=0&&part.length()!=source.size)||
                    !row.optString("sha256").equals(digest(part))){part.delete();return false;}
                if(!mayPublish.getAsBoolean()){part.delete();return false;}
                // Never overwrite an MP3 that finished synthesis while SAF was reading.
                if(audio.isFile()&&audio.length()>1500){part.delete();}
                else {
                    if(audio.exists()&&!audio.delete()){part.delete();return false;}
                    if(!part.renameTo(audio))throw new Exception("Не удалось сохранить MP3 фрагмент");
                }
            }
            if(!words.isFile()||words.length()==0){
                File temp=new File(target,key+".words.lazy.part");
                try(InputStream in=ctx.getContentResolver().openInputStream(timing.uri);
                    OutputStream out=new FileOutputStream(temp)){
                    if(in==null)throw new Exception("SAF WordBoundary недоступен");
                    byte[] buffer=new byte[8192];int n;
                    while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
                }
                if(temp.length()==0){temp.delete();return false;}
                if(!mayPublish.getAsBoolean()){temp.delete();return false;}
                if(words.isFile()&&words.length()>0){temp.delete();}
                else {
                    if(words.exists()&&!words.delete()){temp.delete();return false;}
                    if(!temp.renameTo(words))throw new Exception("Не удалось сохранить WordBoundary");
                }
            }
            if(row.optInt("pcmVersion",0)==2 && row.optString("sha256","").equals(digest(audio)))EdgeReadestAudio.rememberArchived(audio,row);
            return audio.isFile()&&audio.length()>1500&&words.isFile();
        }catch(Exception problem){{if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Lazy restore failed, chapter="+chapterNumber,problem);}}
        return false;
    }
    /** Publish all complete chapter fragments without auto-merging. SAF is authoritative. */
    static synchronized int publishFragments(Context ctx,String uri,String title,File localMp3,
        JSONArray queue,BookChapterIndex toc,ArrayList<Integer> wordStarts){
        lastPublishError="";publishStage("Проверка фрагментов и папки");
        if(!EdgeFolderPicker.available(ctx)||queue==null||queue.length()==0){lastPublishError="Папка или очередь недоступна";return 0;}
        try{
            Map<Integer,ArrayList<JSONObject>> groups=new HashMap<>();
            for(int i=0;i<queue.length();i++){
                JSONObject row=queue.optJSONObject(i);if(row==null)continue;
                int number=chapterFor(toc,wordStarts,row.optInt("start",0));
                ArrayList<JSONObject> list=groups.get(number);
                if(list==null){list=new ArrayList<>();groups.put(number,list);}list.add(row);
            }
            DocumentFile folder=chapters(ctx,uri,title,true);if(folder==null)return 0;
            int count=0;
            for(Map.Entry<Integer,ArrayList<JSONObject>> group:groups.entrySet()){
                int chapter=group.getKey();ArrayList<JSONObject> parts=group.getValue();
                if(parts.isEmpty())continue;
                boolean complete=true;StringBuilder sign=new StringBuilder();
                int missingAudio=0,missingTiming=0;String firstMissing="";
                for(JSONObject row:parts){
                    String clipKey=row.optString("key");
                    File f=new File(localMp3,clipKey+".mp3");
                    File timings=new File(localMp3,clipKey+".mp3.words.json");
                    if(EdgeTimingRepair.pending(f)||!f.isFile()||f.length()<1500){
                        complete=false;missingAudio++;
                        if(firstMissing.isEmpty())firstMissing=clipKey.substring(0,Math.min(12,clipKey.length()));
                        continue;
                    }
                    if(!timings.isFile()||timings.length()==0){
                        complete=false;missingTiming++;
                        if(firstMissing.isEmpty())firstMissing=clipKey.substring(0,Math.min(12,clipKey.length()));
                        continue;
                    }
                    sign.append(clipKey).append(':').append(f.length()).append(':').append(f.lastModified()).append(';');
                    if(row.optBoolean("readest",false))sign.append("readest217:").append(row.optInt("pcmVersion",0)).append(';');
                }
                if(!complete){
                    lastPublishError="Глава "+(chapter+1)+": нет MP3="+missingAudio+
                        ", нет разметки="+missingTiming+", первый ключ="+firstMissing;
                    {if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Публикация отложена: "+lastPublishError);}
                    continue;
                }
                String name=toc!=null&&chapter<toc.size()?toc.get(chapter).title:"Глава";
                String folderName=String.format(Locale.ROOT,"%03d - %s",chapter+1,safe(name,55));
                DocumentFile dir=folder.findFile(folderName);
                if(dir==null)dir=folder.createDirectory(folderName);
                if(dir==null)continue;
                String fingerprint=hash(sign.toString());
                DocumentFile prior=dir.findFile(INDEX_NAME);
                JSONObject previousIndex=null;
                if(prior!=null)try{
                    JSONObject old=new JSONObject(text(ctx,prior,32*1024*1024));
                    previousIndex=old;
                    // The classic live publisher cannot overwrite a committed Readest chapter.
                    if(old.optBoolean("readest",false)&&!parts.get(0).optBoolean("readest",false)&&(fragmentsPresent(ctx,dir,old)||mergedPresent(ctx,dir,old))){count++;continue;}
                    if(fingerprint.equals(old.optString("fingerprint"))&&
                        "fragments".equals(old.optString("mode"))&&fragmentsPresent(ctx,dir,old)){
                        if(old.optInt("dictionaryRevision",-1)!=EdgeDictionaryStore.get(ctx).revisionNumber()){
                            old.put("dictionaryRevision",EdgeDictionaryStore.get(ctx).revisionNumber());
                            writeManifest(ctx,dir,old);
                        }
                        if(old.optBoolean("readest",false))EdgeReadestChapterPlan.remember(ctx,uri,chapter);count++;continue;
                    }
                    if(fingerprint.equals(old.optString("fingerprint"))&&
                        mergedPresent(ctx,dir,old)){if(old.optBoolean("readest",false))EdgeReadestChapterPlan.remember(ctx,uri,chapter);count++;continue;}
                }catch(Exception ignored){}
                publishStage("Сохранение фрагментов главы "+(chapter+1));
                DocumentFile clips=dir.findFile("fragments");
                if(clips==null)clips=dir.createDirectory("fragments");
                if(clips==null)throw new Exception("Нет папки фрагментов");
                JSONArray segments=new JSONArray();
                ArrayList<DocumentFile> justCreated=new ArrayList<>();
                try{
                    for(int i=0;i<parts.size();i++){
                        JSONObject row=parts.get(i);
                        String key=row.getString("key"),no=String.format(Locale.ROOT,"%04d",i+1);
                        File mp3=new File(localMp3,key+".mp3");
                        File words=new File(localMp3,key+".mp3.words.json");
                        if(!words.isFile())throw new Exception("Не найдена разметка WordBoundary");
                        DocumentFile audioDoc=writeNew(ctx,clips,no+".mp3","audio/mpeg",mp3);
                        justCreated.add(audioDoc);
                        DocumentFile wordsDoc=writeNew(ctx,clips,no+".words.json","application/json",words);
                        justCreated.add(wordsDoc);
                        JSONObject entry=new JSONObject(row.toString());
                        entry.put("audioFile",audioDoc.getName());entry.put("wordsFile",wordsDoc.getName());
                        entry.put("sha256",digest(mp3));segments.put(entry);
                    }
                    JSONObject index=new JSONObject();index.put("version",2);
                    index.put("mode","fragments");index.put("chapter",chapter+1);
                    index.put("bookId",hash(BookUriMigration.legacy(ctx,uri)));index.put("fingerprint",fingerprint);
                    index.put("dictionaryRevision",EdgeDictionaryStore.get(ctx).revisionNumber());
                    index.put("segments",segments);index.put("readest",parts.get(0).optBoolean("readest",false));
                    writeManifest(ctx,dir,index);
                    EdgeSavedBookRegistry.committed(ctx,uri,title,chapter,0L);
                    if(index.optBoolean("readest",false))EdgeReadestChapterPlan.remember(ctx,uri,chapter);
                    count++;
                    // Once the new manifest is committed, release the older generation.
                    if(previousIndex!=null&&"fragments".equals(previousIndex.optString("mode"))){
                        JSONArray older=previousIndex.optJSONArray("segments");
                        if(older!=null)for(int n=0;n<older.length();n++){
                            JSONObject part=older.optJSONObject(n);if(part==null)continue;
                            String prefix=String.format(Locale.ROOT,"%04d",n+1);
                            for(String staleName:new String[]{part.optString("audioFile",prefix+".mp3"),
                                    part.optString("wordsFile",prefix+".words.json")}){
                                try{DocumentFile stale=clips.findFile(staleName);if(stale!=null)stale.delete();}
                                catch(Exception ignored){{if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Old fragment cleanup deferred");}}
                            }
                        }
                    }
                }catch(Exception e){
                    for(DocumentFile file:justCreated)try{file.delete();}catch(Exception ignored){}
                    throw e;
                }
            }
            if(count>0){invalidate();DownloadChangeBus.publish("edge:"+uri);}return count;
        }catch(Exception e){publishFailure(e);{if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Failed to publish fragments",e);}return 0;}
    }
    /** Check only the current chapter, never a full-book snapshot. */
    private static boolean chapterPresent(Context c,String uri,String title,int number)throws Exception{
        DocumentFile folders=chapters(c,uri,title,false);
        if(folders==null)return false;
        String identity=hash(BookUriMigration.legacy(c,uri));
        for(SafMember dir:members(c,folders.getUri())){
            if(!dir.directory||chapterNumber(dir.name)!=number)continue;
            ArrayList<SafMember> contents=members(c,dir.uri);
            SafMember f=member(contents,INDEX_NAME);if(f==null)f=member(contents,ROLLBACK_NAME);if(f==null)continue;
            JSONObject index=readChapterMember(c,contents);
            if(entry(index,identity,number,f.uri.toString(),f.modified,f.size)==null)continue;
            if("fragments".equals(index.optString("mode"))){
                SafMember clips=member(members(c,dir.uri),"fragments");
                JSONArray parts=index.optJSONArray("segments");
                if(clips==null||!clips.directory||parts==null||parts.length()==0)continue;
                java.util.Set<String> names=new java.util.HashSet<>();
                for(SafMember f2:members(c,clips.uri))if(!f2.directory)names.add(f2.name);
                boolean complete=true;
                for(int i=0;i<parts.length();i++){
                    String no=String.format(Locale.ROOT,"%04d",i+1);
                    JSONObject row=parts.optJSONObject(i);
                    if(row==null||!names.contains(row.optString("audioFile",no+".mp3"))||
                            !names.contains(row.optString("wordsFile",no+".words.json"))){complete=false;break;}
                }
                if(complete)return true;
            }else{
                DocumentFile doc=folders.findFile(dir.name);
                if(doc!=null&&mergedPresent(c,doc,index))return true;
            }
        }
        return false;
    }
    static synchronized boolean packedCurrent(Context c,String uri,String title,int number,int revision){
        try{
            LazyChapter current=lazyChapter(c,uri,title,number);
            return current!=null&&current.index.optInt("version")==3&&current.index.optInt("dictionaryRevision",-1)==revision&&chapterPresent(c,uri,title,number);
        }catch(Exception e){return false;}
    }
    /** Background reader publication must not replace a valid user-downloaded chapter. */
    static synchronized int publishReadestIfMissing(Context c,String uri,String title,File local,JSONArray rows,BookChapterIndex toc,ArrayList<Integer> starts,int number){
        try{
            if(DownloadOperationCoordinator.blocked("edge:"+uri))return 0;
            LazyChapter old=lazyChapter(c,uri,title,number);
            if(old!=null&&chapterPresent(c,uri,title,number)){
                if(!old.index.optBoolean("readest",false))return 1;
                if(old.index.optInt("version")==3&&old.index.optInt("dictionaryRevision",-1)==EdgeDictionaryStore.get(c).revisionNumber())return 1;
            }
        }catch(Exception inaccessible){return 0;} // Fail closed on a provider/read failure.
        return publishFragmentsOne(c,uri,title,local,rows,toc,starts,number);
    }
    /** Read-only entry point for the SAF explorer. Book identity is resolved by the existing marker. */
    static DocumentFile browseChapters(Context c,String uri,String title)throws Exception{return chapters(c,uri,title,false);}
    static JSONObject browseIndex(Context c,DocumentFile chapter)throws Exception{
        DocumentFile doc=chapter.findFile(INDEX_NAME);return doc==null&&chapter.findFile(ROLLBACK_NAME)==null?new JSONObject():readChapterIndex(c,chapter);
    }
    /** Update only one already indexed v2 SAF fragment. Never rebuild a merged
     * chapter or replace an exported audio book. New documents are verified
     * before publishing their names in the existing chapter manifest. */
    static synchronized String publishTimingRepair(Context ctx,String uri,String title,int chapterNumber,
            String key,int start,int end,File audio){
        if(!EdgeTimingRepair.repairedLocal(audio)||EdgeTimingRepair.pending(audio))return "local_changed";
        if(!key.matches("[a-f0-9]{64}"))return "invalid_key";
        DocumentFile nextAudio=null,nextWords=null;boolean manifestAttempted=false;
        try{
            DocumentFile all=chapters(ctx,uri,title,false);if(all==null)return "no_saved_chapter";
            String prefix=String.format(Locale.ROOT,"%03d - ",chapterNumber+1);
            for(DocumentFile chapter:all.listFiles()){
                if(chapter==null||!chapter.isDirectory()||chapter.getName()==null||!chapter.getName().startsWith(prefix))continue;
                DocumentFile manifest=chapter.findFile(INDEX_NAME);if(manifest==null)continue;
                JSONObject index=new JSONObject(text(ctx,manifest,32*1024*1024));
                if(!hash(BookUriMigration.legacy(ctx,uri)).equals(index.optString("bookId")))continue;
                if(index.optInt("version")==3){
                    JSONArray packed=index.optJSONArray("segments");if(packed==null)return "missing_manifest_data";
                    boolean found=false;
                    for(int i=0;i<packed.length();i++){
                        JSONObject row=packed.optJSONObject(i);
                        if(row!=null&&key.equals(row.optString("key"))&&row.optInt("start",-1)==start&&row.optInt("end",-1)==end){
                            found=true;
                            if(row.optBoolean("readest",false))EdgeReadestAudio.annotate(audio,row,row.optInt("gapMs",150));
                            break;
                        }
                    }
                    if(!found)return "segment_not_found";
                    UnifiedBookSession session=UnifiedBookSession.open(ctx,Uri.parse(uri));
                    return publishPacked(ctx,uri,title,audio.getParentFile(),packed,session.book.chapters,
                        session.ttsWordPositions(),index.optInt("dictionaryRevision",-1),()->!EdgeTimingRepair.pending(audio))>0?"saved":"save_failed";
                }
                if(index.optInt("version")!=2||!"fragments".equals(index.optString("mode")))return "merged_archive_unchanged";
                DocumentFile folder=chapter.findFile("fragments");JSONArray rows=index.optJSONArray("segments");
                if(folder==null||rows==null)return "missing_manifest_data";
                for(int i=0;i<rows.length();i++){
                    JSONObject row=rows.optJSONObject(i);
                    if(row==null||!key.equals(row.optString("key"))||row.optInt("start",-1)!=start||row.optInt("end",-1)!=end)continue;
                    String oldAudio=row.optString("audioFile",""),oldWords=row.optString("wordsFile","");
                    if(!simpleFileName(oldAudio,".mp3")||!simpleFileName(oldWords,".json"))return "invalid_manifest_names";
                    String no=String.format(Locale.ROOT,"%04d",i+1);
                    File side=EdgeWordTimings.sidecar(audio);
                    nextAudio=writeNew(ctx,folder,no+".mp3","audio/mpeg",audio);
                    nextWords=writeNew(ctx,folder,no+".words.json","application/json",side);
                    if(!simpleFileName(nextAudio.getName(),".mp3")||!simpleFileName(nextWords.getName(),".json"))throw new IOException("SAF repair invalid names");
                    if(nextAudio.length()!=audio.length()||nextWords.length()!=side.length())throw new IOException("SAF repair length mismatch");
                    String checksum=digest(audio);
                    try(InputStream saved=ctx.getContentResolver().openInputStream(nextAudio.getUri())){
                        if(saved==null||!checksum.equals(digest(saved)))throw new IOException("SAF repair checksum mismatch");
                    }
                    try(InputStream saved=ctx.getContentResolver().openInputStream(nextWords.getUri())){
                        if(saved==null||!digest(side).equals(digest(saved)))throw new IOException("SAF repair timing checksum mismatch");
                    }
                    row.put("audioFile",nextAudio.getName());row.put("wordsFile",nextWords.getName());row.put("sha256",checksum);
                    // The remainder of the chapter and its dictionary revision stay unchanged.
                    index.put("fingerprint",hash(index.optString("fingerprint","")+"|repair|"+key+"|"+checksum));
                    manifestAttempted=true;writeManifest(ctx,chapter,index);
                    // Never remove a document still referenced by another row.
                    boolean audioReferenced=false,wordsReferenced=false;
                    for(int j=0;j<rows.length();j++){
                        JSONObject other=rows.optJSONObject(j);if(other==null)continue;
                        audioReferenced|=oldAudio.equals(other.optString("audioFile"));
                        wordsReferenced|=oldWords.equals(other.optString("wordsFile"));
                    }
                    try{if(!audioReferenced){DocumentFile old=folder.findFile(oldAudio);if(old!=null)old.delete();}}
                    catch(Exception ignored){}
                    try{if(!wordsReferenced){DocumentFile old=folder.findFile(oldWords);if(old!=null)old.delete();}}
                    catch(Exception ignored){}
                    invalidate();DownloadChangeBus.publish("edge:"+uri);return "saved";
                }
                return "fragment_not_indexed";
            }
            return "no_saved_chapter";
        }catch(Exception e){
            // If manifest publication was attempted, keep both generations:
            // a non-atomic document provider may have accepted the update despite
            // reporting a close failure. Existing files are never deleted here.
            if(!manifestAttempted){try{if(nextAudio!=null)nextAudio.delete();}catch(Exception ignored){}
                try{if(nextWords!=null)nextWords.delete();}catch(Exception ignored){}}
            invalidate();return "save_failed";
        }
    }
    /** Read the durable manifest when the temporary full-book queue has been evicted. */
    static synchronized JSONArray queueFromSAF(Context c,String uri,String title,int number){
        JSONArray result=new JSONArray();
        try{
            DocumentFile folders=chapters(c,uri,title,false);
            if(folders==null)return result;
            for(DocumentFile dir:folders.listFiles()){
                if(!dir.isDirectory()||dir.getName()==null||!dir.getName().startsWith(
                    String.format(Locale.ROOT,"%03d - ",number+1)))continue;
                DocumentFile idx=dir.findFile(INDEX_NAME);if(idx==null)continue;
                JSONObject record=new JSONObject(text(c,idx,32*1024*1024));
                if(!hash(BookUriMigration.legacy(c,uri)).equals(record.optString("bookId")))continue;
                JSONArray rows=record.optJSONArray("segments");
                if(rows!=null)for(int i=0;i<rows.length();i++){
                    JSONObject entry=rows.optJSONObject(i);if(entry!=null)result.put(entry);
                }
                break;
            }
        }catch(Exception e){{if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Cannot load SAF chapter queue",e);}}
        return result;
    }
    /** Manually merge an already persisted chapter: restore its pieces, merge and verify. */
    static synchronized boolean mergeChapter(Context ctx,String uri,String title,int chapter,File local,
        JSONArray queue,BookChapterIndex toc,ArrayList<Integer> starts){
        try{
            if(!local.isDirectory())local.mkdirs();
            restore(ctx,uri,title,local);
            // Convert the selected chapter ONLY; do not silently merge other chapters.
            JSONArray selected=new JSONArray();
            for(int i=0;i<queue.length();i++){
                JSONObject row=queue.optJSONObject(i);
                if(row!=null&&chapterFor(toc,starts,row.optInt("start",0))==chapter)selected.put(row);
            }
            if(selected.length()==0)return false;
            int merged=publishOne(ctx,uri,title,local,selected,toc,starts,chapter);
            if(merged==0)return false;
            // Successful manifest commit already confirms the merged chapter.
            // Do not reread its full MP3 over SAF just to finish a manual merge.
            DocumentFile all=chapters(ctx,uri,title,false);
            if(all!=null)for(DocumentFile dir:all.listFiles()){
                if(dir.isDirectory()&&dir.getName()!=null&&dir.getName().startsWith(
                    String.format(Locale.ROOT,"%03d - ",chapter+1))){
                    DocumentFile fragments=dir.findFile("fragments");
                    if(fragments!=null)fragments.delete();
                }
            }
            invalidate();DownloadChangeBus.publish("edge:"+uri);return true;
        }catch(Exception e){{if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Manual merge failed",e);}return false;}
    }
    /** Delete only the selected chapter and its SAF assets, never the rest of the book. */
    static synchronized boolean deleteChapter(Context ctx,String uri,String title,int chapter){
        try{
            DocumentFile all=chapters(ctx,uri,title,false);if(all==null){invalidate();layoutIndex(ctx,uri).remove(chapter);EdgeSavedBookRegistry.removeChapter(ctx,uri,chapter);return true;}
            for(DocumentFile dir:all.listFiles()){
                if(!dir.isDirectory()||dir.getName()==null||!dir.getName().startsWith(
                    String.format(Locale.ROOT,"%03d - ",chapter+1)))continue;
                DocumentFile idx=dir.findFile(INDEX_NAME);
                if(idx==null)continue;
                JSONObject data=new JSONObject(text(ctx,idx,32*1024*1024));
                if(!hash(BookUriMigration.legacy(ctx,uri)).equals(data.optString("bookId")))return false;
                if(!dir.delete())return false;
            }
            EdgeReadestChapterPlan.forget(ctx,uri,chapter);invalidate();layoutIndex(ctx,uri).remove(chapter);EdgeSavedBookRegistry.removeChapter(ctx,uri,chapter);DownloadChangeBus.publish("edge:"+uri);return true;
        }catch(Exception e){{if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Delete chapter failed",e);}return false;}
    }
    static final class SavedBook {
        final String uri,title;final int chapters,readyChapters;final long bytes;final boolean verified;
        SavedBook(String uri,String title,int chapters,int readyChapters,long bytes,boolean verified){
            this.uri=uri;this.title=title;this.chapters=chapters;this.readyChapters=readyChapters;this.bytes=bytes;this.verified=verified;
        }
    }
    /** Discover owned SAF chapters and retain previously verified records when a
     * provider is unavailable. Use the same identity and manifest checks as snapshot. */
    // A successful strict SAF listing distinguishes deleted audio from temporary
    // permission/provider failures. Never erase the durable registry on uncertainty.
    private static boolean archiveHasAudio(Context ctx,Uri dir)throws Exception{
        SafMember chapters=member(members(ctx,dir),"Главы");
        if(chapters==null||!chapters.directory)return false;
        for(SafMember chapter:members(ctx,chapters.uri)){
            if(!chapter.directory)continue;
            ArrayList<SafMember> files=members(ctx,chapter.uri);
            for(SafMember file:files)if(!file.directory&&file.size!=0&&file.name.toLowerCase(Locale.ROOT).endsWith(".mp3"))return true;
            SafMember fragments=member(files,"fragments");
            if(fragments!=null&&fragments.directory)
                for(SafMember file:members(ctx,fragments.uri))if(!file.directory&&file.size!=0&&file.name.toLowerCase(Locale.ROOT).endsWith(".mp3"))return true;
        }
        return false;
    }
    private static java.util.Set<String> confirmedEmptyRegistry(Context ctx,java.util.List<EdgeSavedBookRegistry.Record> records,Map<String,SavedBook> verified){
        java.util.Set<String> absent=new java.util.HashSet<>();
        for(EdgeSavedBookRegistry.Record record:records){
            String key=BookUriMigration.current(ctx,record.uri);
            if(!verified.containsKey(key))absent.add(key);
        }
        if(absent.isEmpty()||!EdgeFolderPicker.available(ctx))return java.util.Collections.emptySet();
        try{
            for(SafMember folder:members(ctx,root(ctx).getUri())){
                if(!folder.directory)continue;
                SafMember marker=member(members(ctx,folder.uri),".edge-book.json");
                if(marker==null)continue;
                JSONObject book=manifest(ctx,marker);
                String uri=book.optString("uri","");
                if(uri.isEmpty())continue;
                String key=BookUriMigration.current(ctx,BookUriMigration.legacy(ctx,uri));
                if(absent.contains(key)&&(!hash(BookUriMigration.legacy(ctx,uri)).equals(book.optString("id"))||archiveHasAudio(ctx,folder.uri)))absent.remove(key);
            }
            return absent;
        }catch(Exception unavailable){
            return java.util.Collections.emptySet();
        }
    }
    static synchronized ArrayList<SavedBook> savedBooks(Context ctx){
        long now=android.os.SystemClock.elapsedRealtime();
        if(bookCache!=null&&now-bookCacheAt<15000L)return new ArrayList<>(bookCache);
        Map<String,SavedBook> result=new java.util.LinkedHashMap<>();
        if(EdgeFolderPicker.available(ctx))try{
            for(DocumentFile folder:root(ctx).listFiles())try{
                if(!folder.isDirectory())continue;
                DocumentFile marker=folder.findFile(".edge-book.json");
                if(marker==null)continue;
                JSONObject book=new JSONObject(text(ctx,marker,4096));
                String uri=book.optString("uri",""),title=book.optString("title",folder.getName());
                if(uri.isEmpty())continue;
                String identity=hash(BookUriMigration.legacy(ctx,uri));
                if(!identity.equals(book.optString("id"))){
                    if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("DOWNLOADS","EDGE_ID_MISMATCH");
                    continue;
                }
                Map<Integer,Long> verified=new HashMap<>();
                java.util.Set<Integer> ready=new java.util.HashSet<>();
                int dictionaryRevision=EdgeDictionaryStore.get(ctx).revisionNumber();
                DocumentFile chapters=folder.findFile("Главы");
                if(chapters!=null)for(DocumentFile chapter:chapters.listFiles())try{
                    if(!chapter.isDirectory()||(chapter.findFile(INDEX_NAME)==null&&chapter.findFile(ROLLBACK_NAME)==null))continue;
                    JSONObject index=readChapterIndex(ctx,chapter);
                    if(!identity.equals(index.optString("bookId")))continue;
                    int number=index.optInt("chapter",0)-1;if(number<0)continue;
                    long bytes=0;
                    if(mergedPresent(ctx,chapter,index)){
                        DocumentFile mp3=indexedFile(ctx,chapter,index,"audioUri","audioFile",audioName(index));
                        if(mp3!=null)bytes=Math.max(0,mp3.length());
                    }else if(fragmentsPresent(ctx,chapter,index)){
                        DocumentFile fragments=chapter.findFile("fragments");
                        if(fragments!=null)for(DocumentFile f:fragments.listFiles())
                            if(f.getName()!=null&&f.getName().endsWith(".mp3"))bytes+=Math.max(0,f.length());
                    }else continue;
                    verified.put(number,Math.max(bytes,verified.getOrDefault(number,0L)));
                    if(index.optInt("dictionaryRevision",-1)==dictionaryRevision)ready.add(number);
                }catch(Exception e){if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_SAVE","CHAPTER_SCAN_FAILED "+e.getClass().getSimpleName());}
                if(!verified.isEmpty()){
                    EdgeSavedBookRegistry.remember(ctx,uri,title,verified);
                    long bytes=0;for(long b:verified.values())bytes+=b;
                    String current=BookUriMigration.current(ctx,BookUriMigration.legacy(ctx,uri));
                    result.put(current,new SavedBook(current,title,verified.size(),ready.size(),bytes,true));
                    if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("DOWNLOADS","EDGE_DISCOVERED chapters="+verified.size());
                }
            }catch(Exception e){if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_SAVE","BOOK_SCAN_FAILED "+e.getClass().getSimpleName());}
        }catch(Exception ex){if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("DOWNLOADS","EDGE_ROOT_SCAN_FAILED "+ex.getClass().getSimpleName());}
        java.util.List<EdgeSavedBookRegistry.Record> records=EdgeSavedBookRegistry.all(ctx);
        java.util.Set<String> empty=confirmedEmptyRegistry(ctx,records,result);
        for(EdgeSavedBookRegistry.Record record:records){
            String current=BookUriMigration.current(ctx,record.uri);
            if(empty.contains(current)){if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("DOWNLOADS","EDGE_EMPTY_HIDDEN");continue;}
            if(!result.containsKey(current)){
                result.put(current,new SavedBook(current,record.title,record.chapters.size(),0,record.bytes(),false));
                if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("DOWNLOADS","EDGE_REGISTRY_FALLBACK chapters="+record.chapters.size());
            }
        }
        bookCache=new ArrayList<>(result.values());bookCacheAt=now;
        return new ArrayList<>(bookCache);
    }
    /** Completed, index-committed chapters only. This is executed off the UI thread. */
    static int exportableCount(Context ctx,String uri,String title){
        return snapshot(ctx,uri,title).states.size();
    }
    private static final class ExportChapter {
        final int number;
        final ArrayList<DocumentFile> parts=new ArrayList<>();
        ExportChapter(int number){this.number=number;}
    }
    private static String exportName(int chapter,BookChapterIndex toc){
        String prefix=String.format(Locale.ROOT,"%03d",chapter+1);
        if(toc==null||chapter>=toc.size()||toc.size()==0){
            ArrayList<String> cached=null;
            return "Глава "+prefix+".mp3";
        }
        String title=toc.get(chapter).title;
        if(title==null||title.trim().isEmpty())return "Глава "+prefix+".mp3";
        return prefix+" - "+safe(title,110)+".mp3";
    }
    private static boolean sourceCover(byte[] bytes){
        return bytes!=null&&bytes.length>100&&bytes.length<5*1024*1024&&
            ((bytes[0]&255)==255&&(bytes[1]&255)==216 ||
             bytes[0]==(byte)137&&bytes[1]=='P'&&bytes[2]=='N'&&bytes[3]=='G' ||
             bytes[0]=='R'&&bytes[1]=='I'&&bytes[2]=='F'&&bytes[3]=='F'&&
                bytes[8]=='W'&&bytes[9]=='E'&&bytes[10]=='B'&&bytes[11]=='P');
    }
    private static String coverSuffix(byte[] bytes){
        return bytes[0]==(byte)137?"png":bytes[0]=='R'?"webp":"jpg";
    }
    private static byte[] localCover(Context ctx,String uri){
        try{
            byte[] raw=HtmlFolderLibrary.coverBytes(ctx,uri);if(sourceCover(raw))return raw;
        }catch(Exception ignored){}
        try{
            byte[] raw=RanobesStorage.localCover(ctx,uri);if(sourceCover(raw))return raw;
        }catch(Exception ignored){}
        try{
            byte[] raw=RanobeLibStorage.localCover(ctx,uri);if(sourceCover(raw))return raw;
        }catch(Exception ignored){}
        try{
            File cached=CoverLoader.target(ctx,uri);
            if(cached.isFile()&&cached.length()<5*1024*1024){
                try(InputStream in=new FileInputStream(cached)){
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
                    while((n=in.read(buf))!=-1)bytes.write(buf,0,n);
                    byte[] raw=bytes.toByteArray();if(sourceCover(raw))return raw;
                }
            }
        }catch(Exception ignored){}
        // No network request or cover generation is permitted during export.
        return null;
    }
    private static DocumentFile commonCover(Context ctx,DocumentFile folder,String uri)throws Exception{
        DocumentFile previous=null;
        for(DocumentFile doc:folder.listFiles()){
            String name=doc.getName();
            if(name!=null&&name.matches("(?i)cover\\.(jpg|jpeg|png|webp)")){previous=doc;break;}
        }
        if(previous!=null)return previous;
        byte[] bytes=localCover(ctx,uri);
        if(bytes==null)return null; // Audio player offers manual cover selection later.
        String suffix=coverSuffix(bytes);
        DocumentFile cover=folder.createFile("image/"+("png".equals(suffix)?"png":
            "webp".equals(suffix)?"webp":"jpeg"),"cover."+suffix);
        if(cover==null)throw new Exception("Не удалось создать файл обложки");
        try(OutputStream out=ctx.getContentResolver().openOutputStream(cover.getUri(),"w")){
            if(out==null)throw new Exception("Нет потока записи обложки");
            out.write(bytes);out.flush();
        }catch(Exception failure){cover.delete();throw failure;}
        return cover;
    }
    /** Explicit transfer: a separate MP3 for EACH completed chapter; a single book cover.
     * Original Edge clips, WordBoundary and manifests are never modified.
     */
    static synchronized int exportAudiobook(Context ctx,String uri,String title,
            Uri destinationTree,BookChapterIndex toc)throws Exception {
        if(destinationTree==null)throw new Exception("Папка аудиотеки не выбрана");
        Uri sourceTree=EdgeFolderPicker.selected(ctx);
        if(sourceTree!=null&&sourceTree.equals(destinationTree))
            throw new Exception("Выберите другую папку аудиотеки, не папку Edge TTS");
        DocumentFile source=chapters(ctx,uri,title,false);
        if(source==null)throw new Exception("Не найдены сохранённые главы Edge TTS");
        java.util.TreeMap<Integer,ExportChapter> ready=new java.util.TreeMap<>();
        for(DocumentFile dir:source.listFiles()){
            if(dir==null||!dir.isDirectory())continue;
            DocumentFile manifest=dir.findFile(INDEX_NAME);if(manifest==null)continue;
            JSONObject index;
            try{index=readChapterIndex(ctx,dir);}
            catch(Exception damaged){
                {if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Skipping unreadable chapter manifest during audio-library export",damaged);}
                continue; // Another completed chapter must still be exportable.
            }
            if(!hash(BookUriMigration.legacy(ctx,uri)).equals(index.optString("bookId")))continue;
            int number=index.optInt("chapter",0)-1;
            if(number<0||(toc!=null&&toc.size()>0&&number>=toc.size())||ready.containsKey(number))continue;
            ExportChapter chapter=new ExportChapter(number);
            if("fragments".equals(index.optString("mode"))){
                if(!fragmentsPresent(ctx,dir,index))continue;
                DocumentFile clips=dir.findFile("fragments");JSONArray segments=index.optJSONArray("segments");
                if(clips==null||segments==null)continue;
                for(int i=0;i<segments.length();i++){
                    JSONObject row=segments.optJSONObject(i);
                    DocumentFile mp3=row==null?null:clips.findFile(row.optString("audioFile",""));
                    if(mp3==null||!mp3.isFile()){chapter.parts.clear();break;}
                    chapter.parts.add(mp3);
                }
            }else if(mergedPresent(ctx,dir,index)){
                DocumentFile mp3=indexedFile(ctx,dir,index,"audioUri","audioFile",audioName(index));
                if(mp3!=null)chapter.parts.add(mp3);
            }
            if(!chapter.parts.isEmpty())ready.put(number,chapter);
        }
        if(ready.isEmpty())throw new Exception("Нет полностью сохранённых глав для экспорта");
        DocumentFile root=DocumentFile.fromTreeUri(ctx,destinationTree);
        if(root==null||!root.canWrite())throw new Exception("Нет доступа к выбранной аудиотеке");
        String folderName=safe(title,75);
        DocumentFile folder=root.findFile(folderName);
        if(folder==null)folder=root.createDirectory(folderName);
        if(folder==null||!folder.isDirectory())throw new Exception("Не удалось создать папку книги");
        // One bounded directory listing for the explicit export; no background polling.
        java.util.HashMap<String,DocumentFile> existing=new java.util.HashMap<>();
        for(DocumentFile doc:folder.listFiles())if(doc.getName()!=null)existing.put(doc.getName(),doc);
        // The audio-library index is the commit record. An unindexed orphan left by a
        // process crash is NOT counted as a successful completed MP3 chapter.
        String docId;
        try{docId=android.provider.DocumentsContract.getDocumentId(folder.getUri());}
        catch(Exception e){docId=folder.getUri().toString();}
        AudioLibrary.Book book=new AudioLibrary.Book();
        book.id=destinationTree.toString()+"#"+docId;
        book.name=folder.getName();book.updated=System.currentTimeMillis();
        DocumentFile cover=commonCover(ctx,folder,uri);
        if(cover!=null)book.coverUri=cover.getUri().toString();
        java.util.TreeMap<String,DocumentFile> committed=new java.util.TreeMap<>(AudioLibrary::naturalCompare);
        for(AudioLibrary.Book previous:AudioLibrary.load(ctx))if(book.id.equals(previous.id)){
            for(String oldUri:previous.uris){
                for(Map.Entry<String,DocumentFile> pair:existing.entrySet()){
                    if(oldUri.equals(pair.getValue().getUri().toString())&&
                        pair.getKey().toLowerCase(Locale.ROOT).endsWith(".mp3")&&
                        !pair.getKey().matches(".* - [0-9]{4}\\.mp3")){
                        committed.put(pair.getKey(),pair.getValue());break;
                    }
                }
            }
            break;
        }
        for(ExportChapter entry:ready.values()){
            String name=exportName(entry.number,toc);
            DocumentFile already=existing.get(name);
            if(already==null)already=existing.get(name+".mp3"); // Some SAF providers append extension.
            if(already!=null){
                if(!committed.containsKey(already.getName())||already.length()<1000)
                    throw new Exception("В папке уже есть неподтверждённый MP3 главы "+(entry.number+1)+
                        ". Файл не перезаписан; выберите другую папку или удалите остаток сбоя");
                continue;
            }
            DocumentFile created=folder.createFile("audio/mpeg",name);
            if(created==null)throw new Exception("Глава "+(entry.number+1)+": не удалось создать MP3");
            try(OutputStream out=ctx.getContentResolver().openOutputStream(created.getUri(),"w")){
                if(out==null)throw new Exception("Глава "+(entry.number+1)+": SAF не открыл запись");
                String chapterTitle=toc!=null&&entry.number<toc.size()?toc.get(entry.number).title:
                    "Глава "+(entry.number+1);
                EdgeMp3ChapterExport.writeMetadata(out,chapterTitle,title,entry.number+1);
                EdgeMp3ChapterExport.Format format=new EdgeMp3ChapterExport.Format();
                for(DocumentFile part:entry.parts){
                    try(InputStream in=ctx.getContentResolver().openInputStream(part.getUri())){
                        if(in==null)throw new Exception("Глава "+(entry.number+1)+": фрагмент недоступен");
                        EdgeMp3ChapterExport.append(in,out,format);
                    }
                }
                if(format.frames==0||format.bytes<1000)throw new Exception("Глава "+(entry.number+1)+": нет MP3-кадров");
                out.flush();
            }catch(Exception failure){try{created.delete();}catch(Exception ignored){}
                throw new Exception("Ошибка экспорта главы "+(entry.number+1)+": "+failure.getMessage(),failure);}
            // Commit each successfully closed chapter immediately. A failure in a later
            // chapter cannot erase earlier exported tracks from the audio-library index.
            existing.put(created.getName(),created);
            committed.put(created.getName(),created);
            book.uris.clear();book.chapters.clear();
            for(Map.Entry<String,DocumentFile> track:committed.entrySet()){
                book.uris.add(track.getValue().getUri().toString());
                book.chapters.add(AudioLibrary.clean(track.getKey()));
            }
            AudioLibrary.merge(ctx,new java.util.ArrayList<>(java.util.Collections.singletonList(book)));
        }
        // Reuse prior tracks when nothing new was exported; preserve the book's
        // correct track order even after adding only chapters 1, 2 and 4.
        book.uris.clear();book.chapters.clear();
        for(Map.Entry<String,DocumentFile> track:committed.entrySet()){
            book.uris.add(track.getValue().getUri().toString());
            book.chapters.add(AudioLibrary.clean(track.getKey()));
        }
        if(!book.uris.isEmpty())
            AudioLibrary.merge(ctx,new java.util.ArrayList<>(java.util.Collections.singletonList(book)));
        if(cover!=null){String key="audio_cover:"+book.id;
            if(ctx.getSharedPreferences("reader",0).getString(key,"").isEmpty())
                ctx.getSharedPreferences("reader",0).edit().putString(key,book.coverUri).apply();}
        return book.uris.size();
    }

    /** Delete ONLY application-owned chapter assets after an explicit user request. */
    static boolean deleteSavedBook(Context ctx,String uri){
        if(!EdgeFolderPicker.available(ctx))return false;
        try{
            DocumentFile folder=book(ctx,uri,"",false);if(folder==null){if(EdgeSavedBookRegistry.contains(ctx,uri))return false;invalidate();layoutIndex(ctx,uri).clear();return true;}
            DocumentFile chapters=folder.findFile("Главы");if(chapters==null){if(EdgeSavedBookRegistry.contains(ctx,uri))return false;invalidate();layoutIndex(ctx,uri).clear();return true;}
            for(DocumentFile chapter:chapters.listFiles()){
                if(!chapter.isDirectory())continue;
                DocumentFile idx=chapter.findFile(INDEX_NAME);
                if(idx==null)continue;
                JSONObject index=new JSONObject(text(ctx,idx,32*1024*1024));
                if(!hash(BookUriMigration.legacy(ctx,uri)).equals(index.optString("bookId")))continue;
                DocumentFile audio=indexedFile(ctx,chapter,index,"audioUri","audioFile",audioName(index));
                DocumentFile words=indexedFile(ctx,chapter,index,"wordsUri","wordsFile",wordsName(index));
                for(DocumentFile file:new DocumentFile[]{audio,index.optInt("version")==3?null:words,idx,chapter.findFile(ROLLBACK_NAME)}){
                    if(file!=null&&!file.delete())throw new Exception("Невозможно удалить "+file.getName());
                }
                DocumentFile fragments=chapter.findFile("fragments");
                if(fragments!=null&&!fragments.delete())throw new Exception("Невозможно удалить фрагменты главы");
                if(chapter.listFiles().length==0)chapter.delete();
            }
            if(chapters.listFiles().length==0)chapters.delete();
            DocumentFile marker=folder.findFile(".edge-book.json");
            if(marker!=null&&folder.listFiles().length==1)marker.delete();
            if(folder.listFiles().length==0)folder.delete();
            EdgeReadestChapterPlan.forgetAll(ctx,uri);invalidate();layoutIndex(ctx,uri).clear();EdgeSavedBookRegistry.removeBook(ctx,uri);DownloadChangeBus.publish("edge:"+uri);return true;
        }catch(Exception ex){{if(ReaderDiagnosticLog.enabled()) Log.w(TAG,"Cannot delete saved chapter",ex);}return false;}
    }

}
