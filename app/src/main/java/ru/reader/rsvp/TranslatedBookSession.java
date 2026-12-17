package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;
import org.json.*;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;

/** A translated companion is a normal local HTML book. It has its own word
 * indexes, annotations, Edge cache and audio job. Original files are immutable.
 * Paragraph ranges map the original and translation approximately, not word-to-word.
 */
final class TranslatedBookSession {
    interface Progress{void update(int completed,int total);}
    static final class Result {final String uri;final int word;Result(String uri,int word){this.uri=uri;this.word=word;}}
    static File root(Context c){return new File(c.getFilesDir(),"TranslatedBooksV1");}
    static File meta(Context c,String uri){try{Uri u=Uri.parse(uri);if(!"file".equals(u.getScheme())||u.getPath()==null)return null;File file=new File(u.getPath()).getCanonicalFile();File parent=file.getParentFile();if(parent==null||!file.getName().equals("book.html")||!parent.getParentFile().equals(root(c).getCanonicalFile()))return null;File map=new File(parent,"mapping.json");return map.isFile()?map:null;}catch(Exception e){return null;}}
    static boolean isTranslation(Context c,String uri){return meta(c,uri)!=null;}
    static JSONObject read(File f)throws Exception{if(f==null||!f.isFile()||f.length()>64L*1024*1024)throw new IOException("Нет карты перевода");try(FileInputStream in=new FileInputStream(f)){return new JSONObject(new String(BookLoader.readAll(in),StandardCharsets.UTF_8));}}
    static void write(File file,String value)throws Exception{File temp=File.createTempFile("book-",".pending",file.getParentFile());try{try(FileOutputStream out=new FileOutputStream(temp)){out.write(value.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}if(!temp.renameTo(file))throw new IOException("Не удалось записать перевод");}finally{temp.delete();}}
    static int map(JSONArray rows,int pos,boolean reverse)throws Exception{if(rows.length()==0)return 0;int from=reverse?2:0,to=reverse?0:2;for(int i=0;i<rows.length();i++){JSONArray r=rows.getJSONArray(i);if(pos<=r.getInt(from+1)||i==rows.length()-1)return TranslationProtocol.proportional(pos,r.getInt(from),r.getInt(from+1),r.getInt(to),r.getInt(to+1));}return 0;}
    static Result original(Context c,String translatedUri,int translatedChar)throws Exception{JSONObject m=read(meta(c,translatedUri));String source=m.getString("source");UnifiedBookSession s=UnifiedBookSession.open(c,Uri.parse(source));m=read(meta(c,translatedUri));if(!TranslationProtocol.hash(s.book.text).equals(m.getString("sourceHash")))throw new IOException("Оригинал изменился. Откройте его из библиотеки.");int character=map(m.getJSONArray("ranges"),translatedChar,true);return new Result(source,s.words.atCharacter(character));}
    private static String normalize(String value){StringBuilder result=new StringBuilder();boolean space=false;for(int i=0;i<value.length();i++){char ch=value.charAt(i);if(Character.isWhitespace(ch)||ch=='\u00a0'){space=result.length()>0;}else{if(space)result.append(' ');result.append(ch);space=false;}}return result.toString().trim();}
    interface Blocks { void update(int from,int to,String value); }
    static Result build(Context c,UnifiedBookSession book,int character,boolean chapterOnly,TranslationSettings settings,BooleanSupplier cancelled,Progress progress)throws Exception{
        return build(c,book,character,chapterOnly,settings,cancelled,progress,null);
    }
    static synchronized Result build(Context c,UnifiedBookSession book,int character,boolean chapterOnly,TranslationSettings settings,BooleanSupplier cancelled,Progress progress,Blocks events)throws Exception{
        final String text=book.book.text;int start=0,end=text.length();BookChapterIndex.Chapter selected=book.book.chapters.atChar(character);if(chapterOnly&&selected!=null){start=selected.startChar;end=selected.endChar;}
        String hash=book.contentHash();String identity=TranslationProtocol.key(settings.provider,settings.source,settings.target,settings.glossary,book.uri+"|"+hash+"|"+start+"|"+end);File dir=new File(root(c),identity);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Не удалось создать каталог перевода");File out=new File(dir,"book.html"),mapping=new File(dir,"mapping.json");
        TranslationHttpClient.check(cancelled);
        if(out.isFile()&&mapping.isFile()){
            JSONObject previous=read(mapping);BookLoader.Book loaded=BookLoader.load(c,Uri.fromFile(out));JSONArray r=previous.getJSONArray("ranges");
            if(events!=null)for(int i=0;i<r.length();i++){TranslationHttpClient.check(cancelled);JSONArray row=r.getJSONArray(i);events.update(row.getInt(0),row.getInt(1),loaded.text.substring(row.getInt(2),row.getInt(3)));}
            progress.update(r.length(),r.length());
            if(loaded.chapters.size()==(chapterOnly?1:Math.max(1,book.book.chapters.size()))){
                if(!chapterOnly&&previous.optInt("start",-1)==0&&previous.optInt("end",-1)==text.length()){
                    if(!previous.optBoolean("unified")){
                        previous.put("unified",true).put("chapterCount",loaded.chapters.size());
                        write(mapping,previous.toString());
                    }
                    TranslationLinks.publishUnified(c,Uri.fromFile(out).toString(),previous,loaded);
                }
                return new Result(Uri.fromFile(out).toString(),ReadingWordMap.parse(loaded.text).atCharacter(map(r,character,false)));
            }
            // Legacy unstructured HTML is rebuilt using cached translated blocks.

        }
        List<TranslationBlockPlan.Block> blocks=TranslationBlockPlan.blocks(text,book.book.chapters,start,end);int total=blocks.size(),done=0;
        if(total==0)throw new IOException("Нет текста для перевода");String[] translated=new String[total];
        // Start at the current passage rather than scanning a whole novel before the first request.
        for(int i:TranslationBlockPlan.order(blocks,character,book.book.chapters)){
            TranslationHttpClient.check(cancelled);if(translated[i]!=null)continue;TranslationBlockPlan.Block b=blocks.get(i);
            String cached=TranslationManager.cached(c,settings,b.text);String result=normalize(cached!=null?cached:TranslationManager.translate(c,settings,b.text,true,cancelled,events==null?null:partial->events.update(b.start,b.end,normalize(partial))));if(result.isEmpty())throw new IOException("Пустой перевод абзаца");translated[i]=result;if(events!=null)events.update(b.start,b.end,result);progress.update(++done,total);
        }
        String name=book.book.title+" — "+settings.label()+" ("+settings.target+")"+(chapterOnly&&selected!=null?" · "+selected.title:"");
        Document doc=Document.createShell("");doc.title(name);doc.head().appendElement("meta").attr("name","author").attr("content",book.book.author==null?"":book.book.author);doc.head().appendElement("meta").attr("name","prochitalka-web").attr("content","translation");
        JSONArray ranges=new JSONArray(),labels=new JSONArray();StringBuilder expected=new StringBuilder();
        Element section=book.book.chapters.size()==0?
            doc.body().appendElement("section").addClass("ranobe-chapter")
                .attr("data-chapter-title",name).attr("data-chapter-key","translated-0"):null;
        BookChapterIndex.Chapter last=null;
        for(int i=0;i<total;i++){
            TranslationHttpClient.check(cancelled);TranslationBlockPlan.Block b=blocks.get(i);BookChapterIndex.Chapter current=book.book.chapters.atChar(b.start);
            if(current!=null&&(section==null||current!=last)){String translatedTitle=TranslationManager.translate(c,settings,current.title,true,cancelled);section=doc.body().appendElement("section").addClass("ranobe-chapter").attr("data-chapter-title",translatedTitle);last=current;labels.put(new JSONArray().put(current.startChar).put(current.title).put(translatedTitle).put(TranslationLinks.snippet(translated[i],0)));}
            else if(section==null&&book.book.chapters.size()>0)section=doc.body().appendElement("section").addClass("ranobe-chapter").attr("data-chapter-title",name);
            if(expected.length()>0)expected.append("\n\n");int ta=expected.length();expected.append(translated[i]);int tb=expected.length();
            (section==null?doc.body():section).appendElement("p").text(translated[i]);ranges.put(new JSONArray().put(b.start).put(b.end).put(ta).put(tb));
        }
        doc.outputSettings().prettyPrint(false);String markup=doc.outerHtml();BookLoader.Book loaded=BookLoader.htmlBook(markup,name);
        int expectedChapters=chapterOnly?1:Math.max(1,book.book.chapters.size());
        if(loaded.chapters.size()!=expectedChapters)
            throw new IOException("Неверное оглавление перевода: "+loaded.chapters.size()+" / "+expectedChapters);
        if(!loaded.text.equals(expected.toString()))throw new IOException("Структура перевода не совпала с индексом; исходник не изменён");
        TranslationHttpClient.check(cancelled);JSONObject metadata=new JSONObject().put("source",book.uri).put("sourceHash",hash).put("sourceTitle",book.book.title).put("sourceAuthor",book.book.author==null?"":book.book.author).put("provider",settings.provider).put("sourceLanguage",settings.source).put("target",settings.target).put("glossaryHash",TranslationProtocol.hash(settings.glossary)).put("start",start).put("end",end).put("title",name).put("unified",!chapterOnly).put("chapterCount",loaded.chapters.size()).put("labels",labels).put("ranges",ranges);
        write(out,markup);write(mapping,metadata.toString());CoverLoader.persistForTranslation(c,book.uri);TranslationLinks.markAvailable(c,book.uri);String uri=Uri.fromFile(out).toString();BookTitleStore.renameText(c,uri,name);
        if(!chapterOnly)TranslationLinks.publishUnified(c,uri,metadata,loaded);
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("TRANSLATION",
            "TRANSLATION_BOOK_BUILD_COMPLETE chapters="+loaded.chapters.size()+" blocks="+ranges.length());
        return new Result(uri,ReadingWordMap.parse(loaded.text).atCharacter(map(ranges,character,false)));
    }
}
