package uz.karnod.shashka;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** A separate speech engine and voice for each language: 0 Russian, 1 Uzbek. */
class Speaker {
    private static final Locale[] LOCALES = {new Locale("ru", "RU"), new Locale("uz", "UZ")};

    private static final class Channel {
        TextToSpeech tts;
        String engine = "", voice = "", pending;
        float rate = 1f;
        boolean ready, closed;
    }

    private final Context context;
    private final Channel[] channels = new Channel[2];

    Speaker(Context context) {
        this.context = context.getApplicationContext();
    }

    /** An empty engine or voice means the phone's default. */
    void configure(int lang, String engine, String voice, float rate) {
        Channel c = channels[lang];
        if (c != null && c.engine.equals(engine)) {
            c.voice = voice;
            c.rate = rate;
            if (c.ready) apply(c, lang);
            return;
        }
        if (c != null) close(c);
        final Channel next = new Channel();
        next.engine = engine;
        next.voice = voice;
        next.rate = rate;
        channels[lang] = next;
        TextToSpeech.OnInitListener listener = status -> {
            if (status != TextToSpeech.SUCCESS || next.closed || next.tts == null) return;
            next.ready = true;
            apply(next, lang);
            if (next.pending != null) say(lang, next.pending);
            next.pending = null;
        };
        next.tts = engine.isEmpty() ? new TextToSpeech(context, listener)
                : new TextToSpeech(context, listener, engine);
    }

    private void apply(Channel c, int lang) {
        try {
            c.tts.setSpeechRate(c.rate);
            // Without an Uzbek voice, a Turkish one reads Uzbek Latin text reasonably well.
            if (c.tts.setLanguage(LOCALES[lang]) < TextToSpeech.LANG_AVAILABLE && lang == 1) {
                c.tts.setLanguage(new Locale("tr", "TR"));
            }
            if (c.voice.isEmpty()) return;
            Set<Voice> all = c.tts.getVoices();
            if (all != null) {
                for (Voice v : all) if (v.getName().equals(c.voice)) c.tts.setVoice(v);
            }
        } catch (RuntimeException ignored) {
            // Some speech engines fail on voice queries.
        }
    }

    /** Voices of the language; every voice of the engine when it has none for the language. */
    List<Voice> voices(int lang) {
        List<Voice> own = new ArrayList<>(), any = new ArrayList<>();
        Channel c = channels[lang];
        if (c == null || !c.ready) return own;
        try {
            Set<Voice> all = c.tts.getVoices();
            if (all != null) {
                for (Voice v : all) {
                    Set<String> features = v.getFeatures();
                    if (features != null && features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
                    any.add(v);
                    String code = v.getLocale().getLanguage();
                    if (code.equals(LOCALES[lang].getLanguage()) || (lang == 1 && code.equals("uzb"))) own.add(v);
                }
            }
        } catch (RuntimeException ignored) {
            // Some speech engines fail to list voices.
        }
        List<Voice> result = own.isEmpty() ? any : own;
        Collections.sort(result, Comparator.comparing(Voice::getName));
        return result;
    }

    List<TextToSpeech.EngineInfo> engines() {
        for (Channel c : channels) {
            if (c != null && c.ready) return c.tts.getEngines();
        }
        return new ArrayList<>();
    }

    /** Stops whatever is being said and says the text. */
    void say(int lang, String text) {
        stop();
        Channel c = channels[lang];
        if (c == null) return;
        if (!c.ready) c.pending = text;
        else c.tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "shashka");
    }

    void stop() {
        for (Channel c : channels) {
            if (c == null) continue;
            c.pending = null;
            if (c.ready) c.tts.stop();
        }
    }

    private void close(Channel c) {
        c.closed = true;
        c.ready = false;
        if (c.tts != null) c.tts.shutdown();
    }

    void shutdown() {
        for (Channel c : channels) if (c != null) close(c);
    }
}
