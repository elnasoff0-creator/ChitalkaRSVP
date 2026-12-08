package ru.reader.rsvp;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import android.net.Uri;
import android.content.Context;

/** Exercises actual index code on generated book archives. Android image bounds use ImageIO in this harness. */
public class TestReaderImages225 {
    static int checks;
    static void eq(Object actual,Object expected){checks++;if(!Objects.equals(actual,expected))throw new AssertionError("Expected "+expected+", got "+actual);}
    static byte[] bytes(String value){return value.getBytes(java.nio.charset.StandardCharsets.UTF_8);}
    static byte[] png(int w,int h)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB),"png",out);return out.toByteArray();}
    static void zip(File file,Map<String,byte[]> entries)throws Exception{try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(file))){for(Map.Entry<String,byte[]> e:entries.entrySet()){z.putNextEntry(new ZipEntry(e.getKey()));z.write(e.getValue());z.closeEntry();}}}
    static void count(Context c,File book,int images,int skipped)throws Exception{try(ReaderBookImages.Result r=ReaderBookImages.scan(c,Uri.fromFile(book))){eq(r.images.size(),images);eq(r.skipped,skipped);for(ReaderBookImages.Image image:r.images){eq(image.file.isFile(),true);eq(image.file.length()>0,true);}}}
    static void paths(){eq(ReaderImagePaths.relative("OPS/chapter/","../pics/a%20b.png?x=3#id"),"OPS/pics/a b.png");eq(ReaderImagePaths.relative("","assets/a.png"),"assets/a.png");eq(ReaderImagePaths.relative("OPS/","%D1%84.png"),"OPS/\u0444.png");for(String x:new String[]{"../escape.png","%2e%2e/out.png","/etc/passwd","%2Fetc/passwd","https://site/a.png","//site/a.png","file:a.png","content://path","a\\b.png","%00.png","","#ref"})eq(ReaderImagePaths.relative("",x),null);}
    public static void main(String[] args)throws Exception{
        paths();Path root=Files.createTempDirectory("book-images-test");try{
            File home=root.toFile(),cache=new File(home,"cache");cache.mkdir();Context context=new Context(cache);
            byte[] png=png(13,17);String b64=java.util.Base64.getEncoder().encodeToString(png);
            File fb=new File(home,"test.fb2");Files.write(fb.toPath(),bytes("<FictionBook xmlns='http://www.gribuser.ru/xml/fictionbook/2.0' xmlns:l='http://www.w3.org/1999/xlink'><description><title-info><coverpage><image l:href='#cover'/></coverpage></title-info></description><body><section><p>Text</p><image l:href='#pic'/><image l:href='#pic'/><image l:href='#missing'/></section></body><binary id='pic' content-type='image/png'>"+b64+"</binary><binary id='cover'>"+b64+"</binary></FictionBook>"));count(context,fb,1,1);
            File docx=new File(home,"book.docx");Map<String,byte[]> entries=new LinkedHashMap<>();
            entries.put("word/document.xml",bytes("<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main' xmlns:a='http://schemas.openxmlformats.org/drawingml/2006/main' xmlns:r='http://schemas.openxmlformats.org/officeDocument/2006/relationships'><w:body><a:blip r:embed='r1'/><a:blip r:embed='r1'/><a:blip r:embed='r2'/><a:blip r:embed='r3'/></w:body></w:document>"));
            entries.put("word/_rels/document.xml.rels",bytes("<Relationships xmlns='http://schemas.openxmlformats.org/package/2006/relationships'><Relationship Id='r1' Type='http://schemas.openxmlformats.org/officeDocument/2006/relationships/image' Target='media/a.png'/><Relationship Id='r2' Type='http://schemas.openxmlformats.org/officeDocument/2006/relationships/image' Target='/word/media/b.svg'/><Relationship Id='r3' Type='http://schemas.openxmlformats.org/officeDocument/2006/relationships/image' TargetMode='External' Target='https://invalid.example/photo.png'/></Relationships>"));
            entries.put("word/media/a.png",png);entries.put("word/media/b.svg",bytes("<svg xmlns='http://www.w3.org/2000/svg' width='100' height='100'><rect width='100' height='100'/></svg>"));entries.put("word/media/unused.png",png);zip(docx,entries);count(context,docx,2,0);
            File odt=new File(home,"book.odt");entries.clear();entries.put("content.xml",bytes("<office:document-content xmlns:office='urn:oasis:names:tc:opendocument:xmlns:office:1.0' xmlns:draw='urn:oasis:names:tc:opendocument:xmlns:drawing:1.0' xmlns:xlink='http://www.w3.org/1999/xlink'><office:body><office:text><draw:image xlink:href='Pictures/a.png'/><draw:image xlink:href='Pictures/a.png'/><draw:image><office:binary-data>"+b64+"</office:binary-data></draw:image><draw:image xlink:href='Pictures/broken.png'/></office:text></office:body></office:document-content>"));entries.put("Pictures/a.png",png);entries.put("Pictures/broken.png",bytes("broken"));zip(odt,entries);count(context,odt,2,1);
            File txt=new File(home,"book.txt");Files.write(txt.toPath(),bytes("Text"));count(context,txt,0,0);
            File imageEpub=new File(home,"images.epub");entries.clear();entries.put("META-INF/container.xml",bytes("<container><rootfiles><rootfile full-path='OPS/book.opf'/></rootfiles></container>"));
            entries.put("OPS/book.opf",bytes("<package><manifest><item id='one' href='a%20b.png' media-type='image/png'/><item id='two' href='b.svg' media-type='image/svg+xml'/></manifest><spine><itemref idref='one'/><itemref idref='one'/><itemref idref='two'/></spine></package>"));
            entries.put("OPS/a b.png",png);entries.put("OPS/b.svg",bytes("<svg xmlns='http://www.w3.org/2000/svg' width='100' height='100'><rect width='100' height='100'/></svg>"));zip(imageEpub,entries);count(context,imageEpub,2,0);
            if(args.length==0){
                File html=new File(home,"book.html");File assets=new File(home,"assets");assets.mkdir();Files.write(new File(assets,"a b.png").toPath(),png);Files.write(html.toPath(),bytes("<html><body><nav><img src='hidden.png'></nav><img src='assets/a%20b.png' alt='Illustration'><img src='assets/a b.png'><img src='data:image/png;base64,"+b64+"'><img src='https://invalid.example/test.png'></body></html>"));count(context,html,2,1);
                File epub=new File(home,"book.epub");entries.clear();entries.put("META-INF/container.xml",bytes("<container><rootfiles><rootfile full-path='OPS/book.opf'/></rootfiles></container>"));
                entries.put("OPS/book.opf",bytes("<package><manifest><item id='one' href='text/a.xhtml' media-type='application/xhtml+xml'/><item id='two' href='text/b.xhtml' media-type='application/xhtml+xml'/></manifest><spine><itemref idref='one'/><itemref idref='two'/></spine></package>"));
                entries.put("OPS/text/a.xhtml",bytes("<body><p>First</p><img src='../images/a%20b.png' alt='First'><img src='../images/a b.png'><svg xmlns='http://www.w3.org/2000/svg'><image href='../images/b.png'/></svg></body>"));
                entries.put("OPS/text/b.xhtml",bytes("<body><p>Second</p><img src='../images/a b.png'><img src='../images/missing.png'><nav><img src='../images/unused.png'></nav></body>"));entries.put("OPS/images/a b.png",png);entries.put("OPS/images/b.png",png(20,30));entries.put("OPS/images/unused.png",png);zip(epub,entries);
                try(ReaderBookImages.Result r=ReaderBookImages.scan(context,Uri.fromFile(epub))){eq(r.images.size(),2);eq(r.skipped,1);eq(r.images.get(0).label,"First");}
            }
            eq(cache.list().length,0);
            System.out.println("PASS: "+checks+" image-index assertions ("+(args.length==0?"real jsoup + XML/ZIP fixtures":"XML/ZIP fixtures; HTML/EPUB not run without jsoup")+", Android bitmap bounds simulated with ImageIO)");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root)){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.delete(p);}catch(IOException ignored){}});}}
    }
}
