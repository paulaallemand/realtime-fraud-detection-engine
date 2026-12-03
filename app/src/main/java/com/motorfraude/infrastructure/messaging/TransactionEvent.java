package com.motorfraude.infrastructure.messaging;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import com.motorfraude.domain.model.Channel;
import com.motorfraude.domain.model.GeoLocation;
import com.motorfraude.domain.model.Money;
import com.motorfraude.domain.model.Transaction;
import com.motorfraude.infrastructure.privacy.PersonalData;

public record TransactionEvent(
        @NotNull UUID transactionId,
        @NotBlank String customerId,
        @NotBlank @Pattern(regexp = "^[0-9]+(\\.[0-9]{1,4})?$") String amount,
        @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
        @NotBlank String merchantId,
        @NotBlank @Pattern(regexp = "^[0-9]{4}$") String merchantCategory,
        @NotNull Channel channel,
        String deviceId,
        Location location,
        @NotNull Instant timestamp) {

    public record Location(
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double lon) {
    }

    public Transaction toDomain() {
        if (PersonalData.isDocumentOrCard(customerId) || PersonalData.isDocumentOrCard(deviceId)) {
            throw new IllegalArgumentException("use um identificador interno, nunca CPF ou número de cartão");
        }
        return new Transaction(transactionId, customerId, Money.of(amount, currency), merchantId,
                merchantCategory, channel, deviceId,
                location == null ? null : new GeoLocation(location.lat(), location.lon()),
                timestamp);
    }
}
