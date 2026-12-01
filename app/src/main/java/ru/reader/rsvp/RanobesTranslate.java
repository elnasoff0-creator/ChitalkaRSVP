package ru.reader.rsvp;

import android.content.Context;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.TextNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;

/** Common online translation; preserve the DOM and never publish partial HTML. */
final class RanobesTranslate {
    private RanobesTranslate(){}
    static String toRussian(Context c,String html,TranslationSettings settings,BooleanSupplier cancelled)throws Exception{
        Document doc=Jsoup.parseBodyFragment(html);ArrayList<TextNode> texts=new ArrayList<>();
        doc.body().traverse(new org.jsoup.select.NodeVisitor(){
            @Override public void head(org.jsoup.nodes.Node node,int depth){if(node instanceof TextNode){for(org.jsoup.nodes.Node p=node.parent();p!=null;p=p.parent())if(p.nodeName().matches("script|style|code|pre|noscript"))return;texts.add((TextNode)node);}}
            @Override public void tail(org.jsoup.nodes.Node node,int depth){}
        });
        int meaningful=0;for(TextNode n:texts){TranslationHttpClient.check(cancelled);String original=n.getWholeText(),trimmed=original.trim();if(trimmed.isEmpty())continue;String translated=TranslationManager.translate(c,settings,trimmed,false,cancelled);int at=original.indexOf(trimmed);n.text(original.substring(0,at)+translated+original.substring(at+trimmed.length()));meaningful++;}
        if(meaningful<1)throw new IOException("Нет абзацев для перевода");return doc.body().html();
    }
}
