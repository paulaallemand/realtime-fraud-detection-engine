package com.motorfraude.infrastructure.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class SimulatedPushChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger(SimulatedPushChannel.class);

    @Override
    public String name() {
        return "PUSH";
    }

    @Override
    public void send(String customerId, String payload) {
        log.debug("push simulado enviado, {} bytes", payload.length());
    }
}
