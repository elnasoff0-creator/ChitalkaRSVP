package ru.reader.rsvp;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Stable IDs; old preferences never lose new actions or reorder existing ones. */
final class SelectionMenuStore {
    static final String KEY="selection_menu_v213";
    static final String[] IDS={"color","copy","note","dictionary","bookmark","quote","translate","speak"};
    static final String[] NAMES={"Цвет","Копировать","Заметка","Словарь","Закладка","Цитата","Перевести","Озвучить"};
    static final int[] ICONS={R.drawable.ic_reader_selection_color,R.drawable.ic_reader_selection_copy,R.drawable.ic_reader_selection_note,R.drawable.ic_reader_selection_dictionary,R.drawable.ic_bookmark,R.drawable.ic_reader_quote,R.drawable.ic_translate,R.drawable.ic_reader_selection_speak};
    static final class Item { final int id; boolean enabled; Item(int id,boolean enabled){this.id=id;this.enabled=enabled;} }
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("reader",0);}
    static ArrayList<Item> decode(String value){
        ArrayList<Item> out=new ArrayList<>();HashSet<Integer> seen=new HashSet<>();
        for(String row:value.split(",")){
            String[] parts=row.split(":",-1);if(parts.length!=2||!(parts[1].equals("0")||parts[1].equals("1")))continue;
            for(int i=0;i<IDS.length;i++)if(IDS[i].equals(parts[0])&&seen.add(i)){out.add(new Item(i,parts[1].equals("1")));break;}
        }
        for(int i=0;i<IDS.length;i++)if(seen.add(i))out.add(new Item(i,true));return out;
    }
    static String encode(List<Item> items){StringBuilder s=new StringBuilder();for(Item item:items){if(s.length()>0)s.append(',');s.append(IDS[item.id]).append(':').append(item.enabled?'1':'0');}return s.toString();}
    static ArrayList<Item> load(Context c){return decode(prefs(c).getString(KEY,""));}
    static void save(Context c,List<Item> items){prefs(c).edit().putString(KEY,encode(items)).apply();}
}
