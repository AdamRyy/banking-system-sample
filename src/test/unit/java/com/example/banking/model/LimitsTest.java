package com.example.banking.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LimitsTest {

    private static final Instant NOW = Instant.parse("2026-11-12T10:15:30Z");
    private static final Instant END_OF_DAY = Instant.parse("2026-11-12T23:59:59.999999Z");
    // Production uses a UTC clock; these show that the window follows the clock's zone.
    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");

    private static Clock clockAt(Instant instant) {
        return Clock.fixed(instant, ZoneOffset.UTC);
    }

    @Test
    void constructor_newLimits_haveNothingUsed() {
        // when
        Limits limits = new Limits();

        // then
        assertThat(limits.getLimit()).isEqualTo(new BigDecimal("10000.00"));
        assertThat(limits.getUsed()).isEqualTo(new BigDecimal("0.00"));
        assertThat(limits.getRemaining()).isEqualTo(new BigDecimal("10000.00"));
    }

    @Test
    void use_anyAmount_addsToUsedAndReducesRemaining() {
        // given
        Limits limits = new Limits();

        // when
        limits.use(new BigDecimal("1500.50"));

        // then
        assertThat(limits.getLimit()).isEqualTo(new BigDecimal("10000.00"));
        assertThat(limits.getUsed()).isEqualTo(new BigDecimal("1500.50"));
        assertThat(limits.getRemaining()).isEqualTo(new BigDecimal("8499.50"));
    }

    @Test
    void use_anyAmount_keepsUsedPlusRemainingEqualToLimit() {
        // given
        Limits limits = new Limits();

        // when & then
        for (String amount : new String[] {"0.01", "2500", "1234.56", "0.99"}) {
            limits.use(new BigDecimal(amount));
            assertThat(limits.getUsed().add(limits.getRemaining()))
                    .as("used %s + remaining %s", limits.getUsed(), limits.getRemaining())
                    .isEqualByComparingTo(limits.getLimit());
        }
    }

    @Test
    void allow_amountAroundRemainingLimit_acceptsUpToExactlyRemaining() {
        // given
        Limits limits = new Limits();

        // when & then
        assertThat(limits.allow(new BigDecimal("10000"))).isTrue();
        assertThat(limits.allow(new BigDecimal("10000.01"))).isFalse();

        // given
        limits.use(new BigDecimal("9500.00"));

        // when & then
        assertThat(limits.allow(new BigDecimal("500.00"))).isTrue();
        assertThat(limits.allow(new BigDecimal("500.01"))).isFalse();
    }

    @Test
    void resetIfExpired_expiredWindow_clearsUsedAndMovesResetAtToEndOfToday() {
        // given
        Limits limits = new Limits(); // resetAt = EPOCH, already expired
        limits.use(new BigDecimal("4000.00"));

        // when
        limits.resetIfExpired(clockAt(NOW));

        // then
        assertThat(limits.getUsed()).isEqualTo(new BigDecimal("0.00"));
        assertThat(limits.getResetAt()).isEqualTo(END_OF_DAY);
    }

    @Test
    void resetIfExpired_openWindow_keepsUsed() {
        // given
        Limits limits = new Limits();
        limits.resetIfExpired(clockAt(NOW));
        limits.use(new BigDecimal("4000.00"));

        // when
        limits.resetIfExpired(clockAt(END_OF_DAY)); // last instant of the window still counts

        // then
        assertThat(limits.getUsed()).isEqualTo(new BigDecimal("4000.00"));
        assertThat(limits.getResetAt()).isEqualTo(END_OF_DAY);
    }

    @Test
    void resetIfExpired_firstInstantOfNextDay_clearsUsed() {
        // given
        Limits limits = new Limits();
        limits.resetIfExpired(clockAt(NOW));
        limits.use(new BigDecimal("4000.00"));

        // when
        limits.resetIfExpired(clockAt(Instant.parse("2026-11-13T00:00:00Z")));

        // then
        assertThat(limits.getUsed()).isEqualTo(new BigDecimal("0.00"));
        assertThat(limits.getResetAt()).isEqualTo(Instant.parse("2026-11-13T23:59:59.999999Z"));
    }

    @Test
    void resetIfExpired_warsawClock_movesResetAtToLocalMidnight() {
        // given
        Limits limits = new Limits();

        // when
        limits.resetIfExpired(Clock.fixed(NOW, WARSAW));

        // then
        assertThat(limits.getResetAt()).isEqualTo(Instant.parse("2026-11-12T22:59:59.999999Z")); // CET = UTC+1
    }

    @Test
    void resetIfExpired_afterWarsawMidnightBeforeUtcMidnight_clearsUsedOnlyWithWarsawClock() {
        // given
        Instant warsawNextDay = Instant.parse("2026-11-12T23:30:00Z"); // 00:30 on 13 Nov in Warsaw
        Limits utc = new Limits();
        utc.resetIfExpired(clockAt(NOW));
        utc.use(new BigDecimal("4000.00"));
        Limits warsaw = new Limits();
        warsaw.resetIfExpired(Clock.fixed(NOW, WARSAW));
        warsaw.use(new BigDecimal("4000.00"));

        // when
        utc.resetIfExpired(clockAt(warsawNextDay));
        warsaw.resetIfExpired(Clock.fixed(warsawNextDay, WARSAW));

        // then
        assertThat(utc.getUsed()).isEqualTo(new BigDecimal("4000.00"));
        assertThat(warsaw.getUsed()).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void resetIfExpired_warsawDstStartDay_movesResetAtToLocalMidnightInSummerTime() {
        // given
        Limits limits = new Limits();
        Instant dstDay = Instant.parse("2026-03-29T10:00:00Z"); // clocks go forward at 02:00, the day has 23 hours

        // when
        limits.resetIfExpired(Clock.fixed(dstDay, WARSAW));

        // then
        assertThat(limits.getResetAt()).isEqualTo(Instant.parse("2026-03-29T21:59:59.999999Z")); // CEST = UTC+2
    }
}
