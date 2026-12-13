package com.darkkyoung.sayit;

import com.google.gson.Gson;
import com.sun.jna.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import org.vosk.*;

final class KoreanSpeech implements AutoCloseable {
    private final Model model;
    private final Pointer decoder;
    private final Function result, partial;

    KoreanSpeech(Path config,Set<String> names) throws Exception {
        Path file=ModelFiles.prepare(config.toAbsolutePath());
        Path cwd=Path.of("").toAbsolutePath();
        // The official launcher starts in gameDir. Relative paths also work with Korean Windows usernames.
        if (file.startsWith(cwd)) file=cwd.relativize(file);
        LibVosk.vosk_set_log_level(-1);
        model=new Model(file.toString());
        try {
            var vocabulary=new ArrayList<String>();
            var library=NativeLibrary.getInstance(Platform.isWindows()?"libvosk":"vosk",
                    Collections.singletonMap(Library.OPTION_CLASSLOADER, LibVosk.class.getClassLoader()));
            var find=library.getFunction("vosk_model_find_word");
            result=library.getFunction("vosk_recognizer_result");
            partial=library.getFunction("vosk_recognizer_partial_result");
            for (String word:names) {
                String phrase=segment(word,model,find);
                if (phrase!=null) vocabulary.add(phrase);
            }
            if (vocabulary.isEmpty()) throw new IOException("한국어 블록 사전이 비어 있습니다.");
            // Also give common non-commands an acoustic alternative.
            vocabulary.addAll(List.of("삭제","안녕하세요","여기","저기","좋아","뭐야","아니","맞아","그래","지금","네","어","음","블록"));
            decoder=library.getFunction("vosk_recognizer_new_grm").invokePointer(
                new Object[]{model.getPointer(),16000f,utf8(new Gson().toJson(vocabulary))});
            if (decoder==null) throw new IOException("인식기 초기화 실패");
            LibVosk.vosk_recognizer_set_words(decoder,true);
        } catch (Exception | LinkageError e) {
            model.close();
            throw e;
        }
    }

    // Vosk always expects UTF-8. JNA may default to a Windows ANSI code page.
    // Keep the setting local to these calls so other mods retain their encoding.
    private static byte[] utf8(String value) {
        return (value+"\0").getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    // Korean compounds often span multiple tokens in Vosk. Prefer longer known tokens.
    private static String segment(String word,Model model,Function find) {
        String[] parts=new String[word.length()+1];
        parts[word.length()]="";
        for (int i=word.length()-1;i>=0;i--) {
            for (int j=word.length();j>i;j--) {
                if (parts[j]==null) continue;
                String token=word.substring(i,j);
                if (find.invokeInt(new Object[]{model.getPointer(),utf8(token)})>=0) {
                    parts[i]=token+(parts[j].isEmpty()?"":" "+parts[j]);
                    break;
                }
            }
        }
        return parts[0];
    }
    String accept(byte[] pcm,int size) {
        if (!LibVosk.vosk_recognizer_accept_waveform(decoder,pcm,size)) return null;
        return result.invokePointer(new Object[]{decoder}).getString(0,"UTF-8");
    }
    String partial() { return partial.invokePointer(new Object[]{decoder}).getString(0,"UTF-8"); }
    void reset() { LibVosk.vosk_recognizer_reset(decoder); }
    @Override public void close() { LibVosk.vosk_recognizer_free(decoder); model.close(); }
}
