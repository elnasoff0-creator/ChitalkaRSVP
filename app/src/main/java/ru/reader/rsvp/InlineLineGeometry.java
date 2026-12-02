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
    // Immutable source-layout geometry. A gap follows its owning line only.
    static final class Map {
        final int[] bottoms, gaps, prefix;
        Map(int[] bottoms,int[] gaps){this.bottoms=bottoms.clone();this.gaps=gaps.clone();prefix=new int[gaps.length+1];for(int i=0;i<gaps.length;i++)prefix[i+1]=prefix[i]+Math.max(0,gaps[i]);}
        int before(int line){return prefix[Math.max(0,Math.min(gaps.length,line))];}
        int total(){return prefix[gaps.length];}
        int sourceY(int y){for(int i=0;i<gaps.length;i++){if(gaps[i]==0)continue;int start=bottoms[i]+prefix[i];if(y<start)return y-prefix[i];if(y<start+gaps[i])return Math.max(0,bottoms[i]-1);}return y-total();}
    }
    static int anchor(int end,int length){return Math.max(0,Math.min(length-1,end-1));}
}
