package com.motorfraude.infrastructure.notification;

public interface NotificationChannel {

    String name();

    void send(String customerId, String payload);
}
