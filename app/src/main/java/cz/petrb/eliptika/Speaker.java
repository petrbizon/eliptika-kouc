package cz.petrb.eliptika;

import android.content.Context;
import android.media.AudioAttributes;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/** Tenký obal nad Android TTS s českým hlasem. */
public class Speaker implements TextToSpeech.OnInitListener {

    private final TextToSpeech tts;
    private boolean ready = false;
    private String problem = null;

    public Speaker(Context ctx) {
        tts = new TextToSpeech(ctx.getApplicationContext(), this);
    }

    @Override
    public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS) {
            problem = "Převod textu na řeč se nepodařilo spustit.";
            return;
        }
        int r = tts.setLanguage(Locale.forLanguageTag("cs-CZ"));
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            problem = "Chybí český hlas. Nastavení → Systém → Jazyky → Výstup převodu textu na řeč → stáhnout češtinu.";
        }
        // Navigační kategorie: hudba se při hlášení ztiší, ale nevypne.
        tts.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build());
        tts.setSpeechRate(1.05f);
        ready = true;
    }

    /** Problém s TTS, nebo null když je vše v pořádku. */
    public String getProblem() {
        return problem;
    }

    /** Důležité hlášení – zařadí se do fronty a zazní vždy. */
    public void say(String text) {
        if (ready && text != null && !text.isEmpty()) {
            tts.speak(text, TextToSpeech.QUEUE_ADD, null, "m" + System.nanoTime());
        }
    }

    /** Méně důležité hlášení – zazní jen tehdy, když zrovna nic jiného nemluví. */
    public void sayIfQuiet(String text) {
        if (ready && !tts.isSpeaking()) {
            say(text);
        }
    }

    public void shutdown() {
        tts.stop();
        tts.shutdown();
    }
}
