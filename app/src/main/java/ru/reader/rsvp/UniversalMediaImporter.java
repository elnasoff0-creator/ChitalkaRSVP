package ru.reader.rsvp;

import android.content.Context;
import android.net.Uri;
import androidx.documentfile.provider.DocumentFile;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;

/** Inspect a granted SAF tree without reading whole media files. */
final class UniversalMediaImporter {
    static final int BOOK=UniversalMediaKind.BOOK,AUDIO=UniversalMediaKind.AUDIO,COMIC=UniversalMediaKind.COMIC,HTML=UniversalMediaKind.HTML;
    static final class Scan {
        final ArrayList<DocumentFile> books=new ArrayList<>(),audio=new ArrayList<>(),images=new ArrayList<>(),archives=new ArrayList<>(),html=new ArrayList<>();
        DocumentFile cover; int visited; boolean nested;
        int kinds(){return (books.isEmpty()?0:BOOK)|(audio.isEmpty()?0:AUDIO)|((images.isEmpty()&&archives.isEmpty())?0:COMIC)|(html.isEmpty()?0:HTML);}
    }
    static int kind(String name,String mime){return UniversalMediaKind.kind(name,mime);}
    static Scan scan(Context c,Uri uri,boolean folder)throws IOException{
        DocumentFile root=folder?DocumentFile.fromTreeUri(c,uri):DocumentFile.fromSingleUri(c,uri);
        if(root==null||!root.exists()||!root.canRead())throw new IOException("Нет доступа к файлам");
        Scan s=new Scan();collect(root,s,0,folder);return s;
    }
    private static void collect(DocumentFile file,Scan s,int depth,boolean folder)throws IOException{
        if(depth>16||++s.visited>10000)throw new IOException("Слишком большая или вложенная папка; выберите отдельное произведение");
        if(file.isDirectory()){
            if(depth>0)s.nested=true;
            DocumentFile[] children=file.listFiles();java.util.Arrays.sort(children,(a,b)->AudioLibrary.naturalCompare(ComicLibrary.safeName(a),ComicLibrary.safeName(b)));
            for(DocumentFile child:children)collect(child,s,depth+1,folder);return;
        }
        String name=ComicLibrary.safeName(file);
        if(folder&&WebTransferFolder.coverName(name)){if(s.cover==null)s.cover=file;return;}
        switch(kind(name,file.getType())){
            case BOOK:s.books.add(file);break;
            case AUDIO:s.audio.add(file);break;
            case HTML:s.html.add(file);break;
            case COMIC:if(ComicLibrary.isArchiveName(name)||ComicLibrary.isPdfName(name)||"application/pdf".equals(file.getType()))s.archives.add(file);else s.images.add(file);break;
        }
    }
    static void audio(Context c,Uri uri,Scan s,boolean folder,boolean separate)throws Exception{
        if(folder&&separate){AudioLibrary.merge(c,AudioLibrary.importTree(c,uri,true));return;}
        AudioLibrary.Book book=new AudioLibrary.Book();
        DocumentFile root=folder?DocumentFile.fromTreeUri(c,uri):s.audio.get(0);
        book.id=folder?uri+"#"+android.provider.DocumentsContract.getTreeDocumentId(uri):"import-file:"+uri;
        book.name=folder?ComicLibrary.safeName(root):AudioLibrary.clean(ComicLibrary.safeName(root));
        book.updated=System.currentTimeMillis();if(s.cover!=null)book.coverUri=s.cover.getUri().toString();
        for(DocumentFile f:s.audio){book.uris.add(f.getUri().toString());book.chapters.add(AudioLibrary.clean(ComicLibrary.safeName(f)));}
        if(!book.uris.isEmpty())AudioLibrary.merge(c,new ArrayList<>(java.util.Collections.singletonList(book)));
    }
    static void comic(Context c,Uri uri,boolean folder,Scan s)throws IOException{
        ComicLibrary.Comic item=ComicLibrary.find(c,uri.toString());if(item!=null)return;
        item=new ComicLibrary.Comic();item.uri=uri.toString();
        DocumentFile root=folder?DocumentFile.fromTreeUri(c,uri):DocumentFile.fromSingleUri(c,uri);
        item.title=ComicLibrary.safeName(root);item.kind=folder?"auto":!s.images.isEmpty()?"single_image":"auto";
        if(!folder&&(ComicLibrary.isPdfName(item.title)||"application/pdf".equals(root.getType())))item.kind="pdf";
        if(!folder&&!s.html.isEmpty())throw new IOException("Для HTML с изображениями выберите содержащую их папку");
        if(!folder&&!s.archives.isEmpty()&&!"pdf".equals(item.kind)){
            try{if(ComicLibrary.countArchive(c,uri,item.title)<=0)throw new IOException("В архиве нет страниц");}catch(Exception e){throw new IOException("Не удалось прочитать архив: "+e.getMessage(),e);}
        }
        if("pdf".equals(item.kind)){try{int count=PdfPageProvider.pageCount(c,uri);item.chapterTotal=1;item.pageTotal=count;item.pageCounts.add(count);}catch(Exception e){throw new IOException("PDF повреждён, защищён паролем или недоступен",e);}}
        else if(ComicLibrary.chapters(c,item).isEmpty())throw new IOException("Нет доступных глав; выберите папку произведения");
        ComicLibrary.save(c,item);
        if(s.cover!=null)c.getSharedPreferences("reader",0).edit().putString("wifi_comic_cover:"+item.uri,s.cover.getUri().toString()).apply();
    }
}
