package com.darkkyoung.sayit;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;
import java.util.zip.*;

final class ModelFiles {
    static final String SHA="eea36124087fed26c59996a4761519458e3bd185e8ea9d9865ad8760c4a1d989";
    static final String MODEL="vosk-model-small-ko-0.22";

    static Path prepare(Path root) throws IOException,NoSuchAlgorithmException {
        Path model=root.resolve(MODEL);
        Path zip=root.resolve(MODEL+".zip");
        if (Files.isRegularFile(model.resolve("am/final.mdl")) && Files.isRegularFile(model.resolve("graph/Gr.fst"))
                && Files.isRegularFile(model.resolve(".ready"))) return model;
        if (!Files.isRegularFile(zip)) throw new IOException("런처에서 음성 모델을 설치해 주세요.");
        var digest=MessageDigest.getInstance("SHA-256");
        try (var in=new DigestInputStream(Files.newInputStream(zip),digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        if (!HexFormat.of().formatHex(digest.digest()).equals(SHA)) throw new IOException("한국어 모델 체크섬 오류");
        if (Files.exists(model)) throw new IOException("불완전한 모델 폴더를 확인하세요. "+model);
        Path temp=Files.createTempDirectory(root,"unpack-");
        try (var in=new ZipInputStream(new BufferedInputStream(Files.newInputStream(zip)))) {
            for (ZipEntry e;(e=in.getNextEntry())!=null;) {
                Path file=temp.resolve(e.getName()).normalize();
                if (!file.startsWith(temp.resolve(MODEL))) throw new IOException("잘못된 압축 경로");
                if (!e.isDirectory()) {
                    Files.createDirectories(file.getParent());
                    Files.copy(in,file);
                }
            }
            Files.writeString(temp.resolve(MODEL).resolve(".ready"),SHA);
            Files.move(temp.resolve(MODEL),model,StandardCopyOption.ATOMIC_MOVE);
        } finally {
            try (var paths=Files.walk(temp)) {
                for (Path path:paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
        return model;
    }
}
