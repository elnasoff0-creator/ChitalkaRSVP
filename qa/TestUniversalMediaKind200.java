package ru.reader.rsvp;
public final class TestUniversalMediaKind200 {
    private static void expect(String name,String mime,int kind){if(UniversalMediaKind.kind(name,mime)!=kind)throw new AssertionError(name);}
    public static void main(String[] args){
        expect("Book.EPUB","application/octet-stream",1);expect("Книга.fb2",null,1);expect("Track.M4B",null,2);expect("track", "audio/ogg",2);expect("Манга.CBZ",null,4);expect("page.PNG",null,4);expect("archive.rar",null,4);expect("chapter.HTML",null,8);expect("chapter.htm","audio/mpeg",8);expect("notes.pdf",null,4);expect("notes.TXT",null,1);expect("notes.DOCX",null,1);expect("notes.ODT",null,1);expect("notes.doc",null,0);expect(null,null,0);
        System.out.println("PASS: format routing, case-insensitive extensions, explicit HTML ambiguity and unsupported format");
    }
}
