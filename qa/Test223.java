package ru.reader.rsvp;

public final class Test223 {
    private static void yes(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args){
        int checks=0;
        for(boolean hidePlay:new boolean[]{false,true})for(boolean hideSleep:new boolean[]{false,true}){
            boolean hidden=false;
            yes(ReaderScrollControls.visible(hidePlay,hidden)&&ReaderScrollControls.visible(hideSleep,hidden),"initially shown");checks++;
            for(int dy:new int[]{0,1,-1,8,7,-6,-5,9,0,-12}){
                if(ReaderScrollControls.manualMovement(true,false,dy,1))hidden=dy>0;
                yes(ReaderScrollControls.visible(hidePlay,hidden)==(!hidePlay||!hidden),"independent play");checks++;
                yes(ReaderScrollControls.visible(hideSleep,hidden)==(!hideSleep||!hidden),"independent sleep");checks++;
                yes(!ReaderScrollControls.manualMovement(false,false,dy,1),"automatic movement ignored");checks++;
                yes(!ReaderScrollControls.manualMovement(true,true,dy,1),"position restore ignored");checks++;
                yes(ReaderScrollControls.manualMovement(true,false,dy,1)==(Math.abs(dy)>1),"direction threshold");checks++;
            }
            yes(!hidden&&ReaderScrollControls.visible(hidePlay,hidden)&&ReaderScrollControls.visible(hideSleep,hidden),"reverse scroll restores");checks++;
        }
        yes(!ReaderScrollControls.HIDE_PLAY.equals(ReaderScrollControls.HIDE_SLEEP),"independent persistent keys");checks++;
        yes(ReaderScrollControls.manualMovement(true,false,Integer.MIN_VALUE,1),"no signed overflow");checks++;
        System.out.println("PASS: "+checks+" scroll visibility, four preference combinations, restoration, automatic scroll and independent keys (JVM)");
    }
}
