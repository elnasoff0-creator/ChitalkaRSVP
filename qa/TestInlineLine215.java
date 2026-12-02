package ru.reader.rsvp;
public final class TestInlineLine215 {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        int[] offsets={4,9,10,16},heights={22,30,45,17};
        check(InlineLineGeometry.heightForLine(offsets,heights,0,10)==52);
        check(InlineLineGeometry.heightForLine(offsets,heights,10,16)==45);
        check(InlineLineGeometry.heightForLine(offsets,heights,16,20)==17);
        check(InlineLineGeometry.heightForLine(offsets,heights,20,24)==0);
        check(InlineLineGeometry.heightForLine(offsets,new int[4],0,20)==0);
        check(InlineLineGeometry.anchor(10,20)==9&&InlineLineGeometry.anchor(20,20)==19);
        int count=0;
        for(float m:new float[]{.5f,.8f,1f,1.12f,1.5f,2.24f})for(int h=1;h<=512;h++){
            int extra=InlineLineGeometry.reservedDescent(h,m,false);
            check(extra*m>=h-.001f&&extra*m<h+m+.001f);
            check(InlineLineGeometry.reservedDescent(h,m,true)==h);count++;
        }
        check(ArchiveSwipeMath.horizontal(48,4,8,0));check(!ArchiveSwipeMath.horizontal(6,48,8,0));check(!ArchiveSwipeMath.horizontal(-48,4,8,0));
        check(ArchiveSwipeMath.reveal(48,96,true));check(!ArchiveSwipeMath.reveal(48,96,false));check(!ArchiveSwipeMath.reveal(20,96,true));
        System.out.println("PASS: visual-line reservation arithmetic ("+count+" cases), end offsets, multiple inserts, zero-height removal and swipe thresholds (pure JVM)");
    }
}
