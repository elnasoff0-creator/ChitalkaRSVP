package ru.reader.rsvp;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Identity of the original encoded artwork, not its scaled display bitmap. */
final class ReaderCoverIdentity {
    private ReaderCoverIdentity(){}
    static MessageDigest digest(){
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    static String hex(byte[] sum){
        final char[] alphabet="0123456789abcdef".toCharArray(),out=new char[sum.length*2];
        for(int i=0;i<sum.length;i++){int b=sum[i]&255;out[i*2]=alphabet[b>>>4];out[i*2+1]=alphabet[b&15];}
        return new String(out);
    }
    static String of(byte[] bytes){return bytes==null||bytes.length==0?"":hex(digest().digest(bytes));}
}
