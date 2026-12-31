package ru.reader.rsvp;

/** Pure display policy. Filtering never alters or deletes files. */
final class EdgeFileListPolicy {
    static final int AUDIO=0,ALL=1,JSON=2;
    private EdgeFileListPolicy(){}
    static boolean visible(boolean directory,boolean audio,boolean json,boolean cache,boolean savedRoot,int filter){
        if(directory)return !cache;
        if(savedRoot)return false;
        return filter==JSON?json:filter==ALL?audio||json:audio;
    }
    /** Natural numeric order for chapter and fragment names, without integer overflow. */
    static int compareNames(String a,String b){
        int i=0,j=0;
        while(i<a.length()&&j<b.length()){
            char x=a.charAt(i),y=b.charAt(j);
            if(digit(x)&&digit(y)){
                int e=i,f=j;
                while(e<a.length()&&digit(a.charAt(e)))e++;
                while(f<b.length()&&digit(b.charAt(f)))f++;
                int u=i,v=j;
                while(u<e-1&&a.charAt(u)=='0')u++;
                while(v<f-1&&b.charAt(v)=='0')v++;
                int n=e-u,m=f-v;
                if(n!=m)return Integer.compare(n,m);
                for(int k=0;k<n;k++){int c=Character.compare(a.charAt(u+k),b.charAt(v+k));if(c!=0)return c;}
                i=e;j=f;
            }else{
                int c=Character.compare(Character.toLowerCase(x),Character.toLowerCase(y));
                if(c!=0)return c;
                i++;j++;
            }
        }
        int tail=Integer.compare(a.length()-i,b.length()-j);
        if(tail!=0)return tail;
        return a.compareTo(b);
    }
    private static boolean digit(char x){return x>='0'&&x<='9';}
}
