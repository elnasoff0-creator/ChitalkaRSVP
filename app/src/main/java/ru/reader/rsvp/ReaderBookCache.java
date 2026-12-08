package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.database.Cursor;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Versioned compact index: stores book text ONCE and word offsets, not repeated word strings. */
public final class ReaderBookCache {
    private static final int MAGIC=0x52424936; // RBI6: corrected FB2 whitespace and structural offsets.
    private static final int LEGACY_MAGIC=0x52424935, OLDER_MAGIC=0x52424934;
    private static final int MAX_WORDS=2_500_000;
    public static final class CachedBook {
        public final String title,author,text;
        public final ReadingWordMap map;
        public final BookChapterIndex chapters;
        CachedBook(String title,String author,String text,ReadingWordMap map,BookChapterIndex chapters){
            this.title=title;this.author=author;this.text=text;this.map=map;this.chapters=chapters;
        }
    }
    private ReaderBookCache(){}
    private static String digest(String value){
        try{
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            byte[] data=hash.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder();
            for(byte b:data)out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            return out.toString();
        }catch(Exception e){return Integer.toHexString(value.hashCode());}
    }
    private static File file(Context context,Uri uri){
        File dir=new File(WebPageImporter.temporary(context,uri.toString())?context.getCacheDir():context.getFilesDir(),"reader-index");
        if(!dir.exists())dir.mkdirs();
        return new File(dir,digest(uri.toString())+".bin");
    }
    private static long sourceSize(Context context,Uri uri){
        if("file".equalsIgnoreCase(uri.getScheme())){
            try{File source=new File(uri.getPath());
                if(source.isFile())return (source.length()*31L)^source.lastModified();
            }catch(Exception ignored){}
            return -1;
        }
        try(Cursor c=context.getContentResolver().query(uri,new String[]{OpenableColumns.SIZE},null,null,null)){
            if(c!=null&&c.moveToFirst()&&!c.isNull(0))return c.getLong(0);
        }catch(Exception ignored){}
        return -1;
    }
    /** Fast, non-reading revision. Never read or SHA-hash an HTML book simply
     * because the user returned from Settings, the library or another screen.
     * Local files include mtime; content:// providers supply their size.
     * Explicit download/import updates invalidate the cache separately.
     */
    static String revision(Context c,Uri uri){
        String path=uri.toString().toLowerCase(java.util.Locale.ROOT);if(path.matches(".*\\.(txt|docx|odt)$")||!c.getSharedPreferences("reader",0).getString("text_document_format:"+uri,"").isEmpty()){String facts=MediaFactsCache.revision(c,uri);return "size:"+sourceSize(c,uri)+"|"+facts+"|"+c.getSharedPreferences("reader",0).getString("txt_encoding:"+uri,"");}return "size:"+sourceSize(c,uri);
    }
    public static void invalidate(Context context,Uri uri){if(uri!=null){File f=file(context,uri);if(f.exists()){boolean deleted=f.delete();{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("CACHE","INDEX_DELETE result="+deleted);}}}}
    private static void writeString(DataOutputStream out,String value)throws IOException{
        byte[] bytes=(value==null?"":value).getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);out.write(bytes);
    }
    private static String readString(DataInputStream in,int limit)throws IOException{
        int len=in.readInt();
        if(len<0||len>limit)throw new IOException("Corrupt book cache");
        byte[] bytes=new byte[len];in.readFully(bytes);
        return new String(bytes,StandardCharsets.UTF_8);
    }
    public static CachedBook load(Context context,Uri uri){return read(context,uri,MAGIC);}
    static CachedBook loadLegacy(Context context,Uri uri){CachedBook previous=read(context,uri,LEGACY_MAGIC);return previous!=null?previous:read(context,uri,OLDER_MAGIC);}
    private static CachedBook read(Context context,Uri uri,int expectedMagic){
        File f=file(context,uri);
        if(!f.exists())return null;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(f)))){
            if(in.readInt()!=expectedMagic)return null;
            long original=in.readLong(),actual=sourceSize(context,uri);
            if(actual>=0&&original!=actual)return null;
            String storedRevision=readString(in,256),now=revision(context,uri);
            // Reuse v159 SHA-index files without recomputing their hashes.
            // The stored size/mtime has already been compared above.
            boolean legacyHtmlIndex=storedRevision.startsWith("sha256:")&&actual>=0&&original==actual;
            if(now.isEmpty()||(!storedRevision.equals(now)&&!legacyHtmlIndex))return null;
            String title=readString(in,2_000_000),author=readString(in,2_000_000),text=readString(in,60_000_000);
            int count=in.readInt();
            if(count<=0||count>MAX_WORDS)return null;
            int[] starts=new int[count],ends=new int[count];
            for(int i=0;i<count;i++){
                starts[i]=in.readInt();ends[i]=in.readInt();
                if(starts[i]<0||ends[i]>text.length()||ends[i]<=starts[i]||(i>0&&starts[i]<ends[i-1]))return null;
            }
            int chapterCount=in.readInt();
            if(chapterCount<0||chapterCount>10000)return null;
            java.util.ArrayList<BookChapterIndex.Chapter> chapters=new java.util.ArrayList<>();
            for(int i=0;i<chapterCount;i++){
                String name=readString(in,16384);
                int start=in.readInt(),level=in.readInt();
                chapters.add(new BookChapterIndex.Chapter(name,start,0,level));
            }
            return new CachedBook(title,author,text,ReadingWordMap.fromOffsets(text,starts,ends),
                BookChapterIndex.build(chapters,text.length()));
        }catch(Exception e){return null;}
    }
    public static void store(Context context,Uri uri,String title,String author,String text,ReadingWordMap map,BookChapterIndex chapters){
        if(uri==null||text==null||map==null||map.size()==0)return;
        File destination=file(context,uri),temp=new File(destination.getParentFile(),destination.getName()+".tmp");
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(temp)))){
            out.writeInt(MAGIC);out.writeLong(sourceSize(context,uri));
            writeString(out,revision(context,uri));
            writeString(out,title);writeString(out,author);writeString(out,text);
            out.writeInt(map.size());
            for(int i=0;i<map.size();i++){out.writeInt(map.starts[i]);out.writeInt(map.ends[i]);}
            int n=chapters==null?0:chapters.size();out.writeInt(n);
            for(int i=0;i<n;i++){
                BookChapterIndex.Chapter c=chapters.get(i);
                writeString(out,c.title);out.writeInt(c.startChar);out.writeInt(c.level);
            }
        }catch(Exception e){temp.delete();{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("CACHE","INDEX_WRITE_ERROR type="+e.getClass().getSimpleName());}return;}
        // Android/Linux rename replaces atomically. Never delete the only old index on failure.
        if(!temp.renameTo(destination)){temp.delete();return;}
        {if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("CACHE","INDEX_WRITE bytes="+destination.length());}
    }
}
