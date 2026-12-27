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
    private Pointer shortDecoder;
    private final Function result, partial, finish;

    KoreanSpeech(Path config,Set<String> names) throws Exception { this(config,names,Set.of()); }

    KoreanSpeech(Path config,Set<String> names,Set<String> fragments) throws Exception {
        Path file=ModelFiles.prepare(config.toAbsolutePath());
        Path cwd=Path.of("").toAbsolutePath();
        // The official launcher starts in gameDir. Relative paths also work with Korean Windows usernames.
        if (file.startsWith(cwd)) file=cwd.relativize(file);
        LibVosk.vosk_set_log_level(-1);
        model=new Model(file.toString());
        try {
            var vocabulary=new TreeSet<String>();
            var library=NativeLibrary.getInstance(Platform.isWindows()?"libvosk":"vosk",
                    Collections.singletonMap(Library.OPTION_CLASSLOADER, LibVosk.class.getClassLoader()));
            var find=library.getFunction("vosk_model_find_word");
            var known=new HashMap<String,Boolean>();
            java.util.function.Predicate<String> inModel=word->known.computeIfAbsent(word,
                w->find.invokeInt(new Object[]{model.getPointer(),utf8(w)})>=0);
            result=library.getFunction("vosk_recognizer_result");
            partial=library.getFunction("vosk_recognizer_partial_result");
            finish=library.getFunction("vosk_recognizer_final_result");
            for (String word:names) add(vocabulary,inModel,word);
            // Only add fragments already known as whole words in the acoustic model.
            // Do not segment thousands of arbitrary fragments into meaningless syllables.
            for(String fragment:fragments) if(inModel.test(fragment)) vocabulary.add(fragment);
            if (vocabulary.isEmpty()) throw new IOException("한국어 블록 사전이 비어 있습니다.");
            // Give normal conversation and confusable non-commands paths in the decoder grammar.
            for (var word:List.of("재시작","삭제","안녕하세요","여기","저기","좋아","뭐야","아니","맞아","그래",
                    "지금","네","어","음","있다","있어","있네","없네","없다","없는데","찾았다","보여",
                    "보이네","많네","많아","너무","별로","돌아","돌아서","가자","철수","철학","처리"))
                add(vocabulary,inModel,word);
            for(String word:Names.NO_TARGET_WORDS) {
                add(vocabulary,inModel,word);
                for(String particle:Names.ENDINGS)
                    if(inModel.test(word+particle)) vocabulary.add(word+particle);
            }
            for (String particle:Names.ENDINGS) if (inModel.test(particle)) vocabulary.add(particle);
            for (String word:names) if (Names.category(word) || word.length()<=3) {
                for (String particle:Names.ENDINGS) {
                    if (inModel.test(word+particle)) vocabulary.add(word+particle);
                    if (List.of("이","가","은","는","이랑","과","랑","도","만").contains(particle))
                        add(vocabulary,inModel,word+" "+particle);
                }
            }
            for (var phrase:List.of("돌아 가 자","돌아 가자","철수 가","돌 블록","철이 있네","조약돌 이 많네",
                    "돌이 너무 많아","흙 뭐야","흙이 있네","흙 블록","흑","흑 뭐야","흑이 있네","흑 블록","잔디","잔디가 많네","횃불","횃불이 있네","상자","상자가 있네","사암","사암이 있네","테라코타","테라코타가 많네","심층","심층암","심층암이 많네","낙엽","낙엽이 많네","나뭇잎","나뭇잎이 많네","잎이 있네","참나무 가 보여","광석 이 별로 없네","철 광석 이랑 석탄 광석"))
                add(vocabulary,inModel,phrase);
            for (var metal:List.of("철","석탄","구리","금","다이아몬드","에메랄드","청금석","레드스톤")) {
                add(vocabulary,inModel,metal+" 광석");
                add(vocabulary,inModel,"심층암 "+metal+" 광석");
            }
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
    private static void add(Set<String> vocabulary,java.util.function.Predicate<String> inModel,String phrase) {
        var parts=new StringJoiner(" ");
        for (String word:phrase.split(" ")) {
            String segment=segment(word,inModel);
            if (segment==null) return;
            parts.add(segment);
        }
        vocabulary.add(parts.toString());
    }

    private static String segment(String word,java.util.function.Predicate<String> inModel) {
        String[] parts=new String[word.length()+1];
        parts[word.length()]="";
        for (int i=word.length()-1;i>=0;i--) {
            for (int j=word.length();j>i;j--) {
                if (parts[j]==null) continue;
                String token=word.substring(i,j);
                if (inModel.test(token)) {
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
    String finish() { return finish.invokePointer(new Object[]{decoder}).getString(0,"UTF-8"); }
    String partial() { return partial.invokePointer(new Object[]{decoder}).getString(0,"UTF-8"); }
    void reset() { LibVosk.vosk_recognizer_reset(decoder); }
    /** Short decoder: shares the acoustic Model between diagnostic and guarded live recognition. */
    void prepareShortLab() throws IOException {
        if(shortDecoder!=null)return;
        var library=NativeLibrary.getInstance(Platform.isWindows()?"libvosk":"vosk",
                Collections.singletonMap(Library.OPTION_CLASSLOADER,LibVosk.class.getClassLoader()));
        var find=library.getFunction("vosk_model_find_word");
        var grammar=new TreeSet<String>();
        for(String word:ShortLabDecision.VOCABULARY)
            if(find.invokeInt(new Object[]{model.getPointer(),utf8(word)})>=0)grammar.add(word);
        if(grammar.isEmpty())throw new IOException("단음절 테스트 사전 없음");
        shortDecoder=library.getFunction("vosk_recognizer_new_grm").invokePointer(
                new Object[]{model.getPointer(),16000f,utf8(new Gson().toJson(grammar))});
        if(shortDecoder==null)throw new IOException("단음절 테스트 초기화 실패");
        LibVosk.vosk_recognizer_set_words(shortDecoder,true);
    }

    String shortLab(float[] clip) {
        if(shortDecoder==null)throw new IllegalStateException("short lab not ready");
        byte[] pcm=new byte[(clip.length+4800)*2];
        for(int i=0;i<clip.length;i++){
            int sample=Math.max(-32768,Math.min(32767,Math.round(clip[i]*32768f)));
            pcm[i*2]=(byte)sample;
            pcm[i*2+1]=(byte)(sample>>8);
        }
        LibVosk.vosk_recognizer_reset(shortDecoder);
        try{
            boolean complete=LibVosk.vosk_recognizer_accept_waveform(shortDecoder,pcm,pcm.length);
            return (complete?result:finish).invokePointer(new Object[]{shortDecoder}).getString(0,"UTF-8");
        }finally{LibVosk.vosk_recognizer_reset(shortDecoder);}
    }
    @Override public void close() {
        if(shortDecoder!=null)LibVosk.vosk_recognizer_free(shortDecoder);
        LibVosk.vosk_recognizer_free(decoder); model.close();
    }
}
