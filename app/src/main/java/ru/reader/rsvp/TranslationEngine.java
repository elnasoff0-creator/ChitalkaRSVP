package ru.reader.rsvp;

interface TranslationEngine {
    String translate(String text,String source,String target,java.util.function.BooleanSupplier cancelled)throws Exception;
    int maxChars();
}
