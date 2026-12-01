package ru.reader.rsvp;

import android.app.Activity;

/** Single navigation-sheet facade for every ReaderActivity mode.
 * Uses one animation/gesture implementation, never an AlertDialog fallback.
 */
final class ReaderSheets {
    private ReaderSheets(){}
    static void modes(Activity owner,int mode,UiNavigationSheet.IndexChoice selected){
        UiNavigationSheet.showModes(owner,mode,selected);
    }
    static void overflow(Activity owner,boolean tts,UiNavigationSheet.IndexChoice selected){overflow(owner,tts,false,selected);}
    static void overflow(Activity owner,boolean tts,boolean temporary,UiNavigationSheet.IndexChoice selected){
        String[] labels=tts
            ?new String[]{"Все заметки","Все закладки","Все цитаты","Голос озвучки","Загрузка озвучки","Словарь TTS","Поиск по книге"}
            :new String[]{"Все заметки","Все закладки","Все цитаты","Загрузка озвучки","Словарь TTS","Поиск по книге"};
        int[] icons=tts
            ?new int[]{R.drawable.ic_reader_selection_note,R.drawable.ic_bookmark,R.drawable.ic_reader_quote,R.drawable.ic_tts_engine,R.drawable.ic_downloads,R.drawable.ic_edge_dictionary,R.drawable.ic_search}
            :new int[]{R.drawable.ic_reader_selection_note,R.drawable.ic_bookmark,R.drawable.ic_reader_quote,R.drawable.ic_downloads,R.drawable.ic_edge_dictionary,R.drawable.ic_search};
        if(temporary){labels=java.util.Arrays.copyOf(labels,labels.length+1);labels[labels.length-1]="Сохранить локально";icons=java.util.Arrays.copyOf(icons,icons.length+1);icons[icons.length-1]=R.drawable.ic_save_local;}
        labels=java.util.Arrays.copyOf(labels,labels.length+1);labels[labels.length-1]="Перевод";
        icons=java.util.Arrays.copyOf(icons,icons.length+1);icons[icons.length-1]=R.drawable.ic_translate;
        UiNavigationSheet.showActions(owner,"Дополнительно",labels,icons,selected);
    }
}
