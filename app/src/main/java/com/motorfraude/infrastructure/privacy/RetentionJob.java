package com.motorfraude.infrastructure.privacy;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.motorfraude.infrastructure.config.FraudeProperties;

@Component
public class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    private final JdbcClient jdbc;
    private final FraudeProperties props;
    private final Clock clock;

    public RetentionJob(JdbcClient jdbc, FraudeProperties props, Clock clock) {
        this.jdbc = jdbc;
        this.props = props;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT1H")
    @Transactional
    public void purge() {
        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        OffsetDateTime sentLimit = now.minus(props.retention().sentOutbox());
        OffsetDateTime alertLimit = now.minus(props.retention().alerts());

        int envios = jdbc.sql("DELETE FROM outbox WHERE status = 'SENT' AND sent_at < :limit")
                .param("limit", sentLimit)
                .update();
        jdbc.sql("""
                        DELETE FROM outbox o USING alert a
                        WHERE a.alert_id = o.alert_id AND a.created_at < :limit AND o.status <> 'PENDING'
                        """)
                .param("limit", alertLimit)
                .update();
        int alertas = jdbc.sql("""
                        DELETE FROM alert a WHERE a.created_at < :limit
                        AND NOT EXISTS (SELECT 1 FROM outbox o WHERE o.alert_id = a.alert_id)
                        """)
                .param("limit", alertLimit)
                .update();
        if (envios > 0 || alertas > 0) {
            log.info("retenção: {} envios e {} alertas apagados", envios, alertas);
        }
    }
}
