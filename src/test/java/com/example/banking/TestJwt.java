package com.example.banking;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.time.Instant;
import java.util.Date;

/** Signed tokens for tests. The RSA key pair is generated in memory, so no private key is committed. */
public final class TestJwt {

    public static final String HMAC_SECRET = "nL6zyAR9gQKTxhtSgnil5FvLBfTxNTCDMAo7pJmWxYg=";
    public static final String OTHER_HMAC_SECRET = "JnoMH7LiHf/nWMc8d4Yx5APswgaK9g+Ht8MKILbf4Oc=";
    public static final String HMAC_SECRET_PROPERTY = "app.security.jwt.hmac-secret=" + HMAC_SECRET;

    private static final Instant VALID_FROM = Instant.parse("2020-01-01T00:00:00Z");
    private static final Instant VALID_UNTIL = Instant.parse("2099-01-01T00:00:00Z");
    private static final Instant EXPIRED_AT = Instant.parse("2020-01-01T00:00:00Z");

    private static final KeyPair RSA_KEYS = generateRsaKeyPair();
    private static final KeyPair OTHER_RSA_KEYS = generateRsaKeyPair();

    private TestJwt() {
    }

    public static String tokenFor(long accountId) {
        return Jwts.builder()
                .claim("accountId", accountId)
                .issuedAt(Date.from(VALID_FROM))
                .expiration(Date.from(VALID_UNTIL))
                .signWith(hmacKey(HMAC_SECRET), Jwts.SIG.HS256)
                .compact();
    }

    public static String expiredTokenFor(long accountId) {
        return Jwts.builder()
                .claim("accountId", accountId)
                .issuedAt(Date.from(VALID_FROM.minusSeconds(3600)))
                .expiration(Date.from(EXPIRED_AT))
                .signWith(hmacKey(HMAC_SECRET), Jwts.SIG.HS256)
                .compact();
    }

    public static String tokenSignedWithOtherKey(long accountId) {
        return Jwts.builder()
                .claim("accountId", accountId)
                .issuedAt(Date.from(VALID_FROM))
                .expiration(Date.from(VALID_UNTIL))
                .signWith(hmacKey(OTHER_HMAC_SECRET), Jwts.SIG.HS256)
                .compact();
    }

    public static String tokenWithAccountId(Object accountId) {
        return Jwts.builder()
                .claim("accountId", accountId)
                .issuedAt(Date.from(VALID_FROM))
                .expiration(Date.from(VALID_UNTIL))
                .signWith(hmacKey(HMAC_SECRET), Jwts.SIG.HS256)
                .compact();
    }

    public static String tokenWithoutAccountId() {
        return Jwts.builder()
                .issuedAt(Date.from(VALID_FROM))
                .expiration(Date.from(VALID_UNTIL))
                .signWith(hmacKey(HMAC_SECRET), Jwts.SIG.HS256)
                .compact();
    }

    public static String tokenWithoutExpiration(long accountId) {
        return Jwts.builder()
                .claim("accountId", accountId)
                .issuedAt(Date.from(VALID_FROM))
                .signWith(hmacKey(HMAC_SECRET), Jwts.SIG.HS256)
                .compact();
    }

    public static String rsaTokenFor(long accountId) {
        return Jwts.builder()
                .claim("accountId", accountId)
                .issuedAt(Date.from(VALID_FROM))
                .expiration(Date.from(VALID_UNTIL))
                .signWith(RSA_KEYS.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    public static String expiredRsaTokenFor(long accountId) {
        return Jwts.builder()
                .claim("accountId", accountId)
                .issuedAt(Date.from(VALID_FROM.minusSeconds(3600)))
                .expiration(Date.from(EXPIRED_AT))
                .signWith(RSA_KEYS.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    public static String rsaTokenSignedWithOtherKey(long accountId) {
        return Jwts.builder()
                .claim("accountId", accountId)
                .issuedAt(Date.from(VALID_FROM))
                .expiration(Date.from(VALID_UNTIL))
                .signWith(OTHER_RSA_KEYS.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    public static PublicKey rsaPublicKey() {
        return RSA_KEYS.getPublic();
    }

    private static SecretKey hmacKey(String base64Secret) {
        return Keys.hmacShaKeyFor(Decoders.BASE64.decode(base64Secret));
    }

    private static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot generate test RSA keys", ex);
        }
    }
}
