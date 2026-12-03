package com.motorfraude.domain.port;

import java.util.UUID;

public interface DeduplicationStore {

    boolean isProcessed(UUID transactionId);

    void markProcessed(UUID transactionId);
}
