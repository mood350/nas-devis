package com.nasimmobilier.devis.prospection.application;

import java.io.IOException;
import java.util.List;

/** Quartiers et villages connus autour d'un point : sert a retrouver le quartier cite dans le texte d'une annonce. */
public interface PlaceFinder {
    record Place(String name, Geo.Point point) {}

    List<Place> around(Geo.Point center, double radiusKm) throws IOException;
}
