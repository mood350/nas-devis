package com.nasimmobilier.devis.prospection.application;

/** Distances sur la sphere terrestre (formule de haversine) : precision suffisante pour un perimetre de quelques km. */
public final class Geo {

    public record Point(double lat, double lng) {}

    private static final double EARTH_KM = 6371.0088;

    private Geo() {}

    public static double distanceKm(Point a, Point b) {
        double dLat = Math.toRadians(b.lat() - a.lat()), dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat())) * Math.pow(Math.sin(dLng / 2), 2);
        return 2 * EARTH_KM * Math.asin(Math.sqrt(h));
    }
}
