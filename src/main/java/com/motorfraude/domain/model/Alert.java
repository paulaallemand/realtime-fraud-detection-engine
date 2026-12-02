package com.motorfraude.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Alerta gerado para uma transação suspeita. É uma entidade: tem identidade (alertId).
 *
 * <p>O {@code alertId} é determinístico: um UUID v5 calculado sobre o transactionId e as regras
 * (id e versão) que dispararam. Reprocessar o mesmo evento gera o mesmo ID, e a restrição UNIQUE
 * no Postgres descarta a duplicata. O mesmo ID viaja para os canais, que também podem deduplicar.
 *
 * @param partial true quando parte das regras não pôde ser avaliada (ex.: Redis fora).
 */
public record Alert(
        UUID alertId,
        UUID transactionId,
        String customerId,
        List<RuleHit> hits,
        double score,
        Severity severity,
        boolean partial,
        Instant transactionTimestamp,
        Instant createdAt) {

    /** Namespace fixo do motor para os UUID v5. Nunca mudar: os IDs de alertas mudariam junto. */
    static final UUID NAMESPACE = UUID.fromString("6f1c2a54-3b8e-4f0e-9a7d-2c5e8b1d4a90");

    public Alert {
        Objects.requireNonNull(alertId, "alertId");
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(severity, "severity");
        if (hits == null || hits.isEmpty()) {
            throw new IllegalArgumentException("alerta precisa de ao menos uma regra disparada");
        }
        hits = List.copyOf(hits);
    }

    public static Alert create(Transaction tx, List<RuleHit> hits, double score, Severity severity,
                               boolean partial, Instant now) {
        return new Alert(deterministicId(tx.transactionId(), hits), tx.transactionId(), tx.customerId(),
                hits, score, severity, partial, tx.timestamp(), now);
    }

    public List<String> ruleIds() {
        return hits.stream().map(RuleHit::ruleId).toList();
    }

    /** Mesma transação + mesmas regras e versões = mesmo ID, em qualquer ordem e em qualquer instância. */
    static UUID deterministicId(UUID transactionId, List<RuleHit> hits) {
        String rules = hits.stream()
                .sorted(Comparator.comparing(RuleHit::ruleId))
                .map(h -> h.ruleId() + "@" + h.ruleVersion())
                .collect(Collectors.joining(","));
        return uuidV5(NAMESPACE, transactionId + "|" + rules);
    }

    /** UUID v5 (RFC 9562): SHA-1 de namespace + nome, com os bits de versão e variante ajustados. */
    static UUID uuidV5(UUID namespace, String name) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            sha1.update(toBytes(namespace));
            byte[] hash = sha1.digest(name.getBytes(StandardCharsets.UTF_8));
            hash[6] = (byte) ((hash[6] & 0x0f) | 0x50); // versão 5
            hash[8] = (byte) ((hash[8] & 0x3f) | 0x80); // variante RFC
            long msb = 0;
            long lsb = 0;
            for (int i = 0; i < 8; i++) msb = (msb << 8) | (hash[i] & 0xff);
            for (int i = 8; i < 16; i++) lsb = (lsb << 8) | (hash[i] & 0xff);
            return new UUID(msb, lsb);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 indisponível na JVM", e);
        }
    }

    private static byte[] toBytes(UUID uuid) {
        byte[] out = new byte[16];
        long msb = uuid.getMostSignificantBits();
        long lsb = uuid.getLeastSignificantBits();
        for (int i = 0; i < 8; i++) out[i] = (byte) (msb >>> (8 * (7 - i)));
        for (int i = 0; i < 8; i++) out[8 + i] = (byte) (lsb >>> (8 * (7 - i)));
        return out;
    }
}
