package com.motorfraude.infrastructure.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class SimulatedEmailChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger(SimulatedEmailChannel.class);

    @Override
    public String name() {
        return "EMAIL";
    }

    @Override
    public void send(String customerId, String payload) {
        log.debug("e-mail simulado enviado, {} bytes", payload.length());
    }
}
