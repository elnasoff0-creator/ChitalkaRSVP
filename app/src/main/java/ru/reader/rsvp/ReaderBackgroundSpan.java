package ru.reader.rsvp;

import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.UpdateAppearance;

/** Marker for a baseline-bounded background drawn by ReaderHighlightTextView. */
final class ReaderBackgroundSpan extends CharacterStyle implements UpdateAppearance {
    final int color;
    ReaderBackgroundSpan(int color){this.color=color;}
    @Override public void updateDrawState(TextPaint paint){ /* Canvas owns the background. */ }
}
