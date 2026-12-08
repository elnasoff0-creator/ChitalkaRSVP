package ru.reader.rsvp;

import java.net.URI;

/** ZIP/HTML asset paths must stay relative, never trigger network or traverse outside the book. */
final class ReaderImagePaths {
    private ReaderImagePaths(){}
    static String relative(String base,String raw){
        if(raw==null||raw.trim().isEmpty())return null;
        try{
            URI link=new URI(raw.trim().replace(" ","%20"));
            if(link.isAbsolute()||link.getRawAuthority()!=null||link.getPath()==null||link.getPath().startsWith("/")||link.getPath().contains("\\"))return null;
            String path=new URI(null,null,base+link.getPath(),null).normalize().getPath();
            if(path==null||path.isEmpty()||path.startsWith("/")||path.equals("..")||path.startsWith("../")||path.contains("/../")||path.endsWith("/..")||path.indexOf('\0')>=0)return null;
            return path;
        }catch(Exception invalid){return null;}
    }
}
