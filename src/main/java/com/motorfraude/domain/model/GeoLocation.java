package com.motorfraude.domain.model;

/** Coordenadas da transação, quando o canal informa. */
public record GeoLocation(double lat, double lon) {

    public GeoLocation {
        if (lat < -90 || lat > 90) throw new IllegalArgumentException("latitude inválida: " + lat);
        if (lon < -180 || lon > 180) throw new IllegalArgumentException("longitude inválida: " + lon);
    }
}
