package ru.reader.rsvp;
import java.io.IOException;
import java.util.Locale;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;
/** Extract only visible prose blocks, never flatten navigation into the article. */
final class WebPageContentExtractor {
    static final class Result {
        final String title,html,cover;
        Result(String t,String h,String c){title=t;html=h;cover=c;}
    }
    private static final String BLOCKS="p,h1,h2,h3,h4,h5,h6";
    private static final String NOISE="(^|[\\s_-])(nav(igation)?|menu|toolbar|language(s)?|lang|translate|translator|bookmark|breadcrumb(s)?|pagination|pager|chapter-nav|chapter-navigation|comment(s)?|share|social|related|recommendations|advertisement|advertising|ads?|cookie(s)?|rss|sidebar|footer|controls|widget)([\\s_-]|$)";
    private static boolean noise(Element e){
        String identity=(e.id()+" "+e.className()+" "+e.attr("role")).toLowerCase(Locale.ROOT);
        String style=e.attr("style").toLowerCase(Locale.ROOT).replaceAll("\\s+","");
        return java.util.regex.Pattern.compile(NOISE).matcher(identity).find()||style.contains("display:none")||style.contains("visibility:hidden");
    }
    private static int score(Element e){int n=0;for(Element p:e.select("p"))n+=p.text().length();return n;}
    private static boolean navigationText(Element e){
        String text=e.text().trim().toLowerCase(Locale.ROOT);
        if(text.matches("bookmark|back|next|previous|chapters list|next chapter|previous chapter"))return true;
        return e.select("a").size()>=3 && e.select("a").stream().mapToInt(a->a.text().length()).sum()>=text.length()*.75;
    }
    static Result extract(Document doc,String fallback)throws IOException{
        Element coverMeta=doc.selectFirst("meta[property=og:image],meta[name=twitter:image]");
        String cover=coverMeta==null?"":coverMeta.absUrl("content");
        doc.select("script,style,noscript,iframe,form,nav,footer,aside,button,input,select,textarea,svg,canvas,video,audio,table,ul,ol,dialog,[hidden],[aria-hidden=true],[role=navigation],[role=banner],[role=complementary],[role=button]").remove();
        for(Element e:doc.select("[id],[class],[style],[role]"))if(noise(e))e.remove();
        Element main=null;int best=-1;
        for(Element e:doc.select("article, main, [role=main], #dle-content, .news_text, .story-content, .chapter-content, .chapter-text, .article-content, .entry-content")){
            int n=score(e);if(n>best){best=n;main=e;}
        }
        if(main==null||best==0)main=doc.body();
        if(main==null)throw new IOException("Нет доступного читаемого текста");
        Element heading=main.selectFirst("h1");if(heading==null)heading=doc.selectFirst("h1");
        if(heading==null)heading=main.selectFirst("h2");
        String title=heading==null?doc.title().trim():heading.text().trim();
        if(title.isEmpty())throw new IOException("Не найден заголовок веб-страницы");
        if(cover.isEmpty())for(Element img:main.select("img[src]")){
            int width=number(img.attr("width")),height=number(img.attr("height"));
            if(width>=300&&height>=200){cover=img.absUrl("src");break;}
        }
        Document local=Document.createShell("");local.title(title);local.head().appendElement("meta").attr("charset","utf-8");local.head().appendElement("meta").attr("name","prochitalka-web").attr("content","201");
        Safelist inline=Safelist.none().addTags("br","strong","b","em","i");
        int paragraphs=0;
        for(Element e:main.select(BLOCKS)){
            if(e==heading||e.text().isEmpty()||navigationText(e))continue;
            if(e.parents().stream().anyMatch(a->a.normalName().matches("p|h[1-6]")))continue;
            String content=Jsoup.clean(e.html(),doc.baseUri(),inline);
            if(content.trim().isEmpty())continue;
            local.body().appendElement(e.normalName()).html(content);
            if(e.normalName().equals("p"))paragraphs+=e.text().length();
        }
        if(paragraphs==0)throw new IOException("Нет читаемых абзацев");
        return new Result(title,local.outerHtml(),cover);
    }
    private static int number(String value){try{return Integer.parseInt(value.replace("px",""));}catch(Exception e){return 0;}}
}
