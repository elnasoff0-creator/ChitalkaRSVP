package ru.reader.rsvp;
/** Persisted weights: Legacy zero migrates to the new standard; stored nonzero values are Android weights. */
final class ReaderFontWeight {
    private ReaderFontWeight(){}
    static final int MAX_STEP=99;
    static final int DEFAULT_WEIGHT=304;
    static int readerWeight(int stored){return stored<=0?DEFAULT_WEIGHT:normalize(stored);}
    static int normalize(int w){return w<=0?0:Math.max(1,Math.min(1000,w));}
    static int fromStep(int step){return 1+Math.round(Math.max(0,Math.min(MAX_STEP,step))*999f/MAX_STEP);}
    static int toStep(int value){int w=readerWeight(value);return Math.round((w-1)*MAX_STEP/999f);}
    static int label(int value){return toStep(value)+1;}
    /** Read actual fvar wght range and clamp the requested value to it. NaN = static/unsupported font. */
    static float axisValue(java.io.File font,int requested){
        try(java.io.RandomAccessFile in=new java.io.RandomAccessFile(font,"r")){
            if(in.length()<12)return Float.NaN;in.seek(4);int count=in.readUnsignedShort();
            if(count>4096||12L+16L*count>in.length())return Float.NaN;
            for(int i=0;i<count;i++){
                in.seek(12L+16L*i);int tag=in.readInt();in.readInt();long start=in.readInt()&0xffffffffL;long len=in.readInt()&0xffffffffL;
                if(tag!=0x66766172)continue;
                if(len<16||start+len>in.length())return Float.NaN;
                in.seek(start+4);int axesOffset=in.readUnsignedShort();in.readUnsignedShort();int axes=in.readUnsignedShort(),size=in.readUnsignedShort();
                if(axesOffset<16||size<20||axesOffset+((long)axes)*size>len)return Float.NaN;
                for(int k=0;k<axes;k++){
                    in.seek(start+axesOffset+(long)k*size);if(in.readInt()!=0x77676874)continue;
                    float min=in.readInt()/65536f,def=in.readInt()/65536f,max=in.readInt()/65536f;
                    if(min>def||def>max)return Float.NaN;
                    return Math.max(min,Math.min(max,requested));
                }return Float.NaN;
            }
        }catch(Exception ignored){}return Float.NaN;
    }
}
