package ru.reader.rsvp;

import android.content.SharedPreferences;

/** Independent RSVP appearance; snapshot the previous paused-word styling exactly once. */
final class RsvpAppearance {
    static final String WORD_TEXT="rsvp_word_text",WORD_BG="rsvp_word_background",PAUSE_TEXT="rsvp_pause_text",PAUSE_BG="rsvp_pause_background",PAUSE_OPACITY="rsvp_pause_opacity",PAUSE_SCALE="rsvp_pause_scale";
    static void migrate(SharedPreferences p){
        if(p.getBoolean("rsvp_appearance_v207",false))return;
        SharedPreferences.Editor e=p.edit();
        if(!p.contains(PAUSE_TEXT))e.putInt(PAUSE_TEXT,p.getInt("normal_select_text",0xff915439));
        if(!p.contains(PAUSE_BG))e.putInt(PAUSE_BG,0xffffc94e);
        if(!p.contains(PAUSE_OPACITY))e.putInt(PAUSE_OPACITY,40);
        if(!p.contains(PAUSE_SCALE))e.putInt(PAUSE_SCALE,p.getInt("normal_select_scale",110));
        e.putBoolean("rsvp_appearance_v207",true).apply();
    }
    final int wordText,wordBg,pauseText,pauseBg,pauseOpacity,pauseScale;
    RsvpAppearance(SharedPreferences p){
        migrate(p);
        wordText=p.getInt(WORD_TEXT,0);wordBg=p.getInt(WORD_BG,0);
        pauseText=p.getInt(PAUSE_TEXT,0xff915439);pauseBg=p.getInt(PAUSE_BG,0xffffc94e);
        pauseOpacity=Math.max(0,Math.min(100,p.getInt(PAUSE_OPACITY,40)));
        pauseScale=Math.max(100,Math.min(180,p.getInt(PAUSE_SCALE,110)));
    }
    @Override public boolean equals(Object other){
        if(!(other instanceof RsvpAppearance))return false;
        RsvpAppearance a=(RsvpAppearance)other;
        return wordText==a.wordText&&wordBg==a.wordBg&&pauseText==a.pauseText&&pauseBg==a.pauseBg&&pauseOpacity==a.pauseOpacity&&pauseScale==a.pauseScale;
    }
    @Override public int hashCode(){return java.util.Arrays.hashCode(new int[]{wordText,wordBg,pauseText,pauseBg,pauseOpacity,pauseScale});}
}
