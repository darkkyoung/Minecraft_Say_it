package com.darkkyoung.sayit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

final class VoicePreference {
    private static final String FILE="voice-model.txt";
    static boolean load(Path config,boolean supported) {
        if(!supported) return false;
        try { return !Files.readString(config.resolve(FILE),StandardCharsets.UTF_8).strip().equals("vosk"); }
        catch(IOException ex) { return true; }
    }
    static void save(Path config,boolean hybrid) throws IOException {
        Files.createDirectories(config);
        Path staged=Files.createTempFile(config,"voice-model-",".tmp");
        try {
            Files.writeString(staged,hybrid?"hybrid\n":"vosk\n",StandardCharsets.UTF_8);
            try { Files.move(staged,config.resolve(FILE),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch(AtomicMoveNotSupportedException ex) { Files.move(staged,config.resolve(FILE),StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(staged); }
    }
}
