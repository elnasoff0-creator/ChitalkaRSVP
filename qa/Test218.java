package ru.reader.rsvp;
import java.io.*;
public final class Test218 {
  static int checks;
  static void yes(boolean condition,String name){checks++;if(!condition)throw new AssertionError(name);}
  public static void main(String[] args)throws Exception{
    for(int i=0;i<=99;i++){int weight=ReaderFontWeight.fromStep(i);yes(ReaderFontWeight.toStep(weight)==i,"roundtrip "+i);yes(ReaderFontWeight.label(weight)==i+1,"label "+i);}
    yes(ReaderFontWeight.normalize(-10)==0,"invalid");yes(ReaderFontWeight.normalize(1)==1,"min");yes(ReaderFontWeight.normalize(1234)==1000,"max");
    yes(ReaderFontWeight.fromStep(0)==1&&ReaderFontWeight.fromStep(99)==1000,"full range");
    yes(ReaderFontWeight.normalize(50)==50&&ReaderFontWeight.normalize(400)==400,"old stored weight preserved");
    for(int state=0;state<=2;state++)for(boolean saved:new boolean[]{false,true})for(boolean trim:new boolean[]{false,true}){
      yes(EdgeReadestPolicy.sentenceLayout(state,saved)==(state==0||saved),"archive routing");
      yes(EdgeReadestPolicy.playbackMode(trim)==(trim?2:1),"trim independent");
    }
    File f=File.createTempFile("fvar-test",".ttf");try(RandomAccessFile out=new RandomAccessFile(f,"rw")){
      out.writeInt(0x00010000);out.writeShort(1);out.writeShort(0);out.writeShort(0);out.writeShort(0);
      out.writeInt(0x66766172);out.writeInt(0);out.writeInt(28);out.writeInt(36);
      out.writeInt(0x00010000);out.writeShort(16);out.writeShort(2);out.writeShort(1);out.writeShort(20);out.writeShort(0);out.writeShort(8);
      out.writeInt(0x77676874);out.writeInt(100<<16);out.writeInt(400<<16);out.writeInt(900<<16);out.writeShort(0);out.writeShort(256);
      yes(ReaderFontWeight.axisValue(f,50)==100f,"real minimum");yes(ReaderFontWeight.axisValue(f,450)==450f,"variable weight");yes(ReaderFontWeight.axisValue(f,1000)==900f,"real maximum");
      out.setLength(30);yes(Float.isNaN(ReaderFontWeight.axisValue(f,50)),"truncated axis");
    }finally{f.delete();}
    System.out.println("PASS: "+checks+" v218 weight/variable-axis/routing checks");
  }
}
