package ru.reader.rsvp;
import android.content.Context;
import android.os.SystemClock;
public class SleepClockTest {
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args){
        Context ctx=new Context();
        PlaybackSleepCountdown tts=new PlaybackSleepCountdown(ctx,PlaybackSleepCountdown.TTS_KEY);
        PlaybackSleepCountdown audio=new PlaybackSleepCountdown(ctx,PlaybackSleepCountdown.AUDIOBOOK_KEY);
        tts.setMinutes(1);audio.setMinutes(5);
        SystemClock.advance(3600000);
        check(tts.remainingMillis()==60000,"should not run without play");
        tts.tick(true);SystemClock.advance(10000);tts.tick(true);
        check(tts.remainingMillis()==50000,"10s actual TTS listening");
        check(audio.remainingMillis()==300000,"audiobook timer independent");
        tts.freeze();SystemClock.advance(90000);
        check(tts.remainingMillis()==50000,"pause preserves remaining time");
        PlaybackSleepCountdown restored=new PlaybackSleepCountdown(ctx,PlaybackSleepCountdown.TTS_KEY);
        check(restored.remainingMillis()==50000,"persist across service switching");
        restored.tick(true);SystemClock.advance(50000);
        check(restored.tick(true),"should expire after 50s audible");
        check(!restored.tick(true),"no repeated expiration");
        check(audio.remainingMillis()==300000,"audiobook still untouched");
        audio.tick(true);SystemClock.advance(2500);audio.tick(true);
        check(audio.remainingMillis()==297500,"audiobook independent playback");
        audio.tick(false);SystemClock.advance(999999);audio.tick(false);
        check(audio.remainingMillis()==297500,"no background countdown");
        PlaybackSleepCountdown reader=new PlaybackSleepCountdown(ctx,PlaybackSleepCountdown.READER_KEY);
        reader.setMinutes(3);reader.tick(true);SystemClock.advance(1733);reader.tick(true);
        check(reader.remainingMillis()==178267,"exact reader elapsed time");
        reader.freeze();long left=reader.remainingMillis();restored.setRemainingMillis(left);reader.setRemainingMillis(0);
        check(reader.remainingMillis()==0&&restored.remainingMillis()==178267,"reader to TTS exact handoff");
        SystemClock.advance(8000);check(restored.remainingMillis()==178267,"preparation is not counted");
        restored.tick(true);SystemClock.advance(2267);restored.freeze();
        reader.setRemainingMillis(restored.remainingMillis());restored.setRemainingMillis(0);
        check(reader.remainingMillis()==176000&&restored.remainingMillis()==0,"TTS to reader exact handoff");
        reader.tick(true);SystemClock.advance(176000);check(reader.tick(false),"expiration at pause boundary");
        check(!reader.tick(true),"reader expiration one shot");
        check(audio.remainingMillis()==297500,"third domain does not modify audiobook timer");
        System.out.println("PASS: three independent sleep clocks, exact handoff, play-only, pause, restore, expiration");
    }
}
