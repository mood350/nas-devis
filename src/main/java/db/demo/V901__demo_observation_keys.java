package db.demo;

import db.migration.V8__backfill_observation_keys;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Les observations de demonstration (V900, SQL pur) recoivent leurs formes normalisees. */
public class V901__demo_observation_keys extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        V8__backfill_observation_keys.backfill(context.getConnection());
    }
}
