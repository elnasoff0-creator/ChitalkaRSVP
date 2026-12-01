package ru.reader.rsvp;
import java.io.*;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;
public final class TestTextDocuments212 {
 static void eq(boolean b,String why){if(!b)throw new AssertionError(why);}
 static ByteArrayInputStream zip(String... parts)throws Exception{ByteArrayOutputStream b=new ByteArrayOutputStream();try(ZipOutputStream z=new ZipOutputStream(b)){for(int i=0;i<parts.length;i+=2){z.putNextEntry(new ZipEntry(parts[i]));z.write(parts[i+1].getBytes(StandardCharsets.UTF_8));z.closeEntry();}}return new ByteArrayInputStream(b.toByteArray());}
 static void rejected(ByteArrayInputStream in)throws Exception{boolean fail=false;try{TextDocumentReader.office(in,"bad",true);}catch(Exception e){fail=true;}eq(fail,"unsafe or invalid archive accepted");}
 public static void main(String[] args)throws Exception{
  String russian="Привет! Это проверка русского текста.\nЁлка, чтение и книга.\nВторая строка.";
  for(String enc:new String[]{"UTF-8","UTF-16LE","UTF-16BE","windows-1251","KOI8-R","IBM866"}){byte[] bytes=russian.getBytes(Charset.forName(enc));eq(TextDocumentReader.txt(new ByteArrayInputStream(bytes),"Книга",enc).text.equals(russian),enc);}
  String english="Caf\u00e9. A text with a na\u00efve reader.";eq(TextDocumentReader.txt(new ByteArrayInputStream(english.getBytes(Charset.forName("windows-1252"))),"Book","windows-1252").text.equals(english),"1252");
  for(String enc:new String[]{"UTF-8","UTF-16LE","UTF-16BE","windows-1251","KOI8-R","IBM866"}){byte[] bytes=russian.getBytes(Charset.forName(enc));eq(TextDocumentReader.txt(new ByteArrayInputStream(bytes),"Книга","").text.equals(russian),"auto "+enc);}
  String w="http://schemas.openxmlformats.org/wordprocessingml/2006/main";
  String body="<w:document xmlns:w='"+w+"'><w:body><w:p><w:pPr><w:pStyle w:val='H1'/></w:pPr><w:r><w:t>Глава 1</w:t></w:r></w:p><w:p><w:r><w:t>Текст</w:t><w:tab/><w:t>документа</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>Таблица</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>";
  String styles="<w:styles xmlns:w='"+w+"'><w:style w:styleId='H1'><w:name w:val='heading 1'/></w:style></w:styles>";
  String meta="<core xmlns:dc='http://purl.org/dc/elements/1.1/'><dc:title>Мой документ</dc:title><dc:creator>Автор</dc:creator></core>";
  TextDocumentReader.Result d=TextDocumentReader.office(zip("word/document.xml",body,"word/styles.xml",styles,"docProps/core.xml",meta),"x",true);
  eq(d.title.equals("Мой документ")&&d.author.equals("Автор"),"DOCX metadata");eq(d.text.contains("Текст\tдокумента")&&d.text.contains("Таблица")&&d.headings.size()==1&&d.headings.get(0).startChar==0,"DOCX text and real heading");
  String odt="<office:document-content xmlns:office='urn:oasis:names:tc:opendocument:xmlns:office:1.0' xmlns:text='urn:oasis:names:tc:opendocument:xmlns:text:1.0'><office:body><office:text><text:h text:outline-level='2'>Заголовок</text:h><text:p>Слова<text:s text:c='3'/>ещё<text:line-break/>строка</text:p><text:list><text:list-item><text:p>Пункт</text:p></text:list-item></text:list></office:text></office:body></office:document-content>";
  d=TextDocumentReader.office(zip("content.xml",odt,"meta.xml",meta),"x",false);eq(d.text.contains("Слова   ещё\nстрока")&&d.text.contains("• Пункт")&&d.headings.size()==1&&d.headings.get(0).level==1,"ODT structure");
  rejected(zip("../bad.xml","x","word/document.xml",body));rejected(zip("word/document.xml","<!DOCTYPE x [<!ENTITY ext SYSTEM 'file:///etc/passwd'>]>"+body));rejected(zip("word/document.xml","<broken>"));rejected(zip("not-document.xml","x"));
  System.out.println("PASS: TXT explicit and automatic encodings, DOCX/ODT ZIP/XML, metadata, headings, lists, table text, invalid ZIP and DTD rejection");
 }
}
