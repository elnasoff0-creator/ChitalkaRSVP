package ru.reader.rsvp;

/** Pure geometry for line reservations, testable without Android. */
final class InlineLineGeometry {
    private InlineLineGeometry(){}
    static int heightForLine(int[] offsets,int[] heights,int start,int end){
        int total=0;for(int i=0;i<offsets.length;i++)if(offsets[i]>=start&&offsets[i]<end)total+=Math.max(0,heights[i]);return total;
    }
    static int reservedDescent(int px,float multiplier,boolean last){
        return px<=0?0:last?px:(int)Math.ceil(px/Math.max(.1f,multiplier));
    }
    static int anchor(int end,int length){return Math.max(0,Math.min(length-1,end-1));}
}
