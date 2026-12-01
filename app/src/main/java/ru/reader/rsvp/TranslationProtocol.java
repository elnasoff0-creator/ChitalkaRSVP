package ru.reader.rsvp;

import java.util.ArrayList;
import java.util.List;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

/** Pure Java helpers shared by both online engines and tests. */
final class TranslationProtocol {
    private TranslationProtocol(){}
    static String hash(String value){try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder();for(byte b:bytes){int n=b&255;out.append(Character.forDigit(n>>>4,16)).append(Character.forDigit(n&15,16));}return out.toString();}catch(Exception e){throw new IllegalStateException(e);}}
    static String key(String provider,String source,String target,String glossary,String text){return hash("v1\n"+provider+"\n"+source+"\n"+target+"\n"+hash(glossary)+"\n"+text);}
    static List<String> split(String text,int max){if(max<2)throw new IllegalArgumentException();ArrayList<String> out=new ArrayList<>();for(int at=0;at<text.length();){int end=Math.min(text.length(),at+max);if(end<text.length()){
            int boundary=-1;for(int i=end-1;i>at+max/3;i--){char ch=text.charAt(i);if(Character.isWhitespace(ch)){boundary=i+1;if(i>at&&".!?。！？;:".indexOf(text.charAt(i-1))>=0)break;}}
            if(boundary>at)end=boundary;if(end<text.length()&&Character.isHighSurrogate(text.charAt(end-1)))end--;}
        out.add(text.substring(at,end));at=end;}return out;}
    static int proportional(int position,int a,int b,int c,int d){if(b<=a)return c;return c+(int)((long)Math.max(0,Math.min(b-a,position-a))*(d-c)/(b-a));}
}
