package ru.reader.rsvp;
import java.io.IOException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;
/** Text extraction is separate from network and Android storage. */
final class WebPageContentExtractor {
    static final class Result {
        final String title,html,cover;
        Result(String t,String h,String c){title=t;html=h;cover=c;}
    }
    static Result extract(Document doc,String fallback)throws IOException{
        String title=doc.title();Element coverMeta=doc.selectFirst("meta[property=og:image]");String cover=coverMeta==null?"":coverMeta.absUrl("content");
        doc.select("script,style,noscript,iframe,form,nav,footer,aside,button,input,svg,[role=navigation],[role=banner],[role=complementary],.advertisement,.ads,.comments,#comments,.related-posts,.share-buttons").remove();
        Element main=null;int best=-1;
        for(Element e:doc.select("article, main, [role=main]")){int score=e.text().length();if(score>best){best=score;main=e;}}
        if(main==null)main=doc.body();if(main==null||main.text().trim().isEmpty())throw new IOException("Нет доступного читаемого текста");
        if(title.trim().isEmpty()){Element heading=main.selectFirst("h1,h2");title=heading==null?fallback:heading.text();}
        String clean=Jsoup.clean(main.html(),doc.baseUri(),Safelist.basicWithImages().addTags("h1","h2","h3","h4","h5","h6","section","article","main","table","thead","tbody","tr","th","td","hr"));
        Document local=Document.createShell("");local.title(title);local.head().appendElement("meta").attr("charset","utf-8");local.body().html(clean);
        if(local.body().text().trim().isEmpty())throw new IOException("Нет читаемого текста");
        return new Result(title,local.outerHtml(),cover);
    }
}
