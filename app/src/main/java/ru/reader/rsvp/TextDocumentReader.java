package ru.reader.rsvp;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Bounded, streaming text import. No macros, external links, extraction to disk or OCR. */
final class TextDocumentReader {
    static final long MAX_TXT=100L*1024*1024, MAX_XML=64L*1024*1024, MAX_ZIP=512L*1024*1024;
    static final int MAX_TEXT=50_000_000;
    static final class Result {
        String title="",author="",text="";
        final ArrayList<BookChapterIndex.Chapter> headings=new ArrayList<>();
        final Map<Integer,Integer> imageOffsets=new HashMap<>();
    }
    private static void interrupted() throws IOException {if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Импорт отменён");}
    private static final class Limited extends FilterInputStream {
        long left;Limited(InputStream in,long size){super(in);left=size;}
        void take(int n)throws IOException{interrupted();if(n>0&&(left-=n)<0)throw new IOException("Превышен допустимый размер документа");}
        @Override public int read()throws IOException{int n=super.read();take(n<0?0:1);return n;}
        @Override public int read(byte[] b,int off,int len)throws IOException{int n=super.read(b,off,len);take(n);return n;}
        @Override public void close(){} // caller owns the archive/stream
    }
    static Result txt(InputStream in,String fallback,String forced) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[32768];int n;
        Limited limited=new Limited(in,MAX_TXT);while((n=limited.read(buffer))!=-1)out.write(buffer,0,n);
        byte[] b=out.toByteArray();int skip=0;String charset=forced==null?"":forced;
        if(b.length>=3&&(b[0]&255)==239&&(b[1]&255)==187&&(b[2]&255)==191){skip=3;if(charset.isEmpty())charset="UTF-8";}
        else if(b.length>=2&&(b[0]&255)==255&&(b[1]&255)==254){skip=2;if(charset.isEmpty())charset="UTF-16LE";}
        else if(b.length>=2&&(b[0]&255)==254&&(b[1]&255)==255){skip=2;if(charset.isEmpty())charset="UTF-16BE";}
        if(charset.isEmpty()){
            int even=0,odd=0,limit=Math.min(4096,b.length);for(int i=0;i<limit;i++)if(b[i]==0||b[i]==4){if(i%2==0)even++;else odd++;}
            if(limit>=4&&odd>limit/5&&even<odd/4)charset="UTF-16LE";
            else if(limit>=4&&even>limit/5&&odd<even/4)charset="UTF-16BE";
        }
        String text;
        if(charset.isEmpty()){
            try{text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b,skip,b.length-skip)).toString();}
            catch(CharacterCodingException e){String best="windows-1251";double score=Double.NEGATIVE_INFINITY;for(String c:new String[]{"windows-1251","windows-1252","KOI8-R","IBM866","UTF-16LE","UTF-16BE"}){String s=new String(b,0,Math.min(b.length,32768),Charset.forName(c));double value=languageScore(s);if(value>score){best=c;score=value;}}text=new String(b,Charset.forName(best));}
        }else try{text=new String(b,skip,b.length-skip,Charset.forName(charset));}catch(Exception e){throw new IOException("Неподдерживаемая кодировка",e);}
        Result r=new Result();r.title=fallback;r.text=text.replace("\r\n","\n").replace('\r','\n');
        if(r.text.length()>MAX_TEXT)throw new IOException("Слишком много текста для единого индекса чтения");
        if(r.text.trim().isEmpty())throw new IOException("В файле нет текста");return r;
    }
    private static double languageScore(String s){double score=0;String lower=s.toLowerCase(Locale.ROOT);String common="оеаинтсрвлкмдпуяызьбгчйхжшюцщэфъё";for(int i=0;i<s.length();i++){char c=s.charAt(i),l=lower.charAt(i);if(c=='\ufffd'||c==0||Character.isISOControl(c)&&c!='\n'&&c!='\r'&&c!='\t')score-=15;else if(l>='а'&&l<='я'||l=='ё')score+=1.3+(common.indexOf(l)<12?.6:0);else if(c<128)score+=1;else if(Character.isLetter(c))score+=.2;else if(c>='\u2500'&&c<='\u259f')score-=4;else score-=.3;if(i>0&&Character.isUpperCase(c)&&Character.isLowerCase(s.charAt(i-1)))score-=2;}
        for(String word:new String[]{" и "," в "," не "," на "," что "," это "," ст","но","то","ен","ов","ни","пр"," the "," and "," of "}){int at=0;while((at=lower.indexOf(word,at))>=0){score+=4;at+=word.length();}}return score/Math.max(1,s.length());}
    private static final String W="http://schemas.openxmlformats.org/wordprocessingml/2006/main", WS="http://purl.oclc.org/ooxml/wordprocessingml/main", O="urn:oasis:names:tc:opendocument:xmlns:text:1.0", OFFICE="urn:oasis:names:tc:opendocument:xmlns:office:1.0", DC="http://purl.org/dc/elements/1.1/";
    private static boolean word(String ns){return W.equals(ns)||WS.equals(ns);}
    private static String attr(Attributes a,String ns,String name){String s=a.getValue(ns,name);return s==null?"":s;}
    private static int number(String s,int fallback){try{return Integer.parseInt(s);}catch(Exception e){return fallback;}}
    private static final class Content extends DefaultHandler {
        final boolean docx;final Result result;final Map<String,Integer> styles;final StringBuilder out=new StringBuilder();
        int paragraph=-1,heading=-1,depth=0,body=-1,skip=-1,wordText=0,listDepth=0,styleDepth=-1;String styleId="",styleName="";int styleLevel=-1;
        int imageOrdinal, drawingDepth=-1;
        boolean list=false;String meta="";StringBuilder metadata=new StringBuilder();final boolean metaOnly,styleOnly;boolean hasBody;
        Content(boolean docx,Result r,Map<String,Integer> styles,boolean meta,boolean style){this.docx=docx;result=r;this.styles=styles;metaOnly=meta;styleOnly=style;}
        void append(String s)throws SAXException{if((long)out.length()+s.length()>MAX_TEXT)throw new SAXException("Документ слишком большой");out.append(s);}
        void newline()throws SAXException{if(out.length()>0&&out.charAt(out.length()-1)!='\n')append("\n");}
        void begin(int level)throws SAXException{newline();paragraph=out.length();heading=level;list=false;}
        void finish()throws SAXException{if(paragraph<0)return;String label=out.substring(paragraph).trim();if(heading>=0&&!label.isEmpty())result.headings.add(new BookChapterIndex.Chapter(label,paragraph,0,heading));newline();append("\n");paragraph=-1;heading=-1;}
        @Override public void startElement(String ns,String local,String q,Attributes a)throws SAXException{
            if(++depth>256)throw new SAXException("Слишком глубокий XML");if(Thread.currentThread().isInterrupted())throw new SAXException("Импорт отменён");
            if(metaOnly){if(DC.equals(ns)&&(local.equals("title")||local.equals("creator"))){meta=local;metadata.setLength(0);}return;}
            if(styleOnly){if(word(ns)&&local.equals("style")){styleDepth=depth;styleId=attr(a,ns,"styleId");styleName="";styleLevel=-1;}else if(styleDepth>0&&word(ns)){if(local.equals("name"))styleName=attr(a,ns,"val");if(local.equals("outlineLvl"))styleLevel=number(attr(a,ns,"val"),-1);}return;}
            // The same element ordinal used by the resource scanner, including excluded nodes.
            boolean picture=docx?(local.equals("blip")||local.equals("imagedata")):
                local.equals("image")&&ns.equals("urn:oasis:names:tc:opendocument:xmlns:drawing:1.0");
            if(picture){int ordinal=imageOrdinal++;if(body>=0&&(skip<0||drawingDepth==skip)&&result.imageOffsets.size()<10000)result.imageOffsets.put(ordinal,out.length());}
            if(skip>=0)return;
            if(docx&&word(ns)){
                if(local.equals("body")){body=depth;hasBody=true;return;}if(body<0)return;
                if(local.equals("del")||local.equals("instrText")||local.equals("drawing")||local.equals("pict")||local.equals("txbxContent")){skip=depth;if(local.equals("drawing")||local.equals("pict"))drawingDepth=depth;return;}
                if(local.equals("p")){if(paragraph>=0)finish();begin(-1);}else if(local.equals("pStyle")){String id=attr(a,ns,"val");heading=styles.containsKey(id)?styles.get(id):headingLevel(id);}
                else if(local.equals("outlineLvl"))heading=number(attr(a,ns,"val"),-1);
                else if(local.equals("numPr")){list=true;}
                else if(local.equals("t")){wordText++;}
                else if(local.equals("tab"))append("\t");else if(local.equals("br")||local.equals("cr"))append("\n");
            }else if(!docx){
                if(OFFICE.equals(ns)&&local.equals("text")){body=depth;hasBody=true;return;}if(body<0)return;
                if(O.equals(ns)){
                    if(local.equals("table-of-content")||local.equals("tracked-changes")||local.equals("note-citation")){skip=depth;return;}
                    if(local.equals("list-item"))listDepth++;
                    if(local.equals("p")||local.equals("h")){if(paragraph>=0)finish();begin(local.equals("h")?Math.max(0,number(attr(a,O,"outline-level"),1)-1):-1);if(listDepth>0&&heading<0)append("• ");}
                    else if(local.equals("s")){int count=Math.min(1000,Math.max(1,number(attr(a,O,"c"),1)));for(int i=0;i<count;i++)append(" ");}
                    else if(local.equals("tab"))append("\t");else if(local.equals("line-break"))append("\n");
                }
            }
        }
        @Override public void characters(char[] ch,int start,int length)throws SAXException{
            if(metaOnly){if(!meta.isEmpty()&&metadata.length()<8192)metadata.append(ch,start,Math.min(length,8192-metadata.length()));return;}
            if(!styleOnly&&body>=0&&skip<0&&paragraph>=0&&(!docx||wordText>0)){if(docx&&list&&out.length()==paragraph)append("• ");append(new String(ch,start,length));}
        }
        @Override public void endElement(String ns,String local,String q)throws SAXException{
            try{
                if(metaOnly){if(DC.equals(ns)&&local.equals(meta)){if(meta.equals("title"))result.title=metadata.toString().trim();else if(meta.equals("creator"))result.author=metadata.toString().trim();meta="";}return;}
                if(styleOnly){if(depth==styleDepth){int v=styleLevel>=0?styleLevel:headingLevel(styleName.isEmpty()?styleId:styleName);if(v>=0&&!styleId.isEmpty())styles.put(styleId,v);styleDepth=-1;}return;}
                if(skip>=0){if(skip==depth){skip=-1;drawingDepth=-1;}return;}
                if(docx&&word(ns)){if(local.equals("t"))wordText=Math.max(0,wordText-1);if(local.equals("p"))finish();}
                if(!docx&&O.equals(ns)){if(local.equals("p")||local.equals("h"))finish();if(local.equals("list-item"))listDepth=Math.max(0,listDepth-1);}
                if(body==depth)body=-1;
            }finally{depth--;}
        }
        @Override public void endDocument()throws SAXException{if(!metaOnly&&!styleOnly){finish();result.text=out.toString();while(result.text.endsWith("\n"))result.text=result.text.substring(0,result.text.length()-1);}}
    }
    private static int headingLevel(String id){String s=id.toLowerCase(Locale.ROOT).replaceAll("[ _-]","");if(s.equals("title")||s.equals("заголовок"))return 0;if(s.matches("(heading|заголовок)[1-9]"))return s.charAt(s.length()-1)-'1';return -1;}
    private static void parse(InputStream in,Content handler)throws Exception{
        SAXParserFactory f=SAXParserFactory.newInstance();f.setNamespaceAware(true);f.setValidating(false);
        XMLReader reader=f.newSAXParser().getXMLReader();
        // Fail closed on DTDs/entities. Android's SAX implementation supports the lexical handler.
        try{reader.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);}catch(SAXException ignored){}
        for(String feature:new String[]{"http://xml.org/sax/features/external-general-entities","http://xml.org/sax/features/external-parameter-entities","http://apache.org/xml/features/nonvalidating/load-external-dtd"})try{reader.setFeature(feature,false);}catch(SAXException ignored){}
        reader.setProperty("http://xml.org/sax/properties/lexical-handler",new org.xml.sax.ext.DefaultHandler2(){@Override public void startDTD(String n,String p,String s)throws SAXException{throw new SAXException("DTD запрещён");}});
        reader.setEntityResolver((p,s)->{throw new SAXException("Внешние XML-сущности запрещены");});reader.setContentHandler(handler);reader.setErrorHandler(handler);reader.parse(new InputSource(in));
    }
    static Result officeImagePositions(byte[] content,boolean docx)throws Exception{
        Result result=new Result();parse(new ByteArrayInputStream(content),new Content(docx,result,new HashMap<>(),false,false));return result;
    }
    static Result office(InputStream input,String fallback,boolean docx)throws Exception{
        Result result=new Result();Map<String,Integer> styles=new HashMap<>();byte[] content=null,metadata=null,style=null;long total=0;int count=0;
        try(ZipInputStream zip=new ZipInputStream(input)){ZipEntry e;byte[] b=new byte[32768];Set<String> seen=new HashSet<>();
            while((e=zip.getNextEntry())!=null){interrupted();String name=e.getName();if(++count>10000||!seen.add(name)||name.startsWith("/")||name.contains("\\")||Arrays.asList(name.split("/")).contains(".."))throw new IOException("Недопустимая структура ZIP");
                boolean main=name.equals(docx?"word/document.xml":"content.xml"), meta=name.equals(docx?"docProps/core.xml":"meta.xml"), st=docx&&name.equals("word/styles.xml");
                ByteArrayOutputStream selected=(main||meta||st)?new ByteArrayOutputStream():null;long size=0;int n;while((n=zip.read(b))!=-1){interrupted();size+=n;total+=n;if(total>MAX_ZIP||selected!=null&&size>MAX_XML)throw new IOException("Архив слишком большой");if(selected!=null)selected.write(b,0,n);}
                if(main)content=selected.toByteArray();else if(meta)metadata=selected.toByteArray();else if(st)style=selected.toByteArray();zip.closeEntry();
            }
        }
        if(content==null)throw new IOException("Нет основного XML документа или документ защищён");
        if(style!=null)parse(new ByteArrayInputStream(style),new Content(docx,result,styles,false,true));
        if(metadata!=null)parse(new ByteArrayInputStream(metadata),new Content(docx,result,styles,true,false));
        Content handler=new Content(docx,result,styles,false,false);parse(new ByteArrayInputStream(content),handler);
        if(!handler.hasBody||result.text.trim().isEmpty())throw new IOException("В документе нет доступного текста");if(result.title.isEmpty())result.title=fallback;return result;
    }
}
