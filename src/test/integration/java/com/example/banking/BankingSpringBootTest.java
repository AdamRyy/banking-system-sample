package com.example.banking;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * The one {@code @SpringBootTest} setup: PostgreSQL and Kafka containers, the test JWT secret, a real port (for the
 * E2E test) and Hibernate statistics (for the N+1 check). Use it only through {@link SharedContextTestBase}: any
 * other setup is a different cache key, so a new context with new containers.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            JwtTestSupport.HMAC_SECRET_PROPERTY,
            "app.security.jwt.algorithm=HS256",
            "spring.jpa.properties.hibernate.generate_statistics=true"
        })
@Import({TestcontainersConfiguration.class, KafkaTestcontainersConfiguration.class})
public @interface BankingSpringBootTest {}
