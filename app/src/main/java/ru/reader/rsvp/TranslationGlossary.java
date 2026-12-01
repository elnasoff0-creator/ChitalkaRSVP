package ru.reader.rsvp;

import java.util.ArrayList;
import java.io.*;

/** UTF-8 semicolon CSV, with quoted fields. Replacements apply to machine output. */
final class TranslationGlossary {
    static final String HEADER="Оригинал;Замена";
    static ArrayList<String[]> parse(String data){ArrayList<String[]> rows=new ArrayList<>();ArrayList<String> fields=new ArrayList<>();StringBuilder value=new StringBuilder();boolean quoted=false;for(int i=0;i<data.length();i++){char c=data.charAt(i);if(i==0&&c=='\ufeff')continue;if(c=='"'){if(quoted&&i+1<data.length()&&data.charAt(i+1)=='"'){value.append('"');i++;}else quoted=!quoted;}else if(!quoted&&(c==';'||c=='\n')){fields.add(value.toString());value.setLength(0);if(c=='\n'){add(rows,fields);fields.clear();}}else if(c!='\r'||quoted)value.append(c);}fields.add(value.toString());if(!quoted)add(rows,fields);else throw new IllegalArgumentException("Незакрытые кавычки в CSV");return rows;}
    private static void add(ArrayList<String[]> rows,ArrayList<String> fields){if(fields.size()==1&&fields.get(0).trim().isEmpty())return;if(fields.size()!=2)throw new IllegalArgumentException("CSV: требуется две колонки");if(fields.get(0).equals("Оригинал")&&fields.get(1).equals("Замена"))return;if(!fields.get(0).isEmpty())rows.add(new String[]{fields.get(0),fields.get(1)});}
    static String apply(String text,String data){if(data.isEmpty())return text;ArrayList<String[]> rules=parse(data);rules.sort((a,b)->Integer.compare(b[0].length(),a[0].length()));StringBuilder result=new StringBuilder();for(int at=0;at<text.length();){String[] match=null;for(String[] row:rules)if(text.startsWith(row[0],at)){match=row;break;}if(match==null)result.append(text.charAt(at++));else{result.append(match[1]);at+=match[0].length();}}return result.toString();}
}
