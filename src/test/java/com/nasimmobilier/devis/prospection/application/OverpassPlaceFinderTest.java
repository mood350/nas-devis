package com.nasimmobilier.devis.prospection.application;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OverpassPlaceFinderTest {

    /** Forme reelle de la reponse Overpass : JSON mis en page, « name » apres d'autres tags. */
    private static final String RESPONSE = """
            {
              "version": 0.6,
              "elements": [
              {
                "type": "node",
                "id": 631710527,
                "lat": 6.1445035,
                "lon": 1.2092114,
                "tags": {
                  "admin_level": "10",
                  "name": "Agbalépédogan",
                  "place": "suburb"
                }
              },
              {
                "type": "node",
                "id": 2,
                "lat": 6.2,
                "lon": 1.25,
                "tags": {
                  "name": "Hédzranawoé",
                  "place": "neighbourhood"
                }
              }
              ]
            }""";

    @Test
    void readsPrettyPrintedOverpassNodes() {
        assertEquals(List.of(new PlaceFinder.Place("Agbalépédogan", new Geo.Point(6.1445035, 1.2092114)),
                new PlaceFinder.Place("Hédzranawoé", new Geo.Point(6.2, 1.25))), OverpassPlaceFinder.parse(RESPONSE));
    }
}
