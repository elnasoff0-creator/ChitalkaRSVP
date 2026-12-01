package ru.reader.rsvp;
import java.util.Locale;
/** Pure format classification; HTML always stays ambiguous. */
final class UniversalMediaKind {
    static final int BOOK=1,AUDIO=2,COMIC=4,HTML=8;
    static int kind(String name,String mime){
        String n=name==null?"":name.toLowerCase(Locale.ROOT);
        if(n.matches(".*\\.(epub|fb2|txt|docx|odt)$"))return BOOK;
        if(n.matches(".*\\.(html|htm)$"))return HTML;
        if(mime!=null&&mime.equalsIgnoreCase("application/pdf"))return COMIC;
        if(n.matches(".*\\.(pdf|cbz|cbr|zip|rar|jpg|jpeg|png|webp|gif|bmp|avif)$"))return COMIC;
        if(n.matches(".*\\.(mp3|m4a|m4b|aac|ogg|opus|flac|wav|wma)$")||mime!=null&&mime.startsWith("audio/"))return AUDIO;
        return 0;
    }
}
