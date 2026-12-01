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
    private static File root(Context c){return new File(c.getFilesDir(),"TranslatedBooksV1");}
    private static File meta(Context c,String uri){try{Uri u=Uri.parse(uri);if(!"file".equals(u.getScheme())||u.getPath()==null)return null;File file=new File(u.getPath()).getCanonicalFile();File parent=file.getParentFile();if(parent==null||!file.getName().equals("book.html")||!parent.getParentFile().equals(root(c).getCanonicalFile()))return null;File map=new File(parent,"mapping.json");return map.isFile()?map:null;}catch(Exception e){return null;}}
    static boolean isTranslation(Context c,String uri){return meta(c,uri)!=null;}
    private static JSONObject read(File f)throws Exception{if(f==null||!f.isFile()||f.length()>64L*1024*1024)throw new IOException("Нет карты перевода");try(FileInputStream in=new FileInputStream(f)){return new JSONObject(new String(BookLoader.readAll(in),StandardCharsets.UTF_8));}}
    private static void write(File file,String value)throws Exception{File temp=File.createTempFile("book-",".pending",file.getParentFile());try{try(FileOutputStream out=new FileOutputStream(temp)){out.write(value.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}if(!temp.renameTo(file))throw new IOException("Не удалось записать перевод");}finally{temp.delete();}}
    private static int map(JSONArray rows,int pos,boolean reverse)throws Exception{if(rows.length()==0)return 0;int from=reverse?2:0,to=reverse?0:2;for(int i=0;i<rows.length();i++){JSONArray r=rows.getJSONArray(i);if(pos<=r.getInt(from+1)||i==rows.length()-1)return TranslationProtocol.proportional(pos,r.getInt(from),r.getInt(from+1),r.getInt(to),r.getInt(to+1));}return 0;}
    static Result original(Context c,String translatedUri,int translatedChar)throws Exception{JSONObject m=read(meta(c,translatedUri));String source=m.getString("source");UnifiedBookSession s=UnifiedBookSession.open(c,Uri.parse(source));if(!TranslationProtocol.hash(s.book.text).equals(m.getString("sourceHash")))throw new IOException("Оригинал изменился. Откройте его из библиотеки.");int character=map(m.getJSONArray("ranges"),translatedChar,true);return new Result(source,s.words.atCharacter(character));}
    private static String normalize(String value){StringBuilder result=new StringBuilder();boolean space=false;for(int i=0;i<value.length();i++){char ch=value.charAt(i);if(Character.isWhitespace(ch)||ch=='\u00a0'){space=result.length()>0;}else{if(space)result.append(' ');result.append(ch);space=false;}}return result.toString().trim();}
    static Result build(Context c,UnifiedBookSession book,int character,boolean chapterOnly,TranslationSettings settings,BooleanSupplier cancelled,Progress progress)throws Exception{
        final String text=book.book.text;int start=0,end=text.length();BookChapterIndex.Chapter selected=book.book.chapters.atChar(character);if(chapterOnly&&selected!=null){start=selected.startChar;end=selected.endChar;}
        String hash=TranslationProtocol.hash(text);String identity=TranslationProtocol.key(settings.provider,settings.source,settings.target,settings.glossary,book.uri+"|"+hash+"|"+start+"|"+end);File dir=new File(root(c),identity);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Не удалось создать каталог перевода");File out=new File(dir,"book.html"),mapping=new File(dir,"mapping.json");
        if(out.isFile()&&mapping.isFile()){JSONObject previous=read(mapping);BookLoader.Book loaded=BookLoader.load(c,Uri.fromFile(out));return new Result(Uri.fromFile(out).toString(),ReadingWordMap.parse(loaded.text).atCharacter(map(previous.getJSONArray("ranges"),character,false)));}
        TreeSet<Integer> cuts=new TreeSet<>();cuts.add(start);cuts.add(end);for(int i=start;i<end;i++)if(text.charAt(i)=='\n')cuts.add(i+1);for(int i=0;i<book.book.chapters.size();i++){int p=book.book.chapters.get(i).startChar;if(p>start&&p<end)cuts.add(p);}
        ArrayList<Integer> positions=new ArrayList<>(cuts);int total=positions.size()-1;int done=0;String name=book.book.title+" — "+settings.label()+" ("+settings.target+")"+(chapterOnly&&selected!=null?" · "+selected.title:"");
        Document doc=Document.createShell("");doc.title(name);doc.head().appendElement("meta").attr("name","author").attr("content",book.book.author==null?"":book.book.author);doc.head().appendElement("meta").attr("name","prochitalka-web").attr("content","translation");
        JSONArray ranges=new JSONArray();StringBuilder expected=new StringBuilder();Element section=null;BookChapterIndex.Chapter last=null;
        for(int i=0;i<total;i++){
            TranslationHttpClient.check(cancelled);int a=positions.get(i),b=positions.get(i+1);String raw=text.substring(a,b).trim();if(raw.isEmpty()){progress.update(++done,total);continue;}
            BookChapterIndex.Chapter current=book.book.chapters.atChar(a);if(current!=null&&(section==null||current!=last)){String translatedTitle=TranslationManager.translate(c,settings,current.title,true,cancelled);section=doc.body().appendElement("section").addClass("ranobe-chapter").attr("data-chapter-title",translatedTitle);last=current;}else if(section==null&&book.book.chapters.size()>0){section=doc.body().appendElement("section").addClass("ranobe-chapter").attr("data-chapter-title",name);}
            String translated=normalize(TranslationManager.translate(c,settings,raw,true,cancelled));if(translated.isEmpty())throw new IOException("Пустой перевод абзаца");
            if(expected.length()>0)expected.append("\n\n");int ta=expected.length();expected.append(translated);int tb=expected.length();
            (section==null?doc.body():section).appendElement("p").text(translated);ranges.put(new JSONArray().put(a).put(b).put(ta).put(tb));progress.update(++done,total);
        }
        if(ranges.length()==0)throw new IOException("Нет текста для перевода");doc.outputSettings().prettyPrint(false);String markup=doc.outerHtml();BookLoader.Book loaded=BookLoader.htmlBook(markup,name);
        if(!loaded.text.equals(expected.toString()))throw new IOException("Структура перевода не совпала с индексом; исходник не изменён");
        TranslationHttpClient.check(cancelled);JSONObject metadata=new JSONObject().put("source",book.uri).put("sourceHash",hash).put("provider",settings.provider).put("target",settings.target).put("ranges",ranges);write(out,markup);write(mapping,metadata.toString());
        String uri=Uri.fromFile(out).toString();BookTitleStore.renameText(c,uri,name);return new Result(uri,ReadingWordMap.parse(loaded.text).atCharacter(map(ranges,character,false)));
    }
}
