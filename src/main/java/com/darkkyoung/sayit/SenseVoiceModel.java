package com.darkkyoung.sayit;

import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Download weights on hybrid microphone activation, never send microphone input. */
final class SenseVoiceModel {
    static final String MODEL="model.int8.onnx", TOKENS="tokens.txt";
    private static final String SOURCE="https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/2365baeacb507f821a0c8120fcee3d484dba7a07/";
    private static final String DIRECTORY="sensevoice-small-2024-07-17";
    record Asset(String name,long bytes,String sha) {}
    private static final List<Asset> ASSETS=List.of(
        new Asset(MODEL,239233841L,"c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51"),
        new Asset(TOKENS,315894L,"f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc"));

    static Path prepare(Path config,BooleanSupplier active) throws Exception {
        Path root=Files.createDirectories(config.toAbsolutePath().resolve(DIRECTORY));
        var buffer=new byte[64*1024];
        for(var asset:ASSETS) {
            check(active);
            Path target=root.resolve(asset.name());
            if(Files.isRegularFile(target) && Files.size(target)==asset.bytes()) {
                var digest=MessageDigest.getInstance("SHA-256");
                try(var in=Files.newInputStream(target)) {
                    for(int n;(n=in.read(buffer))!=-1;) {
                        check(active);
                        digest.update(buffer,0,n);
                    }
                }
                if(HexFormat.of().formatHex(digest.digest()).equals(asset.sha())) continue;
            }
            Path staged=Files.createTempFile(root,"download-",".part");
            try {
                var c=URI.create(SOURCE+asset.name()+"?download=true").toURL().openConnection();
                c.setConnectTimeout(15_000);
                c.setReadTimeout(15_000);
                c.setRequestProperty("User-Agent","SayIt-Minecraft");
                var digest=MessageDigest.getInstance("SHA-256");
                long total=0;
                try(var in=c.getInputStream();var out=Files.newOutputStream(staged)) {
                    for(int n;(n=in.read(buffer))!=-1;) {
                        check(active);
                        total+=n;
                        if(total>asset.bytes()) throw new IOException("Unexpected SenseVoice model size");
                        digest.update(buffer,0,n);
                        out.write(buffer,0,n);
                    }
                }
                if(total!=asset.bytes() || !HexFormat.of().formatHex(digest.digest()).equals(asset.sha()))
                    throw new IOException("SenseVoice model checksum mismatch: "+asset.name());
                check(active);
                Files.move(staged,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(staged); }
        }
        Path cwd=Path.of("").toAbsolutePath().normalize();
        root=root.normalize();
        return root.startsWith(cwd)?cwd.relativize(root):root;
    }

    private static void check(BooleanSupplier active) throws IOException {
        if(!active.getAsBoolean()) throw new IOException("Voice setup cancelled");
    }
}
