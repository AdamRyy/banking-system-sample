package com.example.banking.security;

import com.example.banking.TestJwt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PemKeyLoaderTest {

    @TempDir
    Path tempDir;

    @Test
    void loadsRsaPublicKeyFromPem() throws Exception {
        PublicKey expected = TestJwt.rsaPublicKey();
        Path pem = writePem("public-key.pem", expected);

        PublicKey loaded = PemKeyLoader.loadRsaPublicKey(new FileSystemResource(pem));

        assertArrayEquals(expected.getEncoded(), loaded.getEncoded());
    }

    @Test
    void rejectsFileWithoutPublicKeyBlock() throws Exception {
        Path pem = tempDir.resolve("invalid.pem");
        Files.writeString(pem, "not a pem");

        assertThrows(IllegalStateException.class,
                () -> PemKeyLoader.loadRsaPublicKey(new FileSystemResource(pem)));
    }

    @Test
    void rejectsMissingFile() {
        Path pem = tempDir.resolve("missing.pem");

        assertThrows(IllegalStateException.class,
                () -> PemKeyLoader.loadRsaPublicKey(new FileSystemResource(pem)));
    }

    @Test
    void rejectsRsaKeySmallerThan2048Bits() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(1024);
        KeyPair weak = generator.generateKeyPair();
        Path pem = writePem("weak.pem", weak.getPublic());

        assertThrows(IllegalStateException.class,
                () -> PemKeyLoader.loadRsaPublicKey(new FileSystemResource(pem)));
    }

    private Path writePem(String fileName, PublicKey key) throws Exception {
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(key.getEncoded());
        String pem = "-----BEGIN PUBLIC KEY-----\n" + base64 + "\n-----END PUBLIC KEY-----\n";
        Path path = tempDir.resolve(fileName);
        Files.writeString(path, pem);
        return path;
    }
}
