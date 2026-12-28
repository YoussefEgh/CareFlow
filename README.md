# Local databases

Start PostgreSQL and MongoDB with `docker compose up -d --wait`. Run the application from the project root with the `local` Spring profile (for example, set `SPRING_PROFILES_ACTIVE=local`). The profile imports the local `.env` as a properties file; environment variables can also supply or override the four credentials. Compose's `.env` does not automatically become the application's environment. Keep `.env` private and untracked.

To check authenticated connectivity without changing database records, run:

```powershell
.\mvnw.cmd -Dtest=LocalDatabaseSmokeTest -Dcareflow.localSmoke=true test
```

The smoke test disables Flyway, Hibernate schema changes, and SQL initialization. It is skipped unless explicitly enabled and does not use the separate Testcontainers configuration. Existing volumes retain their original initialization credentials even if `.env` changes.

# Medicare Care Compare import

Start the Compose PostgreSQL service and run the application with the `local` profile once so Flyway creates the import tables. Then stream the supplied CSV into the container from PowerShell:

```powershell
.\scripts\import-medicare.ps1 -CsvPath "$env:USERPROFILE\Downloads\DAC_NationalDownloadableFile.csv"
```

The import checks the exact CSV header and stages each upload separately. Only a completed, nonempty upload can replace the previous dataset, in one transaction. Repeat it to refresh the snapshot; no full CSV is loaded into application memory. An abruptly interrupted process may leave isolated staging rows, which are never promoted by another import. PostgreSQL needs disk space for staging, the existing dataset, indexes and transaction data. Lookups may wait during replacement. Never run the import against a database you do not intend to replace.
