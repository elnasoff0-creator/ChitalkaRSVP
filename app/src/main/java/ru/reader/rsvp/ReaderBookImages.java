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
        final File file; final String label,fingerprint; final boolean svg; final int width,height;
        Image(File file,String label,boolean svg,int width,int height,String fingerprint){this.file=file;this.label=label;this.svg=svg;this.width=width;this.height=height;this.fingerprint=fingerprint;}
    }
    static final class Placement {
        final int offset;final Image image;
        Placement(int offset,Image image){this.offset=offset;this.image=image;}
    }
    static final class Result implements AutoCloseable {
        final File dir;
        final ArrayList<Image> images=new ArrayList<>();
        final Set<String> seen=new HashSet<>();
        final Map<String,Image> byKey=new HashMap<>();
        final ArrayList<Placement> placements=new ArrayList<>();
        boolean anchored;
        String coverResource="",coverPageResource="";
        String coverDecisionKey,coverDecision,sourceStamp="";
        /** Only the first occurrence at the start of the book is a header candidate. */
        Placement initialCover(String fingerprint){
            if(!anchored||placements.isEmpty())return null;
            Placement first=placements.get(0);
            if(first.offset!=0)return null;
            Image declared=byKey.get(coverResource);
            if(byKey.get(coverPageResource)==first.image&&!coverPageResource.isEmpty())return first;
            if(declared!=null&&(declared==first.image||declared.fingerprint.equals(first.image.fingerprint)))return first;
            return fingerprint!=null&&!fingerprint.isEmpty()&&fingerprint.equals(first.image.fingerprint)?first:null;
        }
        Placement resolveInitialCover(Context context,String uri,String revision,String fingerprint){
            if(!anchored&&(!images.isEmpty()||skipped>0))return null;
            String key=ReaderCoverIdentity.of(uri.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String signature=ReaderCoverIdentity.of((revision+"\n"+sourceStamp+"\n"+fingerprint).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String pref="reader_cover_resolution_v1:"+key;
            if(!signature.equals(coverDecisionKey)){
                coverDecisionKey=signature;
                coverDecision=context.getSharedPreferences("reader",0).getString(pref,"");
            }
            String prefix=signature+":";
            if(coverDecision.startsWith(prefix)){
                String value=coverDecision.substring(prefix.length());
                if(value.equals("none"))return null;
                if(!placements.isEmpty()){
                    Placement first=placements.get(0);
                    if(first.offset==0&&value.equals(first.image.fingerprint))return first;
                }
            }
            Placement selected=initialCover(fingerprint);
            // A failed/partial scan is not a permanent negative result.
            if(selected!=null||skipped==0){
                coverDecision=prefix+(selected==null?"none":selected.image.fingerprint);
                context.getSharedPreferences("reader",0).edit().putString(pref,coverDecision).apply();
            }
            return selected;
        }
        void place(int offset,String key){Image image=byKey.get(key);if(image!=null&&offset>=0&&placements.size()<10000)placements.add(new Placement(offset,image));}
        /** A gallery-only resource cannot replace the independent book header. */
        boolean containsInlineCover(String fingerprint){
            if(!anchored||fingerprint==null||fingerprint.isEmpty())return false;
            for(Placement placement:placements)if(fingerprint.equals(placement.image.fingerprint))return true;
            return false;
        }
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
    static Result scan(Context c,Uri source)throws Exception{return scan(c,source,null);}
    static Result scan(Context c,Uri source,String expectedText)throws Exception{
        cleanOldCache(c);File dir=File.createTempFile("reader-images-"+android.os.Process.myPid()+"-","",c.getCacheDir());if(!dir.delete()||!dir.mkdir())throw new IOException("Cannot create illustration cache");
        Result result=new Result(dir);boolean success=false;
        // Supplement the text-cache revision with a modification stamp for same-size replacements.
        if("file".equals(source.getScheme()))result.sourceStamp=Long.toString(new File(source.getPath()).lastModified());
        else if("content".equals(source.getScheme()))try(Cursor cur=c.getContentResolver().query(source,new String[]{"last_modified"},null,null,null)){
            if(cur!=null&&cur.moveToFirst()&&cur.getString(0)!=null)result.sourceStamp=cur.getString(0);
        }catch(Exception ignored){}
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
                        if(name.endsWith(".epub")){epub(zip,result);if(expectedText!=null)traceEpub(zip,result,expectedText);}
                        else if(name.endsWith(".docx"))docx(zip,result,expectedText);else odt(zip,result,expectedText);
                    }
                }finally{if(temporary!=null)temporary.delete();}
            }else if(name.endsWith(".fb2")){
                Document doc=BookLoader.xml(read(open(c,source),MAX_XML));fb2(doc,result);
                if(expectedText!=null&&!result.images.isEmpty())try{ArrayList<BookLoader.ImageRef> refs=new ArrayList<>();BookLoader.Book book=BookLoader.fb2Book("","",doc,refs);trace(result,expectedText,book.text,refs,true);}catch(InterruptedIOException interrupted){throw interrupted;}catch(Exception ignored){}
            }
            else if(name.endsWith(".html")||name.endsWith(".htm")){
                String markup=BookLoader.decode(read(open(c,source),MAX_XML));
                Element body=BookLoader.readingBody(markup);
                html(body,(raw,label)->{
                    if(raw.startsWith("data:")){data(result,raw,label);return;}
                    String path=relative("",raw);if(path==null){result.skipped++;return;}
                    add(result,path,label,()->openRelative(c,source,path));
                });
                if(expectedText!=null&&!result.images.isEmpty())try{ArrayList<BookLoader.ImageRef> refs=new ArrayList<>();BookLoader.Book book=BookLoader.htmlBook(markup,"",refs);trace(result,expectedText,book.text,refs,false);}catch(InterruptedIOException interrupted){throw interrupted;}catch(Exception ignored){}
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
            java.security.MessageDigest digest=ReaderCoverIdentity.digest();
            long length;try(InputStream in=source.open();OutputStream out=new java.security.DigestOutputStream(new FileOutputStream(file),digest)){length=copy(in,out,Math.min(MAX_IMAGE,MAX_TOTAL-result.total));}
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),bounds);
            boolean svg=false;int width=bounds.outWidth,height=bounds.outHeight;
            if(bounds.outWidth<=0||bounds.outHeight<=0){
                // SVG is rendered as an isolated image, never as an active document.
                if(length<=2L*1024*1024){
                    byte[] vector=read(new FileInputStream(file),2*1024*1024);
                    String header=new String(vector,0,Math.min(vector.length,4096),java.nio.charset.StandardCharsets.UTF_8);
                    if(header.contains("<svg")||header.matches("(?s).*<[^<> ]+:svg[\s>].*"))try{Document xml=BookLoader.xml(vector);svg="svg".equalsIgnoreCase(xml.getDocumentElement().getLocalName());if(svg){int[] size=svgSize(xml.getDocumentElement());width=size[0];height=size[1];}}catch(Exception ignored){}
                }
                if(!svg)throw new IOException("Unsupported or oversized vector image");
            }
            Image image=new Image(file,label==null||label.trim().isEmpty()?"":label.trim(),svg,width,height,ReaderCoverIdentity.hex(digest.digest()));
            result.images.add(image);result.byKey.put(key,image);result.total+=length;keep=true;
        }catch(InterruptedIOException interrupted){throw interrupted;}
        catch(Exception failure){result.skipped++;}
        finally{if(!keep)file.delete();}
    }
    private static int[] svgSize(org.w3c.dom.Element root){
        try{String w=root.getAttribute("width").trim().replaceFirst("px$",""),h=root.getAttribute("height").trim().replaceFirst("px$","");double x=Double.parseDouble(w),y=Double.parseDouble(h);if(Double.isFinite(x)&&Double.isFinite(y)&&x>0&&y>0)return ratioSize(x,y);}catch(Exception ignored){}
        try{String[] box=root.getAttribute("viewBox").trim().split("[\\s,]+");if(box.length==4){double x=Double.parseDouble(box[2]),y=Double.parseDouble(box[3]);if(Double.isFinite(x)&&Double.isFinite(y)&&x>0&&y>0)return ratioSize(x,y);}}catch(Exception ignored){}
        return new int[]{4,3};
    }
    private static int[] ratioSize(double w,double h){double scale=10000d/Math.max(w,h);return new int[]{Math.max(1,(int)Math.round(w*scale)),Math.max(1,(int)Math.round(h*scale))};}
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
        String coverId="";NodeList metas=packageDoc.getElementsByTagNameNS("*","meta");
        for(int i=0;i<metas.getLength();i++){org.w3c.dom.Element m=(org.w3c.dom.Element)metas.item(i);if("cover".equalsIgnoreCase(m.getAttribute("name")))coverId=m.getAttribute("content");}
        for(int i=0;i<items.getLength();i++){org.w3c.dom.Element item=(org.w3c.dom.Element)items.item(i);if(Arrays.asList(item.getAttribute("properties").split("\\s+")).contains("cover-image")||(!coverId.isEmpty()&&coverId.equals(item.getAttribute("id")))){String resolved=relative(base,item.getAttribute("href"));if(resolved!=null)result.coverResource=resolved;break;}}
        for(int i=0;i<spine.getLength();i++){
            interrupted();String id=((org.w3c.dom.Element)spine.item(i)).getAttribute("idref"),href=hrefs.get(id);if(href==null)continue;
            String path=relative(base,href);if(path==null||zip.getEntry(path)==null){result.skipped++;continue;}
            String type=types.get(id);if(type!=null&&type.startsWith("image/")){fromZip(zip,result,base,href,"");continue;}
            if(type!=null&&type.contains("ncx"))continue;
            try{Element body=BookLoader.readingBody(BookLoader.decode(zipBytes(zip,path,MAX_XML)));
                if(i==0&&Arrays.asList(body.attr("epub:type").split("\\s+")).contains("cover")&&body.text().trim().isEmpty()){
                    ArrayList<String> refs=new ArrayList<>();html(body,(raw,label)->refs.add(raw));
                    if(refs.size()==1){String resource=referenceKey(BookLoader.base(path),refs.get(0));if(resource!=null)result.coverPageResource=resource;}
                }
                html(body,(raw,label)->fromZip(zip,result,BookLoader.base(path),raw,label));}
            catch(InterruptedIOException interrupted){throw interrupted;}catch(Exception unreadable){result.skipped++;}
        }
    }
    private static String referenceKey(String base,String raw){
        if(raw.startsWith("data:")){int comma=raw.indexOf(',');return comma<0?null:"data:"+TranslationProtocol.hash(raw.substring(comma+1));}
        return relative(base,raw);
    }
    private static void trace(Result result,String expected,String actual,List<BookLoader.ImageRef> refs,boolean fb2)throws IOException{
        interrupted();if(!expected.equals(actual))return;result.anchored=true;
        for(BookLoader.ImageRef ref:refs){interrupted();String raw=ref.raw;
            if(ref.vector)raw="data:image/svg+xml;base64,"+Base64.encodeToString(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8),Base64.NO_WRAP);
            result.place(Math.min(expected.length(),ref.offset),fb2?raw:referenceKey(ref.base,raw));}
    }
    private static void traceEpub(ZipFile zip,Result result,String expected)throws IOException{
        if(result.images.isEmpty())return;
        // Re-run the exact text renderer on bounded XML entries, never unzip the whole EPUB to memory.
        Map<String,byte[]> files=new AbstractMap<String,byte[]>(){
            @Override public Set<Entry<String,byte[]>> entrySet(){throw new UnsupportedOperationException();}
            @Override public Set<String> keySet(){Set<String> keys=new LinkedHashSet<>();Enumeration<? extends ZipEntry> e=zip.entries();while(e.hasMoreElements()){ZipEntry item=e.nextElement();String name=item.getName();if(!item.isDirectory()&&!name.startsWith("/")&&!name.contains(".."))keys.add(name);}return keys;}
            @Override public boolean containsKey(Object key){return key instanceof String&&zip.getEntry((String)key)!=null;}
            @Override public byte[] get(Object key){if(!(key instanceof String)||((String)key).startsWith("/")||((String)key).contains(".."))return null;try{return zipBytes(zip,(String)key,MAX_XML);}catch(IOException e){return null;}}
        };
        try{ArrayList<BookLoader.ImageRef> refs=new ArrayList<>();BookLoader.Book book=BookLoader.epub(files,"",refs);trace(result,expected,book.text,refs,false);}
        catch(InterruptedIOException interrupted){throw interrupted;}catch(Exception ignored){/* Gallery remains usable if positions could not be verified. */}
    }
    private static Map<Integer,Integer> officeOffsets(Result result,String expected,byte[] content,boolean docx)throws IOException{
        if(expected==null)return Collections.emptyMap();
        try{TextDocumentReader.Result parsed=TextDocumentReader.officeImagePositions(content,docx);if(expected.equals(parsed.text)){result.anchored=true;return parsed.imageOffsets;}}catch(Exception ignored){}
        interrupted();return Collections.emptyMap();
    }
    private static void placeOffice(Result result,Map<Integer,Integer> offsets,int ordinal,String key,String expected){Integer offset=offsets.get(ordinal);if(offset!=null&&expected!=null)result.place(Math.min(offset,expected.length()),key);}
    private static void fb2(Document doc,Result result)throws Exception{
        Map<String,org.w3c.dom.Element> binaries=new HashMap<>();NodeList nodes=doc.getElementsByTagNameNS("*","binary");
        NodeList coverPages=doc.getElementsByTagNameNS("*","coverpage");if(coverPages.getLength()>0){NodeList covers=((org.w3c.dom.Element)coverPages.item(0)).getElementsByTagNameNS("*","image");if(covers.getLength()>0){org.w3c.dom.Element cover=(org.w3c.dom.Element)covers.item(0);result.coverResource=cover.getAttributeNS("http://www.w3.org/1999/xlink","href");if(result.coverResource.isEmpty())result.coverResource=cover.getAttribute("href");}}
        for(int i=0;i<nodes.getLength();i++){org.w3c.dom.Element e=(org.w3c.dom.Element)nodes.item(i);binaries.put(e.getAttribute("id"),e);}
        NodeList bodies=doc.getElementsByTagNameNS("*","body");for(int b=0;b<bodies.getLength();b++){
            NodeList images=((org.w3c.dom.Element)bodies.item(b)).getElementsByTagNameNS("*","image");
            for(int i=0;i<images.getLength();i++){interrupted();org.w3c.dom.Element e=(org.w3c.dom.Element)images.item(i);String href=e.getAttributeNS("http://www.w3.org/1999/xlink","href");if(href.isEmpty())href=e.getAttribute("href");
                if(!href.startsWith("#")){result.skipped++;continue;}org.w3c.dom.Element binary=binaries.get(href.substring(1));if(binary==null){result.skipped++;continue;}
                add(result,href,e.getAttribute("alt"),()->{String encoded=binary.getTextContent();if(encoded.length()>MAX_IMAGE*2L)throw new IOException("Image too large");return new ByteArrayInputStream(Base64.decode(encoded,Base64.DEFAULT));});
            }
        }
    }
    private static void docx(ZipFile zip,Result result,String expected)throws Exception{
        if(zip.getEntry("word/_rels/document.xml.rels")==null)return;
        Document rels=BookLoader.xml(zipBytes(zip,"word/_rels/document.xml.rels",MAX_XML));Map<String,String> targets=new HashMap<>();
        NodeList links=rels.getElementsByTagNameNS("*","Relationship");for(int i=0;i<links.getLength();i++){org.w3c.dom.Element e=(org.w3c.dom.Element)links.item(i);if(!"External".equalsIgnoreCase(e.getAttribute("TargetMode"))&&e.getAttribute("Type").endsWith("/image"))targets.put(e.getAttribute("Id"),e.getAttribute("Target"));}
        byte[] content=zipBytes(zip,"word/document.xml",MAX_XML);Map<Integer,Integer> offsets=officeOffsets(result,expected,content,true);
        Document doc=BookLoader.xml(content);NodeList elements=doc.getElementsByTagName("*");int ordinal=0;
        for(int i=0;i<elements.getLength();i++){interrupted();org.w3c.dom.Element e=(org.w3c.dom.Element)elements.item(i);String tag=e.getLocalName();if(!"blip".equals(tag)&&!"imagedata".equals(tag))continue;int occurrence=ordinal++;String id=e.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships","blip".equals(tag)?"embed":"id");
            if(id.isEmpty())id=e.getAttribute("blip".equals(tag)?"r:embed":"r:id");String href=targets.get(id);if(href!=null){String base="word/";if(href.startsWith("/")&&!href.startsWith("//")){base="";href=href.substring(1);}fromZip(zip,result,base,href,"");placeOffice(result,offsets,occurrence,referenceKey(base,href),expected);}}
    }
    private static void odt(ZipFile zip,Result result,String expected)throws Exception{
        byte[] content=zipBytes(zip,"content.xml",MAX_XML);Map<Integer,Integer> offsets=officeOffsets(result,expected,content,false);
        Document doc=BookLoader.xml(content);NodeList images=doc.getElementsByTagNameNS("urn:oasis:names:tc:opendocument:xmlns:drawing:1.0","image");
        for(int i=0;i<images.getLength();i++){interrupted();org.w3c.dom.Element e=(org.w3c.dom.Element)images.item(i);String href=e.getAttributeNS("http://www.w3.org/1999/xlink","href");
            if(!href.isEmpty()){fromZip(zip,result,"",href,"");placeOffice(result,offsets,i,referenceKey("",href),expected);}else{NodeList embedded=e.getElementsByTagNameNS("*","binary-data");if(embedded.getLength()>0){String encoded=embedded.item(0).getTextContent();if(encoded.length()>MAX_IMAGE*2L){result.skipped++;continue;}String key="odt:"+TranslationProtocol.hash(encoded);add(result,key,"",()->new ByteArrayInputStream(Base64.decode(encoded,Base64.DEFAULT)));placeOffice(result,offsets,i,key,expected);}}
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
