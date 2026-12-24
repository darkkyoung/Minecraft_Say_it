package com.darkkyoung.sayit;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** FILAMENT-only first-use fallback, also supports clients upgraded by an older updater. */
final class HubVoiceModel {
    private static final URI URL = URI.create("https://alphacephei.com/vosk/models/" + ModelFiles.MODEL + ".zip");
    private static final long MAX_BYTES = 100L * 1024 * 1024;

    static void install(Path root, Path archive) throws IOException, NoSuchAlgorithmException {
        Files.createDirectories(root);
        Path staged = Files.createTempFile(root, "filament-voice-", ".part");
        HttpURLConnection connection = (HttpURLConnection) URL.toURL().openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        // The model is a fixed public HTTPS download; redirects are not needed.
        connection.setInstanceFollowRedirects(false);
        try {
            if (connection.getResponseCode() != 200 || connection.getContentLengthLong() > MAX_BYTES)
                throw new IOException("Voice model download failed: HTTP " + connection.getResponseCode());
            var digest = MessageDigest.getInstance("SHA-256");
            long total = 0;
            try (var in = connection.getInputStream(); var out = Files.newOutputStream(staged)) {
                byte[] buffer = new byte[65536];
                for (int n; (n = in.read(buffer)) != -1;) {
                    total += n;
                    if (total > MAX_BYTES || Thread.currentThread().isInterrupted())
                        throw new IOException("Voice model download interrupted or oversized");
                    digest.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                }
            }
            if (!HexFormat.of().formatHex(digest.digest()).equals(ModelFiles.SHA))
                throw new IOException("Voice model checksum mismatch");
            try { Files.move(staged, archive, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ex) { Files.move(staged, archive); }
        } finally {
            connection.disconnect();
            Files.deleteIfExists(staged);
        }
    }
}
