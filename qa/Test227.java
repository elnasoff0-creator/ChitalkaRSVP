package ru.reader.rsvp;
import java.util.*;
public final class Test227 {
    static int checks;
    static void yes(boolean value,String what){checks++;if(!value)throw new AssertionError(what);}
    public static void main(String[] a){
        String[] separators={"\n\n\n","\n \n\t\n","\r\n\r\n\r\n","\r\r\r"," \n \n  ","\t"," ","\n","\n\n"};
        String[] terms={"Ann","nn","Anna","nnn","Second","word.","\u041f\u0440\u0435\u0434\u0438\u0441\u043b\u043e\u0432\u0438\u0435"};
        Random random=new Random(227);
        for(int run=0;run<600;run++){
            StringBuilder raw=new StringBuilder();for(int i=0;i<20;i++){raw.append(separators[random.nextInt(separators.length)]);raw.append(terms[random.nextInt(terms.length)]);}
            raw.append(separators[random.nextInt(separators.length)]);
            String source=raw.toString(),old=source.replaceAll("\\n{3,}","nn").trim();ReaderTextNormalization.Result normalized=ReaderTextNormalization.fb2(source);
            yes(!normalized.text.contains("\n\n\n"),"bounded blank lines");yes(normalized.text.indexOf('\r')<0,"normalized CR");
            String nonSpace=source.replaceAll("\\s+","");yes(normalized.text.replaceAll("\\s+","").equals(nonSpace),"all original characters preserved");
            int[] map=normalized.legacyOffsets(source,old);
            if(!old.equals(normalized.text)){
                yes(map!=null,"exact old renderer");yes(map.length==old.length()+1,"complete map");
                for(int i=1;i<map.length;i++)yes(map[i]>=map[i-1]&&map[i]<=normalized.text.length(),"monotonic offset");
                // Every genuine non-space character in the raw source maps to that character.
                for(int i=0;i<source.length();i++)if(!ReaderTextNormalization.space(source.charAt(i)))yes(normalized.text.charAt(normalized.offset(i))==source.charAt(i),"source offsets");
                ReadingWordMap before=ReadingWordMap.parse(old),after=ReadingWordMap.parse(normalized.text);ReaderTextReanchor anchor=new ReaderTextReanchor(before,after,BookChapterIndex.empty(),BookChapterIndex.empty(),map);
                for(int i=0;i<before.size();i++){yes(anchor.word(i)>=0&&anchor.word(i)<after.size(),"valid word");yes(anchor.lastWord(i)>=0&&anchor.lastWord(i)<after.size(),"valid end word");}
            }
        }
        String source="Alpha\n\n\nBeta\n\n\nGamma nn.";String old=source.replaceAll("\\n{3,}","nn");ReaderTextNormalization.Result n=ReaderTextNormalization.fb2(source);ReadingWordMap before=ReadingWordMap.parse(old),after=ReadingWordMap.parse(n.text);ReaderTextReanchor a1=new ReaderTextReanchor(before,after,BookChapterIndex.empty(),BookChapterIndex.empty(),n.legacyOffsets(source,old));
        yes(before.size()==2&&after.size()==4,"merged legacy words");yes(a1.word(0)==0&&a1.lastWord(0)==2,"merged range restored");int beta=old.indexOf("Beta");yes(n.text.substring(a1.character(beta),a1.character(beta+4)).equals("Beta"),"exact character selection");
        for(String gap:separators){String text="First paragraph."+gap+"Second paragraph."+gap;ReadingWordMap w=ReadingWordMap.parse(text);int image=text.indexOf("Second");BookChunkIndex chunks=new BookChunkIndex(text,w,560,Collections.emptySet(),Arrays.asList(0,image,text.length()));
            yes(chunks.size()==2,"no empty rows, leading/trailing and repeated images");yes(text.substring(chunks.get(0).startChar,chunks.get(0).endChar).equals("First paragraph."),"no blank lines before image");yes(text.substring(chunks.get(1).startChar,chunks.get(1).endChar).equals("Second paragraph."),"no blank lines before final image");yes(chunks.chunkForWord(2)==1&&chunks.chunkForCharacter(chunks.get(0).endChar)==0,"word and logical whitespace ownership");}
        System.out.println("PASS: "+checks+" normalization, exact legacy offsets, merged-word ranges and illustration-boundary assertions");
    }
}
