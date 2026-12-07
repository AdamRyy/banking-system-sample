package com.example.banking.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.nio.file.Path;
import java.security.PublicKey;
import java.time.Clock;

import static com.example.banking.JwtTestSupport.HMAC_SECRET;
import static com.example.banking.JwtTestSupport.expiredRsaTokenFor;
import static com.example.banking.JwtTestSupport.expiredTokenFor;
import static com.example.banking.JwtTestSupport.rsaPublicKey;
import static com.example.banking.JwtTestSupport.rsaTokenFor;
import static com.example.banking.JwtTestSupport.rsaTokenSignedWithOtherKey;
import static com.example.banking.JwtTestSupport.tokenFor;
import static com.example.banking.JwtTestSupport.tokenSignedWithOtherKey;
import static com.example.banking.JwtTestSupport.tokenWithAccountId;
import static com.example.banking.JwtTestSupport.tokenWithoutAccountId;
import static com.example.banking.JwtTestSupport.tokenWithoutExpiration;
import static java.lang.String.format;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.file.Files.writeString;
import static java.security.KeyPairGenerator.getInstance;
import static java.time.Clock.fixed;
import static java.time.Instant.parse;
import static java.time.ZoneOffset.UTC;
import static java.util.Base64.getEncoder;
import static java.util.Base64.getMimeEncoder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class JwtConfigTest {

    private static final Clock FIXED_CLOCK = fixed(parse("2026-11-04T08:00:00Z"), UTC);

    private final JwtConfig config = new JwtConfig();
    private final DefaultResourceLoader resourceLoader = new DefaultResourceLoader();

    @TempDir
    Path tempDir;

    @Test
    void decode_validHs256Token_returnsJwt() {
        // given
        var decoder = hs256();
        var token = tokenFor(1);

        // when
        var jwt = decoder.decode(token);

        // then
        var accountId = jwt.<Long>getClaim("accountId");
        assertThat(accountId).isEqualTo(1L);
        assertThat(jwt.getExpiresAt()).isEqualTo(parse("2099-01-01T00:00:00Z"));
    }

    @Test
    void decode_expiredHs256Token_throwsJwtException() {
        // given
        var decoder = hs256();
        var token = expiredTokenFor(1);

        // when
        var failure = catchThrowable(() -> decoder.decode(token));

        // then
        assertThat(failure).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_hs256TokenSignedWithAnotherKey_throwsJwtException() {
        // given
        var decoder = hs256();
        var token = tokenSignedWithOtherKey(1);

        // when
        var failure = catchThrowable(() -> decoder.decode(token));

        // then
        assertThat(failure).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_hs256TokenWithoutAccountId_throwsJwtException() {
        // given
        var decoder = hs256();
        var token = tokenWithoutAccountId();

        // when
        var failure = catchThrowable(() -> decoder.decode(token));

        // then
        assertThat(failure).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_hs256TokenWithoutExpiration_throwsJwtException() {
        // given
        var decoder = hs256();
        var token = tokenWithoutExpiration(1);

        // when
        var failure = catchThrowable(() -> decoder.decode(token));

        // then
        assertThat(failure).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_hs256TokenWithNonPositiveOrNonNumericAccountId_throwsJwtException() {
        // given
        var decoder = hs256();

        // when
        var zeroFailure = catchThrowable(() -> decoder.decode(tokenWithAccountId(0)));
        var negativeFailure = catchThrowable(() -> decoder.decode(tokenWithAccountId(-5)));
        var textFailure = catchThrowable(() -> decoder.decode(tokenWithAccountId("1")));

        // then
        assertThat(zeroFailure).isInstanceOf(JwtException.class);
        assertThat(negativeFailure).isInstanceOf(JwtException.class);
        assertThat(textFailure).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_rsaTokenWhenHs256Configured_throwsJwtException() {
        // given
        var decoder = hs256();
        var token = rsaTokenFor(1);

        // when
        var failure = catchThrowable(() -> decoder.decode(token));

        // then
        assertThat(failure).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_blankOrMalformedToken_throwsJwtException() {
        // given
        var decoder = hs256();

        // when
        var blankFailure = catchThrowable(() -> decoder.decode(""));
        var whitespaceFailure = catchThrowable(() -> decoder.decode("   "));
        var malformedFailure = catchThrowable(() -> decoder.decode("not-a-jwt"));

        // then
        assertThat(blankFailure).isInstanceOf(JwtException.class);
        assertThat(whitespaceFailure).isInstanceOf(JwtException.class);
        assertThat(malformedFailure).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_validRs256Token_returnsJwt() throws Exception {
        // given
        var publicKeyResource = writePem("public-key.pem", rsaPublicKey());
        var decoder = rs256(publicKeyResource);
        var token = rsaTokenFor(2);

        // when
        var jwt = decoder.decode(token);

        // then
        var accountId = jwt.<Long>getClaim("accountId");
        assertThat(accountId).isEqualTo(2L);
    }

    @Test
    void decode_expiredRs256Token_throwsJwtException() throws Exception {
        // given
        var publicKeyResource = writePem("public-key.pem", rsaPublicKey());
        var decoder = rs256(publicKeyResource);
        var token = expiredRsaTokenFor(2);

        // when
        var failure = catchThrowable(() -> decoder.decode(token));

        // then
        assertThat(failure).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_rs256TokenSignedWithAnotherKey_throwsJwtException() throws Exception {
        // given
        var publicKeyResource = writePem("public-key.pem", rsaPublicKey());
        var decoder = rs256(publicKeyResource);
        var token = rsaTokenSignedWithOtherKey(2);

        // when
        var failure = catchThrowable(() -> decoder.decode(token));

        // then
        assertThat(failure).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_hmacTokenWhenRs256Configured_throwsJwtException() throws Exception {
        // given
        var publicKeyResource = writePem("public-key.pem", rsaPublicKey());
        var decoder = rs256(publicKeyResource);
        var token = tokenFor(1);

        // when
        var failure = catchThrowable(() -> decoder.decode(token));

        // then
        assertThat(failure).isInstanceOf(JwtException.class);
    }

    @Test
    void jwtDecoder_unknownAlgorithm_failsToStart() {
        // given
        var algorithm = "HS512";

        // when
        var failure = catchThrowable(() -> config.jwtDecoder(
                algorithm, HMAC_SECRET, "", FIXED_CLOCK, resourceLoader));

        // then
        assertThat(failure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_ALGORITHM");
    }

    @Test
    void jwtDecoder_missingHmacSecret_failsToStart() {
        // given
        var hmacSecret = "";

        // when
        var failure = catchThrowable(() -> config.jwtDecoder(
                "HS256", hmacSecret, "", FIXED_CLOCK, resourceLoader));

        // then
        assertThat(failure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_HMAC_SECRET");
    }

    @Test
    void jwtDecoder_invalidHmacSecret_failsToStart() {
        // given
        var hmacSecret = "not base64";

        // when
        var failure = catchThrowable(() -> config.jwtDecoder(
                "HS256", hmacSecret, "", FIXED_CLOCK, resourceLoader));

        // then
        assertThat(failure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_HMAC_SECRET");
    }

    @Test
    void jwtDecoder_shortHmacSecret_failsToStart() {
        // given
        var shortSecret = getEncoder().encodeToString(new byte[16]);

        // when
        var failure = catchThrowable(() -> config.jwtDecoder(
                "HS256", shortSecret, "", FIXED_CLOCK, resourceLoader));

        // then
        assertThat(failure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_HMAC_SECRET");
    }

    @Test
    void jwtDecoder_missingRsaPublicKey_failsToStart() {
        // given
        var rsaPublicKey = "";

        // when
        var failure = catchThrowable(() -> config.jwtDecoder(
                "RS256", "", rsaPublicKey, FIXED_CLOCK, resourceLoader));

        // then
        assertThat(failure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_RSA_PUBLIC_KEY");
    }

    @Test
    void jwtDecoder_invalidRsaPublicKeyPem_failsToStart() throws Exception {
        // given
        var pem = tempDir.resolve("invalid.pem");
        writeString(pem, "not a pem");

        // when
        var failure = catchThrowable(() -> rs256(pem));

        // then
        assertThat(failure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_RSA_PUBLIC_KEY");
    }

    @Test
    void jwtDecoder_missingRsaPublicKeyFile_failsToStart() {
        // given
        var pem = tempDir.resolve("missing.pem");

        // when
        var failure = catchThrowable(() -> rs256(pem));

        // then
        assertThat(failure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_RSA_PUBLIC_KEY");
    }

    @Test
    void jwtDecoder_rsaKeySmallerThan2048Bits_failsToStart() throws Exception {
        // given
        var generator = getInstance("RSA");
        generator.initialize(1024);
        var weakKeyPair = generator.generateKeyPair();
        var publicKeyResource = writePem("weak.pem", weakKeyPair.getPublic());

        // when
        var failure = catchThrowable(() -> rs256(publicKeyResource));

        // then
        assertThat(failure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_RSA_PUBLIC_KEY");
    }

    private JwtDecoder hs256() {
        return config.jwtDecoder("HS256", HMAC_SECRET, "", FIXED_CLOCK, resourceLoader);
    }

    private JwtDecoder rs256(Path publicKeyResource) {
        var rsaPublicKey = publicKeyResource.toUri().toString();
        return config.jwtDecoder("RS256", "", rsaPublicKey, FIXED_CLOCK, resourceLoader);
    }

    private Path writePem(String fileName, PublicKey key) throws Exception {
        var base64 = getMimeEncoder(64, "\n".getBytes(US_ASCII)).encodeToString(key.getEncoded());
        var pem = format("-----BEGIN PUBLIC KEY-----\n%s\n-----END PUBLIC KEY-----\n", base64);
        var path = tempDir.resolve(fileName);
        writeString(path, pem);
        return path;
    }
}
