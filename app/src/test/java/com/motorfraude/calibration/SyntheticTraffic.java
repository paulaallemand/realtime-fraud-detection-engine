package com.motorfraude.calibration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import com.motorfraude.domain.model.Channel;
import com.motorfraude.domain.model.Money;
import com.motorfraude.domain.model.Transaction;

final class SyntheticTraffic {

    static final int CUSTOMERS = 4000;
    private static final int HISTORY = 15;
    private static final int SCORED = 20;
    private static final double ATTACKED = 0.04;
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

    record Event(Transaction tx, boolean scored, boolean fraud, String episode) {
    }

    private final Random random;
    private final List<Event> events = new ArrayList<>();

    private SyntheticTraffic(long seed) {
        this.random = new Random(seed);
    }

    static List<Event> generate(long seed) {
        SyntheticTraffic traffic = new SyntheticTraffic(seed);
        for (int i = 0; i < CUSTOMERS; i++) {
            traffic.customer("c" + i);
        }
        traffic.events.sort(Comparator.comparing(e -> e.tx().timestamp()));
        return traffic.events;
    }

    private void customer(String id) {
        double typical = Math.exp(Math.log(150) + random.nextGaussian() * 0.8);
        String device = "dev-" + id;
        Instant at = START;
        for (int i = 0; i < HISTORY; i++) {
            at = at.plus(hours(6, 48));
            add(id, around(typical), "m-" + random.nextInt(500), channel(), device, at, false, false, null);
        }
        boolean attacked = random.nextDouble() < ATTACKED;
        int attackAt = random.nextInt(SCORED);
        for (int i = 0; i < SCORED; i++) {
            at = at.plus(hours(3, 40));
            if (attacked && i == attackAt) {
                fraud(id, typical, device, at.minus(Duration.ofHours(1)));
            }
            legitimate(id, typical, device, at);
        }
    }

    private void legitimate(String id, double typical, String device, Instant at) {
        double roll = random.nextDouble();
        String merchant = "m-" + random.nextInt(500);
        if (roll < 0.004) {
            add(id, between(10_000, 25_000), merchant, channel(), device, at, true, false, null);
        } else if (roll < 0.016) {
            add(id, typical * between(6, 12), merchant, channel(), device, at, true, false, null);
        } else if (roll < 0.019) {
            Instant t = at;
            for (int i = 0, n = 5 + random.nextInt(3); i < n; i++) {
                add(id, between(4, 40), merchant, Channel.CARD_PRESENT, device, t, true, false, null);
                t = t.plusSeconds(8 + random.nextInt(14));
            }
        } else if (roll < 0.021) {
            add(id, between(3_100, 8_000), merchant, Channel.ECOMMERCE, "new-" + UUID.randomUUID(), at, true, false, null);
        } else if (roll < 0.031) {
            add(id, around(typical), merchant, channel(), "new-" + UUID.randomUUID(), at, true, false, null);
        } else if (roll < 0.0311) {
            add(id, around(typical), "merchant-bloqueado-1", channel(), device, at, true, false, null);
        } else {
            add(id, around(typical), merchant, channel(), device, at, true, false, null);
        }
    }

    private void fraud(String id, double typical, String device, Instant at) {
        double roll = random.nextDouble();
        String stolen = "thief-" + id;
        String episode = "e-" + id;
        Instant t = at;
        if (roll < 0.30) {
            for (int i = 0, n = 6 + random.nextInt(7); i < n; i++) {
                add(id, between(3, 60), "m-" + random.nextInt(500), Channel.ECOMMERCE, stolen, t, true, true, episode);
                t = t.plusSeconds(4 + random.nextInt(12));
            }
        } else if (roll < 0.65) {
            for (int i = 0, n = 1 + random.nextInt(2); i < n; i++) {
                add(id, between(2_000, 9_000), "m-" + random.nextInt(500), Channel.ECOMMERCE, stolen, t, true, true, episode);
                t = t.plusSeconds(60 + random.nextInt(300));
            }
        } else if (roll < 0.90) {
            String used = random.nextDouble() < 0.6 ? stolen : device;
            for (int i = 0, n = 1 + random.nextInt(3); i < n; i++) {
                add(id, between(6_000, 30_000), "m-" + random.nextInt(500), Channel.PIX, used, t, true, true, episode);
                t = t.plusSeconds(40 + random.nextInt(200));
            }
        } else {
            add(id, around(typical), "merchant-bloqueado-2", Channel.ECOMMERCE, stolen, t, true, true, episode);
        }
    }

    private void add(String customer, double amount, String merchant, Channel channel, String device, Instant at,
                     boolean scored, boolean fraud, String episode) {
        BigDecimal value = BigDecimal.valueOf(Math.max(1, amount)).setScale(2, RoundingMode.HALF_UP);
        Transaction tx = new Transaction(new UUID(random.nextLong(), random.nextLong()), customer,
                new Money(value, "BRL"), merchant, "5411", channel, device, null, at);
        events.add(new Event(tx, scored, fraud, episode));
    }

    private double around(double typical) {
        return typical * Math.exp(random.nextGaussian() * 0.6);
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }

    private Duration hours(int low, int high) {
        return Duration.ofMinutes((long) (between(low, high) * 60));
    }

    private Channel channel() {
        Channel[] all = Channel.values();
        return all[random.nextInt(all.length)];
    }
}
