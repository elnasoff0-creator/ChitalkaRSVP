package ru.reader.rsvp;

import android.content.Context;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.util.Base64;
import org.jsoup.nodes.Element;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;
import java.io.*;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Independent, bounded illustration index. Never changes the text or its word offsets. */
final class ReaderBookImages {
    static final int MAX_IMAGE=24*1024*1024,MAX_XML=48*1024*1024,MAX_COUNT=2000;
    static final long MAX_TOTAL=192L*1024*1024,MAX_ARCHIVE=512L*1024*1024;
    static final class Image {
        final File file; final String label; final boolean svg;
        Image(File file,String label,boolean svg){this.file=file;this.label=label;this.svg=svg;}
    }
    static final class Result implements AutoCloseable {
        final File dir;
        final ArrayList<Image> images=new ArrayList<>();
        final Set<String> seen=new HashSet<>();
        int skipped; long total;
        Result(File dir){this.dir=dir;}
        public void close(){File[] files=dir.listFiles();if(files!=null)for(File f:files)f.delete();dir.delete();}
    }
    private static boolean cacheCleaned;
    private static synchronized void cleanOldCache(Context c){
        if(cacheCleaned)return;cacheCleaned=true;
        File[] old=c.getCacheDir().listFiles((dir,name)->name.startsWith("reader-images-")&&!name.startsWith("reader-images-"+android.os.Process.myPid()+"-"));
        if(old!=null)for(File folder:old)if(folder.isDirectory()){File[] entries=folder.listFiles();if(entries!=null)for(File entry:entries)if(entry.isFile())entry.delete();folder.delete();}
    }
    private static void interrupted()throws IOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();}
    private static long copy(InputStream in,OutputStream out,long limit)throws IOException{
        byte[] buf=new byte[32768];long total=0;int n;
        while((n=in.read(buf))!=-1){interrupted();total+=n;if(total>limit)throw new IOException("Image archive limit exceeded");out.write(buf,0,n);}return total;
    }
    private static byte[] read(InputStream in,int max)throws IOException{try(InputStream src=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){copy(src,out,max);return out.toByteArray();}}
    private static InputStream open(Context c,Uri uri)throws IOException{InputStream in=c.getContentResolver().openInputStream(uri);if(in==null)throw new IOException("Source unavailable");return in;}
    private static byte[] zipBytes(ZipFile zip,String path,int limit)throws IOException{
        ZipEntry entry=zip.getEntry(path);if(entry==null||entry.isDirectory())throw new IOException("Missing archive entry: "+path);
        if(entry.getSize()>limit)throw new IOException("Entry too large");return read(zip.getInputStream(entry),limit);
    }
    /** Resolve only internal relative paths, including percent-encoded filenames. */
    static String relative(String base,String raw){return ReaderImagePaths.relative(base,raw);}
    static String filename(Context c,Uri uri){String name=uri.getLastPathSegment();try(Cursor cur=c.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(cur!=null&&cur.moveToFirst()&&cur.getString(0)!=null)name=cur.getString(0);}catch(Exception ignored){}return name==null?"":name;}
    static Result scan(Context c,Uri source)throws Exception{
        cleanOldCache(c);File dir=File.createTempFile("reader-images-"+android.os.Process.myPid()+"-","",c.getCacheDir());if(!dir.delete()||!dir.mkdir())throw new IOException("Cannot create illustration cache");
        Result result=new Result(dir);boolean success=false;
        try{
            String name=filename(c,source).toLowerCase(Locale.ROOT);
            String registered=c.getSharedPreferences("reader",0).getString("text_document_format:"+source,"");
            if(!registered.isEmpty()&&!name.endsWith("."+registered))name+="."+registered;
            if(name.endsWith(".epub")||name.endsWith(".docx")||name.endsWith(".odt")){
                File local="file".equals(source.getScheme())?new File(source.getPath()):null;
                File temporary=null;
                try{
                    if(local==null){temporary=new File(dir,"source.zip");try(InputStream in=open(c,source);OutputStream out=new FileOutputStream(temporary)){copy(in,out,MAX_ARCHIVE);}local=temporary;}
                    try(ZipFile zip=new ZipFile(local)){
                        if(zip.size()>20000)throw new IOException("Too many archive entries");
                        if(name.endsWith(".epub"))epub(zip,result);else if(name.endsWith(".docx"))docx(zip,result);else odt(zip,result);
                    }
                }finally{if(temporary!=null)temporary.delete();}
            }else if(name.endsWith(".fb2")){fb2(BookLoader.xml(read(open(c,source),MAX_XML)),result);}
            else if(name.endsWith(".html")||name.endsWith(".htm")){
                Element body=BookLoader.readingBody(BookLoader.decode(read(open(c,source),MAX_XML)));
                html(body,(raw,label)->{
                    if(raw.startsWith("data:")){data(result,raw,label);return;}
                    String path=relative("",raw);if(path==null){result.skipped++;return;}
                    add(result,path,label,()->openRelative(c,source,path));
                });
            }
            interrupted();success=true;return result;
        }finally{if(!success)result.close();}
    }
    private interface Source {InputStream open()throws Exception;}
    private interface Reference {void image(String path,String label)throws Exception;}
    private static void add(Result result,String key,String label,Source source)throws Exception{
        interrupted();if(key==null||key.isEmpty()||!result.seen.add(key))return;
        if(result.images.size()>=MAX_COUNT||result.total>=MAX_TOTAL){result.skipped++;return;}
        File file=new File(result.dir,"image-"+result.images.size());boolean keep=false;
        try{
            long length;try(InputStream in=source.open();OutputStream out=new FileOutputStream(file)){length=copy(in,out,Math.min(MAX_IMAGE,MAX_TOTAL-result.total));}
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),bounds);
            boolean svg=false;
            if(bounds.outWidth<=0||bounds.outHeight<=0){
                // SVG is rendered as an isolated image, never as an active document.
                if(length<=2L*1024*1024){
                    byte[] vector=read(new FileInputStream(file),2*1024*1024);
                    String header=new String(vector,0,Math.min(vector.length,4096),java.nio.charset.StandardCharsets.UTF_8);
                    if(header.contains("<svg")||header.matches("(?s).*<[^<> ]+:svg[\s>].*"))try{Document xml=BookLoader.xml(vector);svg="svg".equalsIgnoreCase(xml.getDocumentElement().getLocalName());}catch(Exception ignored){}
                }
                if(!svg)throw new IOException("Unsupported or oversized vector image");
            }
            result.images.add(new Image(file,label==null||label.trim().isEmpty()?"":label.trim(),svg));result.total+=length;keep=true;
        }catch(InterruptedIOException interrupted){throw interrupted;}
        catch(Exception failure){result.skipped++;}
        finally{if(!keep)file.delete();}
    }
    private static void data(Result result,String raw,String label)throws Exception{
        int comma=raw.indexOf(',');if(comma<0||!raw.substring(0,comma).toLowerCase(Locale.ROOT).startsWith("data:image/")||!raw.substring(0,comma).toLowerCase(Locale.ROOT).endsWith(";base64")||raw.length()-comma>MAX_IMAGE*4L/3+1024){result.skipped++;return;}
        String encoded=raw.substring(comma+1);
        // Exact SHA-256 deduplication without retaining very large base64 strings in the index.
        String key="data:"+TranslationProtocol.hash(encoded);
        add(result,key,label,()->new ByteArrayInputStream(Base64.decode(encoded,Base64.DEFAULT)));
    }
    private static void html(Element body,Reference reference)throws Exception{
        for(Element image:body.select("img,svg,image,object[type^='image/']")){
            interrupted();String tag=image.normalName();
            if(tag.equals("svg")){
                if(image.select("image").isEmpty()){
                    String encoded=Base64.encodeToString(image.clone().attr("xmlns","http://www.w3.org/2000/svg").outerHtml().getBytes(java.nio.charset.StandardCharsets.UTF_8),Base64.NO_WRAP);
                    reference.image("data:image/svg+xml;base64,"+encoded,image.attr("aria-label"));
                }
                continue;
            }
            String raw=tag.equals("image")?image.attr("href"):tag.equals("object")?image.attr("data"):image.attr("src");
            if(raw.isEmpty()&&tag.equals("image"))raw=image.attr("xlink:href");
            if(raw.isEmpty()&&tag.equals("img"))raw=image.attr("data-src");
            if(!raw.isEmpty())reference.image(raw.trim(),image.attr("alt"));
        }
    }
    private static void fromZip(ZipFile zip,Result result,String base,String raw,String label)throws Exception{
        if(raw.startsWith("data:")){data(result,raw,label);return;}
        String path=relative(base,raw);if(path==null){result.skipped++;return;}
        add(result,path,label,()->{ZipEntry e=zip.getEntry(path);if(e==null||e.isDirectory())throw new IOException("Missing image");return zip.getInputStream(e);});
    }
    private static void epub(ZipFile zip,Result result)throws Exception{
        String opf="";if(zip.getEntry("META-INF/container.xml")!=null){Document container=BookLoader.xml(zipBytes(zip,"META-INF/container.xml",MAX_XML));org.w3c.dom.Element root=BookLoader.first(container,"rootfile");if(root!=null)opf=root.getAttribute("full-path");}
        if(opf.isEmpty()||zip.getEntry(opf)==null){Enumeration<? extends ZipEntry> entries=zip.entries();while(entries.hasMoreElements()){String name=entries.nextElement().getName();if(name.endsWith(".opf")){opf=name;break;}}}
        if(opf.isEmpty())throw new IOException("No EPUB package");
        Document packageDoc=BookLoader.xml(zipBytes(zip,opf,MAX_XML));Map<String,String> hrefs=new HashMap<>(),types=new HashMap<>();
        NodeList items=packageDoc.getElementsByTagNameNS("*","item");for(int i=0;i<items.getLength();i++){org.w3c.dom.Element item=(org.w3c.dom.Element)items.item(i);hrefs.put(item.getAttribute("id"),item.getAttribute("href"));types.put(item.getAttribute("id"),item.getAttribute("media-type"));}
        NodeList spine=packageDoc.getElementsByTagNameNS("*","itemref");String base=BookLoader.base(opf);
        for(int i=0;i<spine.getLength();i++){
            interrupted();String id=((org.w3c.dom.Element)spine.item(i)).getAttribute("idref"),href=hrefs.get(id);if(href==null)continue;
            String path=relative(base,href);if(path==null||zip.getEntry(path)==null){result.skipped++;continue;}
            String type=types.get(id);if(type!=null&&type.startsWith("image/")){fromZip(zip,result,base,href,"");continue;}
            if(type!=null&&type.contains("ncx"))continue;
            try{Element body=BookLoader.readingBody(BookLoader.decode(zipBytes(zip,path,MAX_XML)));
                html(body,(raw,label)->fromZip(zip,result,BookLoader.base(path),raw,label));}
            catch(InterruptedIOException interrupted){throw interrupted;}catch(Exception unreadable){result.skipped++;}
        }
    }
    private static void fb2(Document doc,Result result)throws Exception{
        Map<String,org.w3c.dom.Element> binaries=new HashMap<>();NodeList nodes=doc.getElementsByTagNameNS("*","binary");
        for(int i=0;i<nodes.getLength();i++){org.w3c.dom.Element e=(org.w3c.dom.Element)nodes.item(i);binaries.put(e.getAttribute("id"),e);}
        NodeList bodies=doc.getElementsByTagNameNS("*","body");for(int b=0;b<bodies.getLength();b++){
            NodeList images=((org.w3c.dom.Element)bodies.item(b)).getElementsByTagNameNS("*","image");
            for(int i=0;i<images.getLength();i++){interrupted();org.w3c.dom.Element e=(org.w3c.dom.Element)images.item(i);String href=e.getAttributeNS("http://www.w3.org/1999/xlink","href");if(href.isEmpty())href=e.getAttribute("href");
                if(!href.startsWith("#")){result.skipped++;continue;}org.w3c.dom.Element binary=binaries.get(href.substring(1));if(binary==null){result.skipped++;continue;}
                add(result,href,e.getAttribute("alt"),()->{String encoded=binary.getTextContent();if(encoded.length()>MAX_IMAGE*2L)throw new IOException("Image too large");return new ByteArrayInputStream(Base64.decode(encoded,Base64.DEFAULT));});
            }
        }
    }
    private static void docx(ZipFile zip,Result result)throws Exception{
        if(zip.getEntry("word/_rels/document.xml.rels")==null)return;
        Document rels=BookLoader.xml(zipBytes(zip,"word/_rels/document.xml.rels",MAX_XML));Map<String,String> targets=new HashMap<>();
        NodeList links=rels.getElementsByTagNameNS("*","Relationship");for(int i=0;i<links.getLength();i++){org.w3c.dom.Element e=(org.w3c.dom.Element)links.item(i);if(!"External".equalsIgnoreCase(e.getAttribute("TargetMode"))&&e.getAttribute("Type").endsWith("/image"))targets.put(e.getAttribute("Id"),e.getAttribute("Target"));}
        Document doc=BookLoader.xml(zipBytes(zip,"word/document.xml",MAX_XML));NodeList elements=doc.getElementsByTagName("*");
        for(int i=0;i<elements.getLength();i++){interrupted();org.w3c.dom.Element e=(org.w3c.dom.Element)elements.item(i);String tag=e.getLocalName();if(!"blip".equals(tag)&&!"imagedata".equals(tag))continue;String id=e.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships","blip".equals(tag)?"embed":"id");
            if(id.isEmpty())id=e.getAttribute("blip".equals(tag)?"r:embed":"r:id");String href=targets.get(id);if(href!=null){if(href.startsWith("/")&&!href.startsWith("//"))fromZip(zip,result,"",href.substring(1),"");else fromZip(zip,result,"word/",href,"");}}
    }
    private static void odt(ZipFile zip,Result result)throws Exception{
        Document doc=BookLoader.xml(zipBytes(zip,"content.xml",MAX_XML));NodeList images=doc.getElementsByTagNameNS("urn:oasis:names:tc:opendocument:xmlns:drawing:1.0","image");
        for(int i=0;i<images.getLength();i++){interrupted();org.w3c.dom.Element e=(org.w3c.dom.Element)images.item(i);String href=e.getAttributeNS("http://www.w3.org/1999/xlink","href");
            if(!href.isEmpty())fromZip(zip,result,"",href,"");else{NodeList embedded=e.getElementsByTagNameNS("*","binary-data");if(embedded.getLength()>0){String encoded=embedded.item(0).getTextContent();if(encoded.length()>MAX_IMAGE*2L){result.skipped++;continue;}add(result,"odt:"+TranslationProtocol.hash(encoded),"",()->new ByteArrayInputStream(Base64.decode(encoded,Base64.DEFAULT)));}}
        }
    }
    private static InputStream openRelative(Context c,Uri source,String path)throws IOException{
        if("file".equals(source.getScheme())){File parent=new File(source.getPath()).getCanonicalFile().getParentFile();if(parent==null)throw new IOException("No parent directory");File f=new File(parent,path).getCanonicalFile();if(!f.getPath().startsWith(parent.getPath()+File.separator))throw new IOException("Outside book directory");return new FileInputStream(f);}
        // Only a tree-granted SAF document can resolve siblings; never guess content URIs.
        if(DocumentsContract.isTreeUri(source)){
            String id=DocumentsContract.getDocumentId(source);int slash=id.lastIndexOf('/'),colon=id.lastIndexOf(':');
            if(slash>=0||colon>=0){String prefix=id.substring(0,Math.max(slash,colon)+1);return open(c,DocumentsContract.buildDocumentUriUsingTree(source,prefix+path));}
        }
        throw new IOException("Relative image inaccessible");
    }
}
