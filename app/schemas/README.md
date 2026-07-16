# Room schemas — DO NOT DELETE

This folder holds the exported Room database schema as JSON, one file per
`version` (e.g. `com.routineplanner.app.data.AppDatabase/11.json`).

They are generated automatically by KSP on each build because of:

    ksp { arg("room.schemaLocation", "$projectDir/schemas") }

in `app/build.gradle.kts`, plus `exportSchema = true` on `@Database`.

## Why this matters (it's what stops updates from wiping data)

With these JSON files committed, Room compares the schema produced by your
migrations against the expected schema **at build time**. If a migration is
missing or doesn't produce exactly the right tables/columns, the build FAILS
with a clear message — instead of the app crashing or silently erasing the
database on a user's phone after an update.

## The workflow whenever you change the database

Every time you add/remove/rename an `@Entity` field or table:

1. Bump `version = N` → `N + 1` in `AppDatabase.kt`.
2. Add a `MIGRATION_<N>_<N+1>` object with the matching `ALTER`/`CREATE` SQL
   and append it to `ALL_MIGRATIONS`.
3. Build once. KSP writes a new `<N+1>.json` here. Commit it.
4. If you forgot or mis-wrote the migration, the build (or the Room migration
   test) tells you immediately — you never ship a data-wipe.

## First build note

The first build after enabling this writes `11.json`. Commit it so future
version bumps have a baseline to diff against.
