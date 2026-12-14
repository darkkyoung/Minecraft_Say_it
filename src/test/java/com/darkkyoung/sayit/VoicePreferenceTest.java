package com.darkkyoung.sayit;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class VoicePreferenceTest {
    @TempDir Path config;
    @Test void defaultsToHybridOnlyOnSupportedPlatforms() {
        assertTrue(VoicePreference.load(config,true));
        assertFalse(VoicePreference.load(config,false));
    }
    @Test void persistsSensitivityAcrossRestarts() throws Exception {
        assertEquals(Names.Sensitivity.HIGH,VoicePreference.loadSensitivity(config));
        for(var level:Names.Sensitivity.values()){
            VoicePreference.saveSensitivity(config,level);
            assertEquals(level,VoicePreference.loadSensitivity(config));
        }
        Files.writeString(config.resolve("voice-sensitivity.txt"),"invalid");
        assertEquals(Names.Sensitivity.HIGH,VoicePreference.loadSensitivity(config));
    }
    @Test void persistsModelChoiceAcrossRestarts() throws Exception {
        VoicePreference.save(config,false);
        assertFalse(VoicePreference.load(config,true));
        VoicePreference.save(config,true);
        assertTrue(VoicePreference.load(config,true));
        assertFalse(VoicePreference.load(config,false));
    }
}
