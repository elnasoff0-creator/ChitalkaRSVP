package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;
import androidx.documentfile.provider.DocumentFile;
import android.os.Environment;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Persistent MangaLib CBZ collection and comic chapter index. */
final class MangaLibStorage {
    static final class Job {
        String slug="",series="",chapter="",volume="",number="",status="queued",error="",file="";
        long branch=0,bytes=0; int done=0,total=0;
        JSONObject json(){JSONObject o=new JSONObject();try{
            o.put("slug",slug);o.put("series",series);o.put("chapter",chapter);o.put("volume",volume);o.put("number",number);o.put("status",status);o.put("error",error);o.put("file",file);o.put("branch",branch);o.put("done",done);o.put("total",total);o.put("bytes",bytes);
        }catch(Exception ignored){}return o;}
        static Job read(JSONObject o){Job j=new Job();j.slug=o.optString("slug","");j.series=o.optString("series","");j.chapter=o.optString("chapter","");j.volume=o.optString("volume","");j.number=o.optString("number","");j.status=o.optString("status","queued");j.error=o.optString("error","");j.file=o.optString("file","");j.branch=o.optLong("branch",0);j.done=o.optInt("done",0);j.total=o.optInt("total",0);j.bytes=o.optLong("bytes",0);return j;}
        String id(){return slug+"|"+volume+"|"+number+"|"+branch;}
    }
    private static final String STORE="mangalib_jobs_v1";
    // In-memory page progress; disk checkpoints are batched and the image files
    // themselves are durable. A pause/cancel always overrides transient progress.
    private static final java.util.Map<String,Job> liveProgress=new java.util.HashMap<>();
    static synchronized void progress(Context ctx,Job job){
        liveProgress.put(job.id(),Job.read(job.json()));
        String bookId="manga:"+job.slug.trim().toLowerCase(Locale.ROOT);
        DownloadChangeBus.progress(ctx,bookId,"manga:"+job.id(),job.done,job.total,false);
    }

    private static ArrayList<Job> persistedCache;
    /** Once per process (or after an intentional mutation): no repeated JSON parsing
     * on every page, pause probe, or manager refresh. Return defensive Job copies.
     */
    private static ArrayList<Job> persistedJobs(Context ctx){
        if(persistedCache==null){
            persistedCache=new ArrayList<>();
            try{
                JSONArray records=new JSONArray(ctx.getSharedPreferences("reader",0).getString(STORE,"[]"));
                for(int i=0;i<records.length();i++){
                    JSONObject row=records.optJSONObject(i);
                    if(row!=null)persistedCache.add(Job.read(row));
                }
            }catch(Exception ignored){}
        }
        ArrayList<Job> result=new ArrayList<>();
        for(Job item:persistedCache)result.add(Job.read(item.json()));
        return result;
    }
    static synchronized ArrayList<Job> jobs(Context ctx){
        ArrayList<Job> out=persistedJobs(ctx);
        for(int i=0;i<out.size();i++){
            Job durable=out.get(i),latest=liveProgress.get(durable.id());
            if(latest!=null&&("running".equals(durable.status)||"queued".equals(durable.status)))
                out.set(i,Job.read(latest.json()));
        }
        return out;
    }
    static synchronized void put(Context ctx,Job job){
        File movedSource=null;
        // A downloaded chapter is published to the selected external folder after
        // its CBZ has been completed, never while the archive is being written.
        String target=externalDir(ctx,job.slug);
        if("complete".equals(job.status)&&!target.isEmpty()&&!isUri(job.file)){
            File current=new File(job.file);
            if(current.isFile()&&current.length()>0){
                try{
                    DocumentFile dir=externalFolder(ctx,job.slug);
                    if(dir==null||!dir.isDirectory()||!dir.canWrite())throw new IOException("Папка MangaLib недоступна");
                    DocumentFile vol=SafeDownloadTransfer.directory(dir,"Том "+safe(job.volume));
                    DocumentFile stored=SafeDownloadTransfer.copyFile(ctx,current,vol,current.getName(),new SafeDownloadTransfer.Result());
                    job.file=stored.getUri().toString();
                    if(SafeDownloadTransfer.appOwned(ctx,current))movedSource=current;
                }catch(Exception ex){{if(ReaderDiagnosticLog.enabled()) android.util.Log.w("MangaLibStorage","SAF publish deferred; CBZ kept locally",ex);}}
            }
        }
        // Do not serialize a volatile progress overlay into unrelated jobs.
        liveProgress.remove(job.id());
        ArrayList<Job> all=persistedJobs(ctx);boolean found=false;
        for(int i=0;i<all.size();i++)if(all.get(i).id().equals(job.id())){all.set(i,Job.read(job.json()));found=true;break;}
        if(!found)all.add(Job.read(job.json()));JSONArray a=new JSONArray();for(Job j:all)a.put(j.json());
        if(!ctx.getSharedPreferences("reader",0).edit().putString(STORE,a.toString()).commit()){
            persistedCache=null;
            throw new IllegalStateException("Не удалось сохранить главу MangaLib");
        }
        persistedCache=all;
        if(movedSource!=null)movedSource.delete();
        String bookId="manga:"+job.slug.trim().toLowerCase(Locale.ROOT);
        DownloadChangeBus.publish(bookId);
        DownloadChangeBus.progress(ctx,bookId,"manga:"+job.id(),job.done,job.total,
            "complete".equals(job.status));
    }
    /** One durable JSON commit for a batch of queued/paused chapters; no SAF copying. */
    static synchronized void putAll(Context ctx,java.util.List<Job> jobs){
        if(jobs==null||jobs.isEmpty())return;
        ArrayList<Job> all=persistedJobs(ctx);
        java.util.HashMap<String,Integer> positions=new java.util.HashMap<>();
        for(int i=0;i<all.size();i++)positions.put(all.get(i).id(),i);
        java.util.HashSet<String> changedBooks=new java.util.HashSet<>();
        for(Job job:jobs){
            liveProgress.remove(job.id());
            Integer at=positions.get(job.id());
            if(at==null){positions.put(job.id(),all.size());all.add(Job.read(job.json()));}
            else all.set(at,Job.read(job.json()));
            changedBooks.add("manga:"+job.slug.trim().toLowerCase(Locale.ROOT));
        }
        JSONArray data=new JSONArray();for(Job job:all)data.put(job.json());
        if(!ctx.getSharedPreferences("reader",0).edit().putString(STORE,data.toString()).commit()){
            persistedCache=null;throw new IllegalStateException("Не удалось сохранить очередь MangaLib");
        }
        persistedCache=all;
        for(String book:changedBooks)DownloadChangeBus.publish(book);
    }
    static synchronized Job find(Context ctx,String id){for(Job j:jobs(ctx))if(j.id().equals(id))return j;return null;}
    static ArrayList<Job> seriesJobs(Context ctx,String slug){ArrayList<Job> out=new ArrayList<>();for(Job j:jobs(ctx))if(j.slug.equals(slug)&&"complete".equals(j.status)&&exists(ctx,j.file))out.add(j);
        out.sort((a,b)->{int d=Double.compare(num(a.volume),num(b.volume));return d!=0?d:Double.compare(num(a.number),num(b.number));});return out;
    }
    static boolean isUri(String value){return value!=null&&value.startsWith("content://");}
    static String externalDir(Context ctx,String slug){return ctx.getSharedPreferences("mangalib_external_v158",0).getString(slug,"");}
    static DocumentFile externalFolder(Context ctx,String slug){
        android.content.SharedPreferences p=ctx.getSharedPreferences("mangalib_external_v158",0);
        String grant=p.getString(slug+":root","");
        String name=p.getString(slug+":name","");
        if(!grant.isEmpty()&&!name.isEmpty())try{
            DocumentFile parent=DocumentFile.fromTreeUri(ctx,Uri.parse(grant));
            DocumentFile found=parent==null?null:parent.findFile(name);
            return found!=null&&found.isDirectory()?found:null;
        }catch(Exception ignored){}
        String old=externalDir(ctx,slug);
        return old.isEmpty()?null:SafTreeDirectory.resolve(ctx,Uri.parse(old));
    }
    static void setExternalDir(Context ctx,String slug,String grantUri,String childName,String childUri)throws IOException{
        if(!ctx.getSharedPreferences("mangalib_external_v158",0).edit()
            .putString(slug,childUri).putString(slug+":root",grantUri)
            .putString(slug+":name",childName).commit())
            throw new IOException("Не сохранена новая папка MangaLib");
    }
    static boolean exists(Context ctx,String path){
        if(path==null||path.isEmpty())return false;
        if(isUri(path))try{
            DocumentFile doc=DocumentFile.fromSingleUri(ctx,Uri.parse(path));
            return doc!=null&&doc.isFile()&&doc.length()>0;
        }catch(Exception ex){return false;}
        return new File(path).isFile();
    }
    /** SAF CBZ files are staged in disposable cache only when the user opens a chapter. */
    private static final java.util.concurrent.locks.ReentrantLock READ_ARCHIVE_LOCK=new java.util.concurrent.locks.ReentrantLock();
    private static void checkReadCancelled() throws java.io.InterruptedIOException {if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();}
    static File localArchive(Context ctx,String value)throws IOException{
        try{READ_ARCHIVE_LOCK.lockInterruptibly();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException();}
        try{return localArchiveLocked(ctx,value);}finally{READ_ARCHIVE_LOCK.unlock();}
    }
    private static File localArchiveLocked(Context ctx,String value)throws IOException{
        if(!isUri(value))return new File(value);
        String key=Integer.toHexString(value.hashCode());
        File folder=new File(ctx.getCacheDir(),"mangalib_saf_read");if(!folder.isDirectory())folder.mkdirs();
        File cached=new File(folder,key+".cbz");
        DocumentFile remote=DocumentFile.fromSingleUri(ctx,Uri.parse(value));
        if(remote==null||!remote.isFile()||remote.length()<10||remote.length()>600_000_000L)
            throw new IOException("CBZ в выбранной папке недоступен");
        if(cached.isFile()&&cached.length()==remote.length()&&remote.lastModified()>0&&cached.lastModified()==remote.lastModified())return cached;
        File temporary=new File(folder,key+".part");
        try(InputStream in=ctx.getContentResolver().openInputStream(Uri.parse(value));
            OutputStream out=new FileOutputStream(temporary)){
            if(in==null)throw new IOException("Невозможно открыть CBZ");
            byte[] buffer=new byte[65536];int n;long count=0;
            while((n=in.read(buffer))!=-1){checkReadCancelled();count+=n;if(count>600_000_000L)throw new IOException("CBZ слишком велик");out.write(buffer,0,n);}
        }catch(Exception ex){temporary.delete();throw ex;}
        if(temporary.length()!=remote.length()){temporary.delete();throw new IOException("CBZ скопирован не полностью");}
        if(cached.exists()&&!cached.delete()){temporary.delete();throw new IOException("Ошибка временного кэша");}
        if(!temporary.renameTo(cached)){temporary.delete();throw new IOException("Не удалось сохранить временный CBZ");}
        if(remote.lastModified()>0)cached.setLastModified(remote.lastModified());
        return cached;
    }
    static ArrayList<String> extractForReading(Context ctx,String location)throws IOException {
        return extractForReading(ctx,localArchive(ctx,location));
    }
    static String comicUri(String slug){return "mangalib:"+MangaLibApi.validSlug(slug);}
    static void registerComic(Context ctx,Job job){
        ComicLibrary.Comic comic=ComicLibrary.find(ctx,comicUri(job.slug));
        if(comic==null){comic=new ComicLibrary.Comic();comic.uri=comicUri(job.slug);comic.kind="mangalib";comic.title=job.series;comic.chapter=0;comic.mode=1;}
        ComicLibrary.save(ctx,comic);
    }
    static File root(Context c){File base=c.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);if(base==null)base=c.getFilesDir();File f=new File(base,"Comics/MangaLib");if(!f.exists())f.mkdirs();return f;}
    static File seriesFolder(Context c,Job j){File d=LibTitleSlug.folder(root(c),j.slug);if(!d.exists())d.mkdirs();return d;}
    static String safe(String s){String r=s.replaceAll("[^\\p{L}\\p{N}._ -]","_").trim();if(r.isEmpty())return "chapter";return r.length()>80?r.substring(0,80):r;}
    static File chapterFile(Context c,Job j){
        File vol=new File(seriesFolder(c,j),"Том "+safe(j.volume));if(!vol.exists())vol.mkdirs();
        return new File(vol,"Глава "+safe(j.number)+"_"+Long.toString(j.branch)+".cbz");
    }
    /** Verified per-page download cache, kept after Pause/Retry, deleted only on completion. */
    static File stageDir(Context c,Job j){
        File dir=new File(seriesFolder(c,j),".pages_"+safe(j.volume)+"_"+safe(j.number)+"_"+j.branch);
        if(!dir.exists())dir.mkdirs();return dir;
    }
    static void clearStage(File dir){
        if(dir==null||!dir.isDirectory())return;
        File[] files=dir.listFiles();if(files!=null)for(File file:files)if(file.isFile())file.delete();
        dir.delete();
    }
    static ArrayList<ComicLibrary.Chapter> comicChapters(Context c,String slug){ArrayList<ComicLibrary.Chapter> out=new ArrayList<>();
        for(Job j:seriesJobs(c,slug)){
            ComicLibrary.Chapter ch=new ComicLibrary.Chapter();ch.title=j.chapter;ch.type="mangalib_cbz";
            ch.stableId="mangalib:"+j.id();ch.imagePaths.add(j.file);out.add(ch);
        }
        return out;
    }
    /** Reading cache only; does not modify the durable CBZ archive. */
    static ArrayList<String> extractForReading(Context c,File cbz) throws IOException {
        try{READ_ARCHIVE_LOCK.lockInterruptibly();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException();}
        try{return extractForReadingLocked(c,cbz);}finally{READ_ARCHIVE_LOCK.unlock();}
    }
    private static ArrayList<String> extractForReadingLocked(Context c,File cbz) throws IOException {
        ArrayList<String> pages=new ArrayList<>();if(!cbz.isFile()||cbz.length()>600_000_000L)return pages;
        String key=Long.toHexString(cbz.lastModified())+"_"+Long.toHexString(cbz.length())+"_"+Integer.toHexString(cbz.getAbsolutePath().hashCode());
        File cache=new File(c.getCacheDir(),"mangalib_pages/"+key);if(!cache.exists())cache.mkdirs();
        try(ZipFile zip=new ZipFile(cbz)){
            java.util.Enumeration<? extends ZipEntry> entries=zip.entries();int count=0;
            while(entries.hasMoreElements()){
                checkReadCancelled();ZipEntry e=entries.nextElement();String name=e.getName();
                if(e.isDirectory()||name.contains("/")||name.contains("\\")||!ComicLibrary.isImageName(name))continue;
                if(++count>500)throw new IOException("Превышено количество страниц");
                File out=new File(cache,name);
                if(!out.isFile()||out.length()!=e.getSize()){
                    if(e.getSize()>25_000_000L)throw new IOException("Слишком большая страница");
                    File temp=new File(cache,name+".part");
                    try(InputStream in=zip.getInputStream(e);OutputStream stream=new FileOutputStream(temp)){
                        byte[] buffer=new byte[8192];int n;long size=0;
                        while((n=in.read(buffer))!=-1){checkReadCancelled();size+=n;if(size>25_000_000L)throw new IOException("Слишком большая страница");stream.write(buffer,0,n);}
                    }catch(Exception ex){temp.delete();throw ex;}
                    if(out.exists()&&!out.delete()){temp.delete();throw new IOException("Ошибка кэша страницы");}
                    if(!temp.renameTo(out)){temp.delete();throw new IOException("Ошибка сохранения страницы");}
                }
                pages.add(out.getAbsolutePath());
            }
        }
        pages.sort((a,b)->ComicLibrary.natural(new File(a).getName(),new File(b).getName()));
        return pages;
    }
    private static double num(String s){try{return Double.parseDouble(s.replace(',','.'));}catch(Exception ex){return 0;}}
}
