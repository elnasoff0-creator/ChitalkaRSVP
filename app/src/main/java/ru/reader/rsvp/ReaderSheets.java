package ru.reader.rsvp;

import android.app.Activity;
import android.view.View;

/** Stable action identities; visibility and presentation order do not affect routing. */
final class ReaderSheets {
    enum Action {
        SEARCH("Поиск по книге",R.drawable.ic_search), NOTES("Все заметки",R.drawable.ic_reader_selection_note),
        BOOKMARKS("Все закладки",R.drawable.ic_bookmark), QUOTES("Все цитаты",R.drawable.ic_reader_quote), IMAGES("Изображения",R.drawable.ic_drawer_comic),
        VOICE("Голос озвучки",R.drawable.ic_tts_engine), TRANSLATE("Перевод",R.drawable.ic_translate),
        DOWNLOAD("Загрузка озвучки",R.drawable.ic_downloads), DICTIONARY("Словарь TTS",R.drawable.ic_edge_dictionary),
        SAVE("Сохранить локально",R.drawable.ic_save_local),
        FULLSCREEN("Полноэкранный режим",R.drawable.ic_reader_fullscreen);
        final String label;final int icon;Action(String label,int icon){this.label=label;this.icon=icon;}
    }
    interface ActionChoice {void select(Action action);}
    private ReaderSheets(){}
    static void modes(Activity owner,int mode,UiNavigationSheet.IndexChoice selected){UiNavigationSheet.showModes(owner,mode,selected);}
    static Action[] actions(boolean tts,boolean temporary,boolean pages){
        java.util.ArrayList<Action> items=new java.util.ArrayList<>();
        for(Action a:Action.values()){if(a==Action.VOICE&&!tts||a==Action.SAVE&&!temporary||a==Action.FULLSCREEN&&(!pages||tts))continue;items.add(a);}
        return items.toArray(new Action[0]);
    }
    static void overflow(Activity owner,View anchor,boolean tts,boolean temporary,boolean pages,boolean fullscreen,int notes,int bookmarks,int quotes,java.util.function.IntSupplier images,ActionChoice selected){
        Action[] items=actions(tts,temporary,pages);String[] labels=new String[items.length];int[] icons=new int[items.length];
        java.util.function.IntSupplier[] counts=new java.util.function.IntSupplier[items.length];
        for(int i=0;i<items.length;i++){switch(items[i]){case NOTES:counts[i]=()->notes;break;case BOOKMARKS:counts[i]=()->bookmarks;break;case QUOTES:counts[i]=()->quotes;break;case IMAGES:counts[i]=images;break;default:break;}boolean exit=items[i]==Action.FULLSCREEN&&fullscreen;labels[i]=exit?"Выйти из полноэкранного режима":items[i].label;icons[i]=exit?R.drawable.ic_reader_fullscreen_exit:items[i].icon;}
        UiNavigationSheet.showActions(owner,anchor,"Дополнительно",labels,icons,counts,i->selected.select(items[i]));
    }
}
