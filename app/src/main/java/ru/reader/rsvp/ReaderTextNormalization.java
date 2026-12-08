package ru.reader.rsvp;

/** FB2 whitespace normalization with offsets shared by TOC, images and legacy migration. */
final class ReaderTextNormalization {
    private ReaderTextNormalization(){}
    static boolean space(char c){return Character.isWhitespace(c)||Character.isSpaceChar(c);}
    static final class Result {
        final String text;private final int[] prefix;private final int leading;
        Result(String text,int[] prefix,int leading){this.text=text;this.prefix=prefix;this.leading=leading;}
        int offset(int raw){return Math.max(0,Math.min(text.length(),prefix[Math.max(0,Math.min(prefix.length-1,raw))]-leading));}
        /** Reconstruct the old parser output, rather than deleting literal nn from user text. */
        int[] legacyOffsets(String raw,String previous){
            if(previous==null||previous.equals(text))return null;
            // RBI5 mistakenly replaced each 3+ LF run with two literal letters n.
            String legacy=raw.replaceAll("\\n{3,}","nn");
            if(!legacy.trim().equals(previous))return null;
            int lead=0;while(lead<legacy.length()&&legacy.charAt(lead)<=' ')lead++;
            int[] map=new int[previous.length()+1];int at=0;
            for(int i=0;i<raw.length();){
                int end=i+1;if(raw.charAt(i)=='\n')while(end<raw.length()&&raw.charAt(end)=='\n')end++;
                int count=end-i>=3?2:end-i;
                for(int k=0;k<count;k++){
                    int index=at+k-lead;
                    if(index>=0&&index<map.length)map[index]=offset(i+k);
                }
                at+=count;i=end;
                int index=at-lead;if(index>=0&&index<map.length)map[index]=offset(i);
            }
            // A trimmed legacy end can precede whitespace in the new text; clamp to the text.
            return map;
        }
    }
    static Result fb2(String raw){
        StringBuilder out=new StringBuilder(raw.length());int[] prefix=new int[raw.length()+1];
        for(int i=0;i<raw.length();){
            char ch=raw.charAt(i);
            if(!space(ch)){out.append(ch);prefix[++i]=out.length();continue;}
            int end=i,lines=0;
            while(end<raw.length()&&space(raw.charAt(end))){char c=raw.charAt(end++);if(c=='\r'||c=='\n'&&(end<2||raw.charAt(end-2)!='\r'))lines++;}
            if(lines==0){ // Retain meaningful horizontal whitespace; normalize tabs to spaces.
                while(i<end){char c=raw.charAt(i);out.append(c=='\t'?' ':c);prefix[++i]=out.length();}
            }else{
                int emitted=0;
                while(i<end){char c=raw.charAt(i++);boolean newline=c=='\r'||c=='\n'&&(i<2||raw.charAt(i-2)!='\r');
                    if(newline&&emitted<2){out.append('\n');emitted++;}prefix[i]=out.length();}
            }
        }
        int lead=0,tail=out.length();while(lead<tail&&space(out.charAt(lead)))lead++;while(tail>lead&&space(out.charAt(tail-1)))tail--;
        return new Result(out.substring(lead,tail),prefix,lead);
    }
}
