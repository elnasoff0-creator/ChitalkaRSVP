package ru.reader.rsvp;

/** Independent bottom-button visibility for manual vertical browsing in ReaderActivity. */
final class ReaderScrollControls {
    static final String HIDE_PLAY="reader_hide_play_on_scroll";
    static final String HIDE_SLEEP="reader_hide_sleep_on_scroll";
    private ReaderScrollControls(){}
    static boolean manualMovement(boolean manual,boolean restoring,int dy,int threshold){
        return manual&&!restoring&&Math.abs((long)dy)>threshold;
    }
    static boolean visible(boolean hideOnScroll,boolean scrollHidden){
        return !hideOnScroll||!scrollHidden;
    }
}
