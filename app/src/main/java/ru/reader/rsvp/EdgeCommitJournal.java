package ru.reader.rsvp;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import org.json.JSONObject;

/** Append-only durable identities of committed audio, independent of lazy/UI index. */
final class EdgeCommitJournal {
    private static File file(File dir){return new File(dir,"committed_clips.log");}
    static synchronized void record(File dir,int start,int end,String key){
        if(start<0||end<=start||!key.matches("[a-f0-9]{64}"))return;
        try(FileOutputStream out=new FileOutputStream(file(dir),true)){
            // Leading newline isolates a truncated last record after process death.
            String row="\n"+new JSONObject().put("start",start).put("end",end).put("key",key)+"\n";
            out.write(row.getBytes(StandardCharsets.UTF_8));out.getFD().sync();
        }catch(Exception e){if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_SAVE","JOURNAL_FAILED "+e.getClass().getSimpleName());}
    }
    static synchronized ArrayList<JSONObject> rows(File dir){
        ArrayList<JSONObject> result=new ArrayList<>();
        File f=file(dir);if(!f.isFile())return result;
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(f),StandardCharsets.UTF_8))){
            String line;while((line=in.readLine())!=null){
                if(line.isEmpty()||line.length()>512)continue;
                try{result.add(new JSONObject(line));}catch(Exception partial){}
            }
        }catch(IOException e){if(ReaderDiagnosticLog.enabled())ReaderDiagnosticLog.event("EDGE_SAVE","JOURNAL_READ_FAILED");}
        return result;
    }
}
