package ru.reader.rsvp;

import android.app.Activity;
import android.view.View;

/** Stable action identities; visibility and presentation order do not affect routing. */
final class ReaderSheets {
    enum Action {
        SEARCH("Поиск по книге",R.drawable.ic_search), NOTES("Все заметки",R.drawable.ic_reader_selection_note),
        BOOKMARKS("Все закладки",R.drawable.ic_bookmark), QUOTES("Все цитаты",R.drawable.ic_reader_quote),
        VOICE("Голос озвучки",R.drawable.ic_tts_engine), TRANSLATE("Перевод",R.drawable.ic_translate),
        DOWNLOAD("Загрузка озвучки",R.drawable.ic_downloads), DICTIONARY("Словарь TTS",R.drawable.ic_edge_dictionary),
        SAVE("Сохранить локально",R.drawable.ic_save_local);
        final String label;final int icon;Action(String label,int icon){this.label=label;this.icon=icon;}
    }
    interface ActionChoice {void select(Action action);}
    private ReaderSheets(){}
    static void modes(Activity owner,int mode,UiNavigationSheet.IndexChoice selected){UiNavigationSheet.showModes(owner,mode,selected);}
    static Action[] actions(boolean tts,boolean temporary){
        java.util.ArrayList<Action> items=new java.util.ArrayList<>();
        for(Action a:Action.values()){if(a==Action.VOICE&&!tts||a==Action.SAVE&&!temporary)continue;items.add(a);}
        return items.toArray(new Action[0]);
    }
    static void overflow(Activity owner,View anchor,boolean tts,boolean temporary,ActionChoice selected){
        Action[] items=actions(tts,temporary);String[] labels=new String[items.length];int[] icons=new int[items.length];
        for(int i=0;i<items.length;i++){labels[i]=items[i].label;icons[i]=items[i].icon;}
        UiNavigationSheet.showActions(owner,anchor,"Дополнительно",labels,icons,i->selected.select(items[i]));
    }
}
