package ru.reader.rsvp;
public class Test221 {
    private static int checks;
    static void yes(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
    public static void main(String[] args){
        yes(ReaderFontWeight.label(ReaderFontWeight.readerWeight(0))==31,"legacy original -> 31");
        yes(ReaderFontWeight.readerWeight(400)==400,"existing nonzero weight");
        for(int i=1;i<=100;i++){yes(ReaderFontWeight.label(ReaderFontWeight.fromStep(i-1))==i,"weight "+i);yes(NumericSettingMath.parse(""+i,1,100,1,1)==i,"entry "+i);}
        for(int i=50;i<=200;i++){String v=NumericSettingMath.format(i,100);yes(NumericSettingMath.parse(v,50,200,1,100)==i,"spacing "+i);yes(NumericSettingMath.parse(v.replace('.',','),50,200,1,100)==i,"decimal comma "+i);}
        for(int i=-12;i<=12;i++)yes(NumericSettingMath.parse(""+i,-12,12,1,1)==i,"EQ "+i);
        for(String invalid:new String[]{""," ","0","101","31.1","nan","1e1","++1","1,2.3","999999999999999999999"})yes(NumericSettingMath.parse(invalid,1,100,1,1)==null,"invalid "+invalid);
        yes(NumericSettingMath.parse("0.501",50,200,1,100)==null,"no rounding");yes(NumericSettingMath.parse("6",0,10,5,1)==null,"step");
        for(boolean tts:new boolean[]{false,true})for(boolean web:new boolean[]{false,true})for(boolean pages:new boolean[]{false,true}){
            ReaderSheets.Action[] a=ReaderSheets.actions(tts,web,pages);java.util.List<ReaderSheets.Action> l=java.util.Arrays.asList(a);
            yes(l.get(0)==ReaderSheets.Action.SEARCH,"search first");yes(l.indexOf(ReaderSheets.Action.TRANSLATE)+1==l.indexOf(ReaderSheets.Action.DOWNLOAD),"translation directly before download");
            yes(l.contains(ReaderSheets.Action.VOICE)==tts,"voice visibility");yes(l.contains(ReaderSheets.Action.SAVE)==web,"web save visibility");yes(l.contains(ReaderSheets.Action.FULLSCREEN)==(pages&&!tts),"fullscreen only for pages");yes(new java.util.HashSet<>(l).size()==l.size(),"unique action identities");
        }
        System.out.println("PASS: "+checks+" v221 defaults, numeric precision, validation, stable action routing checks");
    }
}
