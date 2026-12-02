package ru.reader.rsvp;

public final class TestUi216 {
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    public static void main(String[] args){
        int checks=0;
        for(int lines=1;lines<=32;lines++)for(int target=0;target<lines;target++)for(int gap=0;gap<=120;gap+=12){
            int[] bottoms=new int[lines],heights=new int[lines];
            for(int i=0;i<lines;i++)bottoms[i]=(i+1)*23;
            heights[target]=gap;
            InlineLineGeometry.Map m=new InlineLineGeometry.Map(bottoms,heights);
            check(m.total()==gap,"one gap only");
            for(int i=0;i<lines;i++){
                check(m.before(i)==(i>target?gap:0),"local shift");
                int center=i*23+10;check(m.sourceY(center+m.before(i))==center,"inverse source mapping");
            }
            if(gap>0)check(m.sourceY(bottoms[target]+gap-1)==bottoms[target]-1,"gap hit mapped to owning line");
            checks++;
        }
        InlineLineGeometry.Map multiple=new InlineLineGeometry.Map(new int[]{20,40,60,80},new int[]{12,0,45,5});
        check(multiple.total()==62&&multiple.before(1)==12&&multiple.before(2)==12&&multiple.before(3)==57,"multiple insertions");
        check(multiple.sourceY(42)==30&&multiple.sourceY(100)==59&&multiple.sourceY(130)==73,"inverse multiple gaps");
        InlineLineGeometry.Map removed=new InlineLineGeometry.Map(new int[]{20,40,60,80},new int[4]);
        check(removed.total()==0&&removed.sourceY(51)==51,"deletion restores geometry");
        AnchoredMenuGeometry.Placement full=AnchoredMenuGeometry.place(0,0,400,900,340,50,48,48,320,430,70,8);
        check(full.height==430&&full.below,"all actions fit");
        AnchoredMenuGeometry.Placement shortScreen=AnchoredMenuGeometry.place(0,0,400,350,340,50,48,48,320,430,70,8);
        check(shortScreen.height<430&&shortScreen.height>0,"scrollable remainder");
        AnchoredMenuGeometry.Placement above=AnchoredMenuGeometry.place(0,0,400,900,340,800,48,48,320,430,70,8);
        check(!above.below&&above.height==430,"bottom anchor opens above");
        for(int w=150;w<=500;w+=25)for(int h=100;h<=900;h+=25)for(int y=0;y<h;y+=17){
            AnchoredMenuGeometry.Placement p=AnchoredMenuGeometry.place(0,0,w,h,w-48,y,48,48,320,600,70,8);
            check(p.x>=8&&p.y>=8&&p.x+p.width<=w-8&&p.y+p.height<=h-8,"safe viewport");checks++;
        }
        System.out.println("PASS: "+checks+" local line and anchored viewport scenarios; multiple gaps, inverse mapping, removal and full-height reveal (pure JVM)");
    }
}
