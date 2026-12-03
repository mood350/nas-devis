package com.nasimmobilier.devis.prospection.application;

import java.io.IOException;
import java.util.Optional;

/** Transforme une localite saisie (« Kegué », « Adidogomé ») en coordonnees. */
public interface Geocoder {
    record Place(Geo.Point point, String label) {}

    Optional<Place> locate(String locality) throws IOException;
}
