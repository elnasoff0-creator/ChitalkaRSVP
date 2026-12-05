package ru.reader.rsvp;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;

/** Full public API identifier; only local directory components may be shortened. */
final class LibTitleSlug {
    private static final Pattern FULL=Pattern.compile("[0-9]{1,12}--[A-Za-z0-9_-]{1,1024}");
    private static final Pattern NAME=Pattern.compile("[A-Za-z0-9_-]{1,1024}");
    static boolean valid(String value){return value!=null&&FULL.matcher(value).matches();}
    static boolean validName(String value){return value!=null&&NAME.matcher(value).matches();}
    static String fromLink(String input,boolean novel){
        if(input==null)return "";String value=input.trim();if(valid(value))return value;
        String domain=novel?"ranobelib":"mangalib";
        if(value.matches("(?i)^(www\\.)?"+domain+"\\.(me|org)/.*"))value="https://"+value;
        try{java.net.URI u=new java.net.URI(value);String host=u.getHost();if(!"https".equalsIgnoreCase(u.getScheme())||host==null||u.getUserInfo()!=null||u.getPort()!=-1)return "";
            host=host.toLowerCase(java.util.Locale.ROOT);if(!host.equals(domain+".me")&&!host.equals("www."+domain+".me")&&!host.equals(domain+".org")&&!host.equals("www."+domain+".org"))return "";
            String path=u.getPath();if(path!=null)for(String part:path.split("/"))if(valid(part))return part;
        }catch(Exception ignored){}return "";
    }
    static String localName(String slug){
        if(!valid(slug))throw new IllegalArgumentException("Invalid title identifier");
        if(slug.length()-slug.indexOf("--")-2<=180)return slug;
        try{byte[] hash=MessageDigest.getInstance("SHA-256").digest(slug.getBytes(StandardCharsets.UTF_8));
            StringBuilder key=new StringBuilder("id_").append(slug,0,slug.indexOf("--")).append('_');
            for(byte b:hash)key.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return key.toString();
        }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    static boolean longName(String slug){return valid(slug)&&slug.length()-slug.indexOf("--")-2>180;}
    static String externalName(String legacy,String slug){return longName(slug)?localName(slug):legacy;}
    static File folder(File root,String slug){
        if(!valid(slug))throw new IllegalArgumentException("Invalid title identifier");
        if(slug.length()<=255){File old=new File(root,slug);if(old.isDirectory())return old;}
        return new File(root,localName(slug));
    }
}
