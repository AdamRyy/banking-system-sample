package com.example.banking;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AliasFor;

/**
 * The one {@code @SpringBootTest} setup: PostgreSQL and Kafka containers plus the test JWT secret. Identical setup
 * lets Spring reuse a cached context (and its containers) across test classes.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {JwtTestSupport.HMAC_SECRET_PROPERTY, "app.security.jwt.algorithm=HS256"})
@Import({TestcontainersConfiguration.class, KafkaTestcontainersConfiguration.class})
public @interface BankingSpringBootTest {

    @AliasFor(annotation = SpringBootTest.class)
    SpringBootTest.WebEnvironment webEnvironment() default SpringBootTest.WebEnvironment.MOCK;
}
