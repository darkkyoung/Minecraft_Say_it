package com.darkkyoung.sayit;

import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/** Local second opinion. Vosk keeps ownership of the live stream and ordinary block matching. */
final class SenseVoiceAssist implements AutoCloseable {
    private final OfflineRecognizer recognizer;

    static boolean supported() {
        String os=System.getProperty("os.name","").toLowerCase(Locale.ROOT);
        String arch=System.getProperty("os.arch","").toLowerCase(Locale.ROOT);
        return (os.startsWith("win") || os.equals("linux")) && (arch.equals("amd64") || arch.equals("x86_64"));
    }

    static SenseVoiceAssist open(Path config,BooleanSupplier active) throws Exception {
        if(!supported()) throw new IllegalStateException("SenseVoice assist requires Windows or Linux x64");
        return new SenseVoiceAssist(SenseVoiceModel.prepare(config,active));
    }

    private SenseVoiceAssist(Path root) {
        var sense=OfflineSenseVoiceModelConfig.builder().setModel(root.resolve(SenseVoiceModel.MODEL).toString())
            .setLanguage("ko").setInverseTextNormalization(false).build();
        var model=OfflineModelConfig.builder().setSenseVoice(sense).setTokens(root.resolve(SenseVoiceModel.TOKENS).toString())
            .setNumThreads(2).setDebug(false).build();
        recognizer=new OfflineRecognizer(OfflineRecognizerConfig.builder().setOfflineModelConfig(model).build());
    }

    String transcribe(float[] speech) { return speechText(transcribeSpeech(speech),"speech"); }

    String transcribeSpeech(float[] speech) {
        var stream=recognizer.createStream();
        try {
            stream.acceptWaveform(speech,16000);
            recognizer.decode(stream);
            var result=recognizer.getResult(stream);
            return isSpeech(result.getEvent()) && result.getText()!=null?result.getText().strip():"";
        } finally { stream.release(); }
    }

    private static boolean isSpeech(String event) {
        return "speech".equalsIgnoreCase(event) || "<|speech|>".equalsIgnoreCase(event);
    }

    static String speechText(String text,String event) {
        // Recognize only the isolated dirt syllable. Other words, events, and guesses cannot erase anything here.
        if(!isSpeech(event))
            return "";
        text=text==null?"":text.strip();
        return text.equals("흙") || text.equals("흑") ? text : "";
    }

    @Override public void close() { recognizer.release(); }
}
