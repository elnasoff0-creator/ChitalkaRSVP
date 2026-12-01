package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/** Precompute cards off the main thread. They have no text-index positions of their own. */
final class TranslationChapterCards {
    static final class Card {
        final int start,end,anchor,sourceAt;final boolean original,pending;final String destination,cover,title,preview,label,heading;
        Card(int start,int end,int anchor,int sourceAt,boolean original,boolean pending,String destination,String cover,String title,String preview,String label,String heading){this.start=start;this.end=end;this.anchor=anchor;this.sourceAt=sourceAt;this.original=original;this.pending=pending;this.destination=destination;this.cover=cover;this.title=title;this.preview=preview;this.label=label;this.heading=heading;}
    }
    private static ArrayList<BookChapterIndex.Chapter> chapters(BookLoader.Book b){ArrayList<BookChapterIndex.Chapter> rows=new ArrayList<>();for(int i=0;i<b.chapters.size();i++)rows.add(b.chapters.get(i));if(rows.isEmpty()&&!b.text.isEmpty())rows.add(new BookChapterIndex.Chapter(b.title,0,b.text.length(),0));return rows;}
    private static int anchor(String text,BookChapterIndex.Chapter ch){int at=ch.startChar;int next=text.indexOf('\n',at);if(next>at&&next<ch.endChar&&text.substring(at,next).trim().equals(ch.title.trim()))return next+1;return at;}
    static List<Card> load(Context c,UnifiedBookSession session,String hash){ArrayList<Card> out=new ArrayList<>();try{
        TranslationLinks.Entry current=TranslationLinks.entry(c,session.uri);
        if(current!=null){BookLoader.Book source=BookLoader.load(c,Uri.parse(current.source));if(!TranslationProtocol.hash(source.text).equals(current.hash))return out;
            for(BookChapterIndex.Chapter ch:chapters(session.book)){int mapped=TranslatedBookSession.map(current.meta.getJSONArray("ranges"),ch.startChar,true);BookChapterIndex.Chapter src=source.chapters.atChar(mapped);String title=src==null?source.title:src.title;int from=src==null?mapped:src.startChar;int anchor=anchor(session.book.text,ch);out.add(new Card(ch.startChar,ch.endChar,anchor,from,true,false,current.source,current.source,title,TranslationLinks.snippet(source.text,from),"Читать оригинал · "+current.sourceLanguage,anchor==ch.startChar?ch.title:""));}return out;
        }
        List<TranslationLinks.Entry> links=TranslationLinks.list(c,session.uri,hash);JSONObject pending=TranslationLinks.pending(c,session.uri);if(links.isEmpty()&&pending==null)return out;TranslationSettings s=TranslationSettings.read(c);Map<String,BookLoader.Book> loaded=new HashMap<>();
        for(BookChapterIndex.Chapter ch:chapters(session.book)){int at=ch.startChar;TranslationLinks.Entry best=TranslationLinks.choose(links,at,s);if(best==null)for(TranslationLinks.Entry e:links)if(e.from<ch.endChar&&e.to>at){best=e;break;}
            int a=anchor(session.book.text,ch);String heading=a==at?ch.title:"";
            boolean pendingHere=pending!=null&&(pending.optBoolean("whole")||pending.optInt("character",-1)>=at&&pending.optInt("character",-1)<ch.endChar);
            if(best!=null){String title=best.translatedTitle(at,ch.title),preview="";JSONArray labels=best.meta.optJSONArray("labels");if(labels!=null)for(int i=0;i<labels.length();i++){JSONArray row=labels.optJSONArray(i);if(row!=null&&row.optInt(0,-1)==at){preview=row.optString(3,"");break;}}
                if(preview.isEmpty()){BookLoader.Book b=loaded.get(best.uri);if(b==null){b=BookLoader.load(c,Uri.parse(best.uri));if(loaded.size()<4)loaded.put(best.uri,b);}int pos=TranslatedBookSession.map(best.meta.getJSONArray("ranges"),Math.max(at,best.from),false);preview=TranslationLinks.snippet(b.text,pos);BookChapterIndex.Chapter t=b.chapters.atChar(pos);if(t!=null)title=t.title;}
                out.add(new Card(at,ch.endChar,a,at,false,false,best.uri,session.uri,title,preview,"Читать перевод · "+best.label(),heading));
            }else if(pendingHere){TranslationSettings job=TranslationLinks.pendingSettings(c,pending);String preview="";List<TranslationBlockPlan.Block> blocks=TranslationBlockPlan.blocks(session.book.text,session.book.chapters,at,ch.endChar);int checked=0;for(TranslationBlockPlan.Block b:blocks){if(checked++>=8)break;String cached=TranslationManager.cached(c,job,b.text);if(cached!=null){preview=TranslationLinks.snippet(cached,0);break;}}
                String translatedTitle=TranslationManager.cached(c,job,ch.title);out.add(new Card(at,ch.endChar,a,at,false,true,session.uri,session.uri,translatedTitle==null?ch.title:translatedTitle,preview.isEmpty()?"Перевод ещё не завершён":preview,"Продолжить перевод · "+job.label(),heading));}
        }
    }catch(Exception ignored){}return out;}
}
