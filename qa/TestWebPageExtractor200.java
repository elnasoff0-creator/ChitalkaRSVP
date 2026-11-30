package ru.reader.rsvp;
import org.jsoup.Jsoup;
public final class TestWebPageExtractor200 {
    public static void main(String[] args)throws Exception{
        String input="<html><head><title>Metadata title</title><meta property='og:image' content='/cover.jpg'></head><body><nav>Menu</nav><article><h1>Original heading</h1><p>Original words.</p><div class='ads'>Advertisement</div><script>bad()</script></article><footer>Footer</footer></body></html>";
        WebPageContentExtractor.Result r=WebPageContentExtractor.extract(Jsoup.parse(input,"https://example.org/article"),"example.org");
        String body=Jsoup.parse(r.html).body().text();
        if(!body.equals("Original heading Original words.")||!r.title.equals("Metadata title")||!r.cover.equals("https://example.org/cover.jpg"))throw new AssertionError(body+" "+r.cover);
        try{WebPageContentExtractor.extract(Jsoup.parse("<nav>menu</nav>"),"example.org");throw new AssertionError("empty accepted");}catch(java.io.IOException expected){}
        System.out.println("PASS: original headings and body, metadata not injected, removal of menu/ads, cover, empty document");
    }
}
