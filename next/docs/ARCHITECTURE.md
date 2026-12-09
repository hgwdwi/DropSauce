# Architecture

## High-level modules

```
app
  ├── feature-library
  ├── feature-discovery
  ├── feature-sources
  ├── feature-reader
  ├── feature-downloads
  └── feature-settings
core
  ├── model
  ├── database
  ├── network
  ├── backup
  └── migration
engine
  ├── novel-legado
  ├── manga-mihon
  ├── manga-native
  └── local-import
```

The first commit keeps a small single-module Android shell so the new app can compile early. The boundaries above are the target extraction plan. The first-pass Legado novel engine, native JSON/CSS manga engine, and a separate Mihon extension runtime now run inside the shell. Mihon extensions are downloaded to staging, verified against repository metadata and signing fingerprint, then loaded from the app-private extension directory only after a second explicit user action.

## Source contracts

A source record contains:
- stable local ID and source key;
- display name, declared source type and source URL;
- engine classification and classification state;
- original enabled flag (migration metadata only);
- actual enabled flag (always false after untrusted import);
- verification state and last test result;
- complete original source JSON for lossless round-tripping.

Novel and manga engines expose separate interfaces. A manga source cannot be passed to the Legado novel parser by default.

## Import safety

- Bounded streaming reads; reject oversized files before parsing.
- Parse JSON as data, never execute imported JavaScript during preflight.
- Preserve unknown fields as raw JSON.
- Validate scheme and host before network requests.
- Imported sources start disabled.
- Enable requires explicit user action and a successful capability-specific test.
- Store user credentials separately from exported public source definitions.

## Persistence and backups

Room is the source of truth for source metadata. Raw source JSON is stored losslessly. Backup archives are versioned and checksummed. Restore is a transaction with a dry-run summary and conflict policy.

## Migration

Migration is additive and read-only against the legacy installation. The new app cannot read another package's private sandbox directly; use explicit legacy export/backup files or supported platform document providers. Never instruct the user to clear the legacy app's data as a migration step.
