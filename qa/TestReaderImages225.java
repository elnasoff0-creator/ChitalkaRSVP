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
    static void verified(Context c,File book,String text,int... expectedWords)throws Exception{
        ReadingWordMap map=ReadingWordMap.parse(text);
        try(ReaderBookImages.Result r=ReaderBookImages.scan(c,Uri.fromFile(book),text)){
            eq(r.anchored,true);eq(r.placements.size(),expectedWords.length);TreeSet<Integer> forced=new TreeSet<>();
            for(int i=0;i<expectedWords.length;i++){ReaderBookImages.Placement p=r.placements.get(i);eq(p.offset>=0&&p.offset<=text.length(),true);
                int next=ReaderIllustrationLayout.wordAfter(map.starts,p.offset);eq(next,expectedWords[i]);if(next>0&&next<map.size())forced.add(map.starts[next]);eq(p.image.file.isFile(),true);eq(p.image.width>0&&p.image.height>0,true);}
            if(r.placements.size()>1&&r.images.size()==1)eq(r.placements.get(0).image==r.placements.get(1).image,true);
            BookChunkIndex chunks=new BookChunkIndex(text,map,560,forced);StringBuilder combined=new StringBuilder();
            for(int i=0;i<chunks.size();i++){BookChunkIndex.Chunk chunk=chunks.get(i);combined.append(text,chunk.startChar,chunk.endChar);}
            eq(combined.toString(),text.substring(map.starts[0]));for(int word:expectedWords)if(word>0&&word<map.size())eq(chunks.get(chunks.chunkForWord(word)).startWord,word);
        }
        try(ReaderBookImages.Result r=ReaderBookImages.scan(c,Uri.fromFile(book),text+" altered")){eq(r.placements.size(),0);eq(r.anchored,false);eq(r.images.isEmpty(),false);}
    }
    static void coverCases(Context c,File home,boolean htmlEnabled)throws Exception{
        byte[] cover=png(120,180),other=png(40,30);
        String coverHash=ReaderCoverIdentity.of(cover),otherHash=ReaderCoverIdentity.of(other);
        eq(coverHash.length(),64);eq(coverHash.equals(otherHash),false);
        eq(ReaderCoverIdentity.of(bytes("abc")),"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        eq(ReaderCoverIdentity.of(null),"");
        String start="<FictionBook xmlns='http://www.gribuser.ru/xml/fictionbook/2.0' xmlns:l='http://www.w3.org/1999/xlink'><description><title-info><coverpage><image l:href='#cover'/></coverpage></title-info></description><body><section>";
        String end="</section></body><binary id='cover'>"+java.util.Base64.getEncoder().encodeToString(cover)+"</binary><binary id='alias'>"+java.util.Base64.getEncoder().encodeToString(cover)+"</binary><binary id='pic'>"+java.util.Base64.getEncoder().encodeToString(other)+"</binary></FictionBook>";
        File fb=new File(home,"cover-duplicate.fb2");
        String markup=start+"<image l:href='#alias'/><p>Alpha</p><image l:href='#pic'/><p>Beta</p><image l:href='#alias'/>"+end;
        Files.write(fb.toPath(),bytes(markup));
        String actualCover=ReaderCoverIdentity.of(CoverLoader.fb2(bytes(markup)));eq(actualCover,coverHash);
        String text=BookLoader.fb2Book("","",BookLoader.xml(bytes(markup))).text;
        try(ReaderBookImages.Result r=ReaderBookImages.scan(c,Uri.fromFile(fb),text)){
            eq(r.anchored,true);eq(r.containsInlineCover(actualCover),true);eq(r.containsInlineCover(null),false);eq(r.containsInlineCover(""),false);eq(r.containsInlineCover("different-custom-cover"),false);
            eq(r.placements.size(),3);eq(r.images.size(),2);eq(r.placements.get(0).image.fingerprint,coverHash);eq(r.placements.get(1).image.fingerprint,otherHash);eq(r.placements.get(2).image.fingerprint,coverHash);
            eq(r.initialCover(actualCover)==r.placements.get(0),true);
            eq(r.resolveInitialCover(c,"test:cover","r1",actualCover)==r.placements.get(0),true);
            eq(r.resolveInitialCover(c,"test:cover","r1",actualCover)==r.placements.get(0),true);
            eq(r.resolveInitialCover(c,"test:negative","r1","other")==null,true);
            eq(r.resolveInitialCover(c,"test:negative","r1","other")==null,true);
            eq(r.resolveInitialCover(c,"test:negative","r2",actualCover)==r.placements.get(0),true);
        }
        try(ReaderBookImages.Result r=ReaderBookImages.scan(c,Uri.fromFile(fb),text)){
            eq(r.resolveInitialCover(c,"test:cover","r1",actualCover)==r.placements.get(0),true);
            eq(r.coverDecision!=null&&r.coverDecision.endsWith(coverHash),true);
        }
        try(ReaderBookImages.Result r=ReaderBookImages.scan(c,Uri.fromFile(fb),text+" altered")){
            eq(r.containsInlineCover(actualCover),false);eq(r.images.size(),2);eq(r.placements.size(),0);eq(r.resolveInitialCover(c,"test:cover","r1",actualCover)==null,true);
        }
        String metadataOnly=start+"<p>Alpha</p><image l:href='#pic'/><p>Beta</p>"+end;
        Files.write(fb.toPath(),bytes(metadataOnly));
        try(ReaderBookImages.Result r=ReaderBookImages.scan(c,Uri.fromFile(fb),BookLoader.fb2Book("","",BookLoader.xml(bytes(metadataOnly))).text)){
            eq(r.anchored,true);eq(r.containsInlineCover(actualCover),false);eq(r.images.size(),1);eq(r.placements.size(),1);
        }
        Map<String,byte[]> entries=new LinkedHashMap<>();File epub=new File(home,"cover-duplicate.epub");
        entries.put("META-INF/container.xml",bytes("<container><rootfiles><rootfile full-path='OPS/book.opf'/></rootfiles></container>"));
        for(String coverMetadata:new String[]{"<metadata><meta name='cover' content='art'/></metadata>","<metadata/>"}){
            String properties=coverMetadata.contains("name='cover'")?"":" properties='cover-image'";
            entries.put("OPS/book.opf",bytes("<package>"+coverMetadata+"<manifest><item id='art' href='cover.png' media-type='image/png'"+properties+"/><item id='coverpage' href='cover.xhtml' media-type='application/xhtml+xml'/><item id='chapter' href='chapter.xhtml' media-type='application/xhtml+xml'/></manifest><spine><itemref idref='coverpage'/><itemref idref='chapter'/></spine></package>"));
            entries.put("OPS/cover.png",cover);entries.put("OPS/alias.png",cover);entries.put("OPS/pic.png",other);
            entries.put("OPS/cover.xhtml",bytes("<body><img src='alias.png'/></body>"));entries.put("OPS/chapter.xhtml",bytes("<body><p>Alpha</p><img src='pic.png'/><p>Beta</p></body>"));zip(epub,entries);
            eq(ReaderCoverIdentity.of(CoverLoader.epub(Files.readAllBytes(epub.toPath()))),coverHash);
            if(htmlEnabled){
                String t=BookLoader.epub(Files.readAllBytes(epub.toPath()),"").text;
                try(ReaderBookImages.Result r=ReaderBookImages.scan(c,Uri.fromFile(epub),t)){eq(r.anchored,true);eq(r.containsInlineCover(coverHash),true);eq(r.placements.size(),2);eq(r.images.size(),2);}
            }
        }
        if(htmlEnabled){
            File html=new File(home,"cover-duplicate.html");Files.write(new File(home,"same-art.png").toPath(),cover);
            Files.write(html.toPath(),bytes("<body><img src='same-art.png'/><p>Alpha</p><img src='data:image/png;base64,"+java.util.Base64.getEncoder().encodeToString(other)+"'/></body>"));
            String t=BookLoader.htmlBook(new String(Files.readAllBytes(html.toPath()),java.nio.charset.StandardCharsets.UTF_8),"").text;
            try(ReaderBookImages.Result r=ReaderBookImages.scan(c,Uri.fromFile(html),t)){eq(r.containsInlineCover(coverHash),true);eq(r.placements.size(),2);eq(r.containsInlineCover("different"),false);}
        }
    }
    static void layout(){
        for(int w:new int[]{1,30,320,1080})for(int h:new int[]{1,48,400,1200})for(int iw:new int[]{1,13,300,30000})for(int ih:new int[]{1,17,200,40000}){
            int actual=ReaderIllustrationLayout.height(w,h,iw,ih);eq(actual>=1&&actual<=h,true);
            eq(actual,Math.max(1,Math.min(h,(int)Math.round(Math.min(w/(double)iw,h/(double)ih)*ih))));
        }
    }
    private static void whitespace227()throws Exception{
        String compact="<FictionBook><body><section><p>A</p>\n<image href='#map'/>\n<p>B</p></section></body></FictionBook>";
        java.util.ArrayList<BookLoader.ImageRef> oldRefs=new java.util.ArrayList<>();
        BookLoader.Book repaired=BookLoader.fb2Book("","",BookLoader.xml(bytes(compact)),oldRefs,"AnnB");
        eq(repaired.text,"A\n\nB");eq(repaired.legacyOffsets!=null,true);eq(repaired.legacyOffsets[3],3);eq(oldRefs.size(),1);
        String markup="<FictionBook xmlns='http://www.gribuser.ru/xml/fictionbook/2.0' xmlns:l='http://www.w3.org/1999/xlink'><body><section>\n\n<title><p>Chapter one</p></title>\n    <p>Ann and nn are real words.</p>\n\n    <empty-line/>\n\n    <image l:href='#map'/>\n\n\n    <title><p>Chapter two</p></title>\n <p>Next paragraph.</p>\n <poem><stanza><v>Verse one</v><v>Verse two</v></stanza></poem></section></body></FictionBook>";
        java.util.ArrayList<BookLoader.ImageRef> refs=new java.util.ArrayList<>();
        BookLoader.Book book=BookLoader.fb2Book("","",BookLoader.xml(bytes(markup)),refs);
        eq(book.text.contains("Ann and nn are real words."),true);eq(book.text.contains("\n\n\n"),false);eq(book.text.contains("\n "),false);eq(book.text.contains("Verse one\n\nVerse two"),true);eq(refs.size(),1);
        int after=ReaderIllustrationLayout.wordAfter(ReadingWordMap.parse(book.text).starts,refs.get(0).offset);eq(ReadingWordMap.parse(book.text).words[after],"Chapter");
        String raw="\n\n\nFirst\n\n\nSecond \n \t\nThird nn\n\n\n";
        String old=raw.replaceAll("\\n{3,}","nn").trim();ReaderTextNormalization.Result normalized=ReaderTextNormalization.fb2(raw);
        eq(normalized.text,"First\n\nSecond\n\nThird nn");int[] offsets=normalized.legacyOffsets(raw,old);eq(offsets!=null,true);
        eq(normalized.text.substring(offsets[old.indexOf("Second")],offsets[old.indexOf("Second")+6]),"Second");eq(normalized.text.substring(offsets[old.indexOf("Third")],offsets[old.indexOf("Third")+5]),"Third");eq(normalized.legacyOffsets(raw,old+" changed")==null,true);
        ReadingWordMap words=ReadingWordMap.parse(book.text);BookChunkIndex chunks=new BookChunkIndex(book.text,words,560,java.util.Collections.emptySet(),java.util.Collections.singleton(refs.get(0).offset));
        BookChunkIndex.Chunk before=chunks.get(0);eq(book.text.substring(before.startChar,before.endChar).endsWith("words."),true);eq(chunks.get(1).startWord,after);eq(chunks.chunkForCharacter(before.endChar),0);
    }
    public static void main(String[] args)throws Exception{
        whitespace227();
        paths();layout();Path root=Files.createTempDirectory("book-images-test");try{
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
            File anchoredFb=new File(home,"anchored.fb2");String xml="<FictionBook xmlns='http://www.gribuser.ru/xml/fictionbook/2.0' xmlns:l='http://www.w3.org/1999/xlink'><body><section><image l:href='#pic'/><p>Alpha</p><image l:href='#pic'/><image l:href='#missing'/><p>Beta</p><image l:href='#pic'/></section></body><binary id='pic'>"+b64+"</binary></FictionBook>";
            Files.write(anchoredFb.toPath(),bytes(xml));BookLoader.Book fbText=BookLoader.fb2Book("","",BookLoader.xml(bytes(xml)));eq(fbText.text,"Alpha\n\nBeta");verified(context,anchoredFb,fbText.text,0,1,2);
            File anchoredDoc=new File(home,"anchored.docx");entries.clear();
            String drawing="<w:drawing><a:blip r:embed='r1'/></w:drawing>";
            entries.put("word/document.xml",bytes("<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main' xmlns:a='http://schemas.openxmlformats.org/drawingml/2006/main' xmlns:r='http://schemas.openxmlformats.org/officeDocument/2006/relationships'><w:body><w:p><w:r>"+drawing+"<w:t>Alpha</w:t>"+drawing+"</w:r></w:p><w:del>"+drawing+"</w:del><w:p><w:r><w:t>Beta</w:t>"+drawing+"</w:r></w:p></w:body></w:document>"));
            entries.put("word/_rels/document.xml.rels",bytes("<Relationships xmlns='http://schemas.openxmlformats.org/package/2006/relationships'><Relationship Id='r1' Type='http://schemas.openxmlformats.org/officeDocument/2006/relationships/image' Target='media/a.png'/></Relationships>"));entries.put("word/media/a.png",png);zip(anchoredDoc,entries);
            TextDocumentReader.Result docText=TextDocumentReader.office(new FileInputStream(anchoredDoc),"",true);eq(docText.text,"Alpha\n\nBeta");verified(context,anchoredDoc,docText.text,0,1,2);
            File anchoredOdt=new File(home,"anchored.odt");entries.clear();String draw="<draw:image xlink:href='Pictures/a.png'/>";
            entries.put("content.xml",bytes("<office:document-content xmlns:office='urn:oasis:names:tc:opendocument:xmlns:office:1.0' xmlns:text='urn:oasis:names:tc:opendocument:xmlns:text:1.0' xmlns:draw='urn:oasis:names:tc:opendocument:xmlns:drawing:1.0' xmlns:xlink='http://www.w3.org/1999/xlink'><office:body><office:text><text:p>"+draw+"Alpha"+draw+"</text:p><text:table-of-content>"+draw+"</text:table-of-content><text:p>Beta"+draw+"</text:p></office:text></office:body></office:document-content>"));entries.put("Pictures/a.png",png);zip(anchoredOdt,entries);
            TextDocumentReader.Result odtText=TextDocumentReader.office(new FileInputStream(anchoredOdt),"",false);eq(odtText.text,"Alpha\n\nBeta");verified(context,anchoredOdt,odtText.text,0,1,2);
            if(args.length==0){
                File anchoredHtml=new File(home,"anchored.html");Files.write(new File(home,"illustration.png").toPath(),png);
                String html="<body><nav><img src='illustration.png'></nav><img src='illustration.png'><p>Alpha</p><img src='illustration.png'><p>Beta</p><img src='illustration.png'></body>";Files.write(anchoredHtml.toPath(),bytes(html));
                eq(BookLoader.htmlBook(html,"").text,"Alpha\n\nBeta");verified(context,anchoredHtml,BookLoader.htmlBook(html,"").text,0,1,2);
                File anchoredEpub=new File(home,"anchored.epub");entries.clear();entries.put("META-INF/container.xml",bytes("<container><rootfiles><rootfile full-path='OPS/book.opf'/></rootfiles></container>"));
                entries.put("OPS/book.opf",bytes("<package><manifest><item id='one' href='a.xhtml' media-type='application/xhtml+xml'/><item id='pic' href='picture.xhtml' media-type='application/xhtml+xml'/><item id='two' href='b.xhtml' media-type='application/xhtml+xml'/></manifest><spine><itemref idref='one'/><itemref idref='pic'/><itemref idref='two'/></spine></package>"));
                entries.put("OPS/a.xhtml",bytes("<body><img src='p.png'><p>Alpha</p><img src='p.png'></body>"));entries.put("OPS/picture.xhtml",bytes("<body><img src='p.png'></body>"));entries.put("OPS/b.xhtml",bytes("<body><p>Beta</p><img src='p.png'></body>"));entries.put("OPS/p.png",png);zip(anchoredEpub,entries);
                BookLoader.Book epubText=BookLoader.epub(Files.readAllBytes(anchoredEpub.toPath()),"");eq(epubText.text,"Alpha\n\nBeta");verified(context,anchoredEpub,epubText.text,0,1,1,2);
            }
            coverCases(context,home,args.length==0);
            String sample=System.getenv("SAMPLE_EPUB");
            if(sample!=null&&!sample.isEmpty()){
                File sampleBook=new File(sample);byte[] bookBytes=Files.readAllBytes(sampleBook.toPath());
                try(java.util.zip.ZipFile archive=new java.util.zip.ZipFile(sampleBook)){
                    byte[] metadataCover=CoverLoader.epub(bookBytes);
                    try(java.io.InputStream in=archive.getInputStream(archive.getEntry("OEBPS/cover.jpg"))){eq(java.util.Arrays.equals(metadataCover,in.readAllBytes()),true);}
                    if(args.length==0){String sampleText=BookLoader.epub(bookBytes,"").text;try(ReaderBookImages.Result r=ReaderBookImages.scan(context,Uri.fromFile(sampleBook),sampleText)){eq(r.anchored,true);eq(r.initialCover(ReaderCoverIdentity.of(metadataCover))==r.placements.get(0),true);}}
                }
                System.out.println("PASS: user sample EPUB cover resource extraction (full text trace only with jsoup)");
            }
            eq(cache.list().length,0);
            System.out.println("PASS: "+checks+" image-index assertions ("+(args.length==0?"real jsoup + XML/ZIP fixtures":"XML/ZIP fixtures; HTML/EPUB not run without jsoup")+", Android bitmap bounds simulated with ImageIO)");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root)){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.delete(p);}catch(IOException ignored){}});}}
    }
}
