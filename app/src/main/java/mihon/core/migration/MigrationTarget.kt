package mihon.core.migration

// ANK -->
/**
 * The version the migrator runs up to: the app's version code, or the highest migration version when one is
 * numbered past it. The migrator only runs `(applied + 1)..target`, so with the version code alone a migration
 * numbered ahead of the next release waited until a release reached its number (Komi-kun 57201ec002).
 */
fun nextMigrationTarget(versionCode: Int, migrations: Collection<Migration>): Int =
    maxOf(versionCode, migrations.filterNot { it.isAlways }.maxOfOrNull { it.version.toInt() } ?: 0)
// ANK <--
