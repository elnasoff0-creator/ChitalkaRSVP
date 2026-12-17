package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import java.io.File;
import java.util.ArrayList;

/** Stable, incrementally assembled translation. Individual chapter files remain a durable cache. */
final class TranslationUnifiedBook {
    private TranslationUnifiedBook(){}
    static synchronized String rebuild(Context c, UnifiedBookSession original, JSONObject job) throws Exception {
        JSONArray chapters=job.getJSONArray("chapters");
        String identity=TranslationProtocol.key(job.optString("provider"),job.optString("language"),
            job.optString("target"),job.optString("glossary"),original.uri+"|"+original.contentHash()+"|unified-v235");
        File dir=new File(TranslatedBookSession.root(c),identity);
        if(!dir.isDirectory()&&!dir.mkdirs())throw new java.io.IOException("Не создана папка общей книги");
        File out=new File(dir,"book.html"), map=new File(dir,"mapping.json");
        Document doc=Document.createShell("");
        String title=job.optString("title","Книга")+" — перевод ("+job.optString("target","ru")+")";
        doc.title(title);
        doc.head().appendElement("meta").attr("name","author").attr("content",job.optString("author"));
        doc.head().appendElement("meta").attr("name","prochitalka-web").attr("content","translation");
        JSONArray ranges=new JSONArray(),labels=new JSONArray();
        ArrayList<int[]> sourceRanges=new ArrayList<>();
        int ready=0;
        for(int i=0;i<chapters.length();i++){
            JSONObject row=chapters.optJSONObject(i);
            if(row==null||!TranslationDownloadStore.COMPLETE.equals(row.optString("status")))continue;
            File chapterMeta=TranslatedBookSession.meta(c,row.optString("uri"));
            if(chapterMeta==null)continue;
            Uri uri=Uri.parse(row.optString("uri"));
            BookLoader.Book translated=BookLoader.load(c,uri);
            if(translated.text.trim().isEmpty())continue;
            JSONObject translationMap=TranslatedBookSession.read(chapterMeta);
            if(!original.uri.equals(translationMap.optString("source"))||
                !original.contentHash().equals(translationMap.optString("sourceHash")))continue;
            // Construct a structural section, not merely a heading in a flat text document.
            String heading=row.optString("title","Глава "+(i+1));
            JSONArray chapterLabels=translationMap.optJSONArray("labels");
            if(chapterLabels!=null&&chapterLabels.length()>0){JSONArray label=chapterLabels.optJSONArray(0);
                if(label!=null)heading=label.optString(2,heading);}
            Element section=doc.body().appendElement("section").addClass("ranobe-chapter")
                .attr("data-chapter-title",heading).attr("data-chapter-key","translated-"+i);
            Document chapterDoc=org.jsoup.Jsoup.parse(new File(uri.getPath()),"UTF-8");
            Element content=chapterDoc.selectFirst("section.ranobe-chapter");
            if(content==null)content=chapterDoc.body();
            for(Element paragraph:content.children()){
                if(paragraph.tagName().equals("p"))section.appendChild(paragraph.clone());
            }
            // Legacy translations can have no paragraph elements; preserve readable text.
            if(section.children().isEmpty())section.appendElement("p").text(translated.text);
            sourceRanges.add(new int[]{row.optInt("start",0),row.optInt("end",0)});
            labels.put(new JSONArray().put(row.optInt("start",0)).put(row.optString("title")).put(heading));
            ready++;
        }
        if(ready==0){return "";}
        doc.outputSettings().prettyPrint(false);
        String markup=doc.outerHtml();
        BookLoader.Book loaded=BookLoader.htmlBook(markup,title);
        if(loaded.chapters.size()!=ready)throw new java.io.IOException("Оглавление перевода: "+loaded.chapters.size()+" / "+ready);
        // Use the reader's actual structural offsets, never offsets calculated from
        // HTML paragraphs (whose whitespace can normalize differently on import).
        for(int i=0;i<ready;i++){
            BookChapterIndex.Chapter chapter=loaded.chapters.get(i);
            if(chapter.endChar<=chapter.startChar)throw new java.io.IOException("Пустая глава объединённой книги");
            int[] originalRange=sourceRanges.get(i);
            ranges.put(new JSONArray().put(originalRange[0]).put(originalRange[1])
                .put(chapter.startChar).put(chapter.endChar));
        }
        JSONObject metadata=new JSONObject().put("source",original.uri).put("sourceHash",original.contentHash())
            .put("sourceTitle",job.optString("title")).put("sourceAuthor",job.optString("author"))
            .put("provider",job.optString("provider")).put("sourceLanguage",job.optString("language"))
            .put("target",job.optString("target")).put("glossaryHash",job.optString("glossaryHash"))
            .put("start",0).put("end",original.book.text.length()).put("title",title)
            .put("unified",true).put("partial",ready<chapters.length()).put("chapterCount",ready)
            .put("labels",labels).put("ranges",ranges);
        TranslatedBookSession.write(out,markup);
        TranslatedBookSession.write(map,metadata.toString());
        CoverLoader.persistForTranslation(c,original.uri);
        String result=Uri.fromFile(out).toString();
        BookTitleStore.renameText(c,result,title);
        TranslationLinks.publishUnified(c,result,metadata,loaded);
        if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("TRANSLATION","TRANSLATION_UNIFIED_UPDATED chapters="+ready+" total="+chapters.length());
        return result;
    }
}
