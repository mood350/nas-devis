package db.migration;

import com.nasimmobilier.devis.shared.TextKey;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

/** Calcule locality_key / characteristics_key des observations existantes avec la meme regle que l'application (TextKey). */
public class V8__backfill_observation_keys extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        backfill(context.getConnection());
    }

    /** Aussi utilise par les donnees de demonstration, inserees en SQL pur. */
    public static void backfill(Connection c) throws Exception {
        try (Statement select = c.createStatement();
             ResultSet rs = select.executeQuery("select id, locality, characteristics from price_observations where locality_key = ''");
             PreparedStatement update = c.prepareStatement("update price_observations set locality_key = ?, characteristics_key = ? where id = ?")) {
            while (rs.next()) {
                update.setString(1, TextKey.of(rs.getString(2)));
                update.setString(2, TextKey.of(rs.getString(3)));
                update.setLong(3, rs.getLong(1));
                update.addBatch();
            }
            update.executeBatch();
        }
    }
}
