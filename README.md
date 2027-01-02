# CareFlow

**CareFlow helps healthcare administrators compare provider directories without losing the evidence behind each value.** Search for an individual clinician, open a unified profile, and inspect how NPPES and Medicare report the provider’s identity, specialties, locations, and phone numbers.

![Mark Balek's unified profile showing a corroborated cardiology specialty and separate Oak Park and Schaumburg practices](docs/screenshots/profile.png)

Directories often spell the same address differently. A second office may be legitimate, and a missing phone number may reflect incomplete reporting. CareFlow shows what agrees, what only one source reports, and what needs investigation. It leaves unresolved values unselected.

| Verified locally | Scope |
| --- | --- |
| **3,646,075 Medicare records imported** | Source rows in one snapshot. Multiple enrollments, groups, and locations can share an NPI. This is **not a unique provider count**. |
| **45 backend and 7 frontend tests passed** | Includes opt-in live registry and local database checks. |
| **46 real-source findings across five providers** | Field, practice, and phone comparisons. Simulated evidence is excluded. |

[Example](#example-mark-balek) · [Architecture](#architecture) · [Reconciliation](#reconciliation) · [Windows setup](#windows-setup) · [Medicare import](#medicare-import) · [REST API](#rest-api) · [Testing](#testing) · [Limitations](#limitations)

## Example: Mark Balek

Search for National Provider Identifier (NPI) `1952557316`, choose **View Profile**, then **Compare Sources**. The verified snapshot produced **five agreements and two additional findings**.

| Evidence | What CareFlow showed |
| --- | --- |
| Name and credential | Both sources reported Mark Balek. `M.D.` and `MD` normalized to the same credential. |
| Specialties | NPPES reported “Internal Medicine, Cardiovascular Disease” and Medicare reported “Cardiovascular Disease (Cardiology)”. Both mapped to `207RC0000X`. Nuclear Cardiology (`207UN0901X`) remained a separate NPPES specialty. |
| Oak Park, IL | `7035 NORTH AVE` and `7035 N AVE` shared ZIP+4 `60302-1015`. Once the location matched, the phone numbers agreed after formatting. |
| Schaumburg, IL | Only NPPES reported `804 E WOODFIELD RD, SUITE 100`. CareFlow retained the office and its phone without comparing it to Oak Park. |

## Architecture

```mermaid
flowchart LR
    UI["React 19 · TypeScript · Vite"] -->|REST / JSON| API["Spring Boot 4 · Java 21"]
    API -->|RestClient| NPPES["CMS NPPES API v2.1"]
    API -->|Indexed NPI lookup| PG[("PostgreSQL 17")]
    API -->|Spring Data| Mongo[("MongoDB 8")]
    CMS["CMS Care Compare CSV"] -->|Manual download| Import["PowerShell import"]
    Import -->|COPY and transactional replacement| PG
    Fixtures["Simulated JSON fixtures"] -->|Opt-in initialization| Mongo
```

- **Frontend** — [React Router, native fetch, and CSS](frontend/src) support specialty and location search, direct NPI lookup, keyboard navigation, and responsive comparison cards. Returning from a profile restores search results.
- **Real sources** — Spring MVC queries the [NPPES registry](https://npiregistry.cms.hhs.gov/api-page) for individual providers. Spring JDBC reads the local Medicare snapshot through a non-unique NPI index. Flyway manages the [schema](src/main/resources/db/migration).
- **Demonstration sources** — Separate MongoDB collections hold [synthetic EHR, payer, and claims records](src/main/resources/simulated). The demonstration tab has independent findings and counts. Historical service totals do not establish current practice. Fixtures contain no patient information.

![Cardiovascular Disease search in Schaumburg, Illinois, with 15 NPPES results and a provider card](docs/screenshots/search.png)

## Reconciliation

1. [ProviderComparisonService](src/main/java/io/github/youssefegh/careflow/ProviderComparisonService.java) retrieves one NPI across sources. It distinguishes a missing record from a failed lookup and compares real and simulated evidence independently.
2. It retains original values while normalizing names, credentials, specialties, addresses, and phones. [SpecialtyNormalizer](src/main/java/io/github/youssefegh/careflow/SpecialtyNormalizer.java) uses explicit aliases and taxonomy codes. Duplicate enrollment contacts do not count as independent corroboration.
3. It matches practices using street, city, state, unit, and available postal evidence. Distinct suites remain separate. Only uniquely paired practices receive a phone comparison.
4. [UnifiedProviderService](src/main/java/io/github/youssefegh/careflow/UnifiedProviderService.java) builds the profile on demand. Administrators can filter findings, inspect raw evidence, and see which sources support a value.

| Classification | Interpretation | Dashboard category |
| --- | --- | --- |
| `EXACT` | Reported values agree as supplied. | Agreement |
| `FORMAT_EQUIVALENT` | Normalization or a reviewed mapping establishes agreement. | Agreement |
| `ADDITIONAL` | A source contributes another specialty or practice. | Additional information |
| `CONFLICTING` | Comparable values disagree. Neither is presumed incorrect. | Requires review |
| `AMBIGUOUS` | The evidence cannot establish a unique match. | Requires review |
| `MISSING` | One or both sides lack information. A lone value is uncorroborated. | Completeness gap |

![NPPES and Medicare evidence for Mark Balek with five agreements, two additional findings and side-by-side practice details](docs/screenshots/comparison.png)

![Simulated EHR and payer comparison filtered to the ambiguous name finding, with historical claims shown separately](docs/screenshots/demonstration.png)

## Windows setup

Install Git, a JDK 21 with `JAVA_HOME` configured, Node.js 22.12+ with npm, and Docker Desktop with Linux containers and Compose v2. Start Docker Desktop. The repository includes the Maven wrapper. No local PostgreSQL or MongoDB installation is needed.

### 1. Configure local credentials

Run in PowerShell. Skip the copy if you already have a local `.env`.

```powershell
git clone https://github.com/YoussefEgh/CareFlow.git
Set-Location CareFlow
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
notepad .env
```

Replace `PG_USER`, `PG_PASSWORD`, `MONGO_USER`, and `MONGO_PASSWORD` placeholders with local usernames and unique passwords. Use simple alphanumeric usernames and long, randomly generated hexadecimal passwords to avoid quoting differences. Keep `.env` untracked.

Compose reads `.env` for substitution. The Spring `local` profile separately imports it from the working directory, so run backend commands from the repository root. Environment variables can override file values. Existing volumes retain the credentials used at initialization.

### 2. Start the databases and backend

```powershell
docker compose up -d --wait
docker compose ps
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
```

PostgreSQL and MongoDB bind to loopback ports `5432` and `27017`. Wait for Spring Boot on port `8080`. The first startup creates the Medicare tables through Flyway. Search works before import, but the empty snapshot cannot corroborate registry records.

**Optional demonstration data.** Set `$env:CAREFLOW_SIMULATED_DATA_ENABLED = "true"` in this terminal before starting Spring Boot. Stable document IDs make repeated initialization safe. Remove the variable with `Remove-Item Env:CAREFLOW_SIMULATED_DATA_ENABLED` before subsequent starts. This leaves seeded documents in MongoDB.

### 3. Start the frontend

Open a second PowerShell terminal in the repository root.

```powershell
Set-Location frontend
npm.cmd ci
npm.cmd run dev
```

Open [localhost:5173](http://localhost:5173) or the URL printed by Vite. Its [development proxy](frontend/vite.config.ts) forwards `/api` to `127.0.0.1:8080`. Try **Cardiovascular Disease**, **Schaumburg**, **IL**, or use the NPI above.

To stop, press `Ctrl+C` in both terminals, then run `docker compose down` from the root. Named volumes persist.

## Medicare import

1. Download **National Downloadable File (CSV)** from the [CMS Doctors and Clinicians catalog](https://data.cms.gov/provider-data/dataset/mj5m-pzi6). Save the unmodified CSV outside the repository. CMS publishes one row per clinician, enrollment, group, and address combination.
2. Complete the first backend startup above. Keep Compose running and allow enough Docker disk space for staging, the previous snapshot, indexes, and transaction logs.
3. From the repository root, run the [import script](scripts/import-medicare.ps1). Adjust the path if CMS supplied a different filename.

```powershell
.\scripts\import-medicare.ps1 -CsvPath "$env:USERPROFILE\Downloads\DAC_NationalDownloadableFile.csv"
```

The script streams the CSV into PostgreSQL through `psql` in the PostgreSQL container, checks the exact header and row constraints, and reports `COPY` with a row count. Only a successful, nonempty upload proceeds to transactional replacement. **Rerunning replaces the local Medicare snapshot.** Failed promotion rolls back. A hard interruption can leave isolated staging rows. Lookups may briefly wait during replacement.

Reopen the example profile to check source availability. The verified row count applies to one download and may change with CMS releases.

## REST API

All routes use `GET` and return JSON. The local base URL is `http://localhost:8080`.

| Route | Inputs and response |
| --- | --- |
| `/api/providers` | Required query parameters `specialty`, `city`, and two-letter `state`. Returns a list of individual providers with matching practices, or `[]`. |
| `/api/providers/{npi}` | Live NPPES record with all reported specialties and practice locations, excluding mailing addresses. |
| `/api/providers/{npi}/profile` | Consolidated values, classifications, supporting evidence, practice phones, source status, and separate demonstration summary. |
| `/api/providers/{npi}/comparison` | Real and demonstration findings, original and normalized evidence, and underlying source records. |
| `/api/providers/{npi}/simulated-sources` | Separate EHR, payer, and claims arrays. Absent records return empty arrays. |

NPIs must contain exactly ten digits. Invalid inputs return `400`. Direct NPPES lookup returns `404` for an absent individual. Search and direct lookup return `502` for registry failures. Profile and comparison responses can return `200` with partial data. Inspect `sourceStatus` for `AVAILABLE`, `MISSING`, or `UNAVAILABLE`.

```powershell
Invoke-RestMethod 'http://localhost:8080/api/providers?specialty=Cardiovascular%20Disease&city=Schaumburg&state=IL'
Invoke-RestMethod 'http://localhost:8080/api/providers/1952557316/profile' | ConvertTo-Json -Depth 10
```

## Testing

Run from the root with Docker Desktop running. The default backend suite uses Testcontainers. For the full suite, also start the Compose databases, configure `.env`, and allow internet access to NPPES. Leave demonstration initialization disabled during tests.

```powershell
# Default backend suite, excluding opt-in external checks
.\mvnw.cmd test

# Full backend suite, including authenticated local database and live NPPES checks
.\mvnw.cmd "-Dcareflow.localSmoke=true" "-Dcareflow.nppesIntegration=true" test

# Frontend regression tests and TypeScript production build after npm ci
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
```

The [local smoke test](src/test/java/io/github/youssefegh/careflow/LocalDatabaseSmokeTest.java) checks authenticated access without changing database records. The frontend suite uses Vitest and jsdom with mocked responses.

In the previous verification, 45 backend tests and 7 frontend tests passed. The production build succeeded. A separate live browser check covered five providers, search restoration, filters, simulation isolation, and layouts at 375, 768, and 1440 pixels.

| Real-source agreements | Additional | Conflicting | Ambiguous | Missing | Total |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 13 | 18 | 0 | 9 | 6 | **46** |

These counts describe five lookups. They do not measure national directory accuracy. One provider had no Medicare record in the imported snapshot.

## Limitations

- NPPES search retrieves at most 200 records before local filtering. The `X-NPPES-Search-Limit` header communicates the cap. Narrow broad searches because there is no pagination.
- NPPES is live while Medicare is refreshed manually. Differences can reflect reporting dates, coverage, or legitimate additional locations.
- Conservative matching leaves uncertain cases for review. The application does not choose a winner for unresolved conflicts or persist administrator decisions.
- This local development application has no authentication. The EHR, payer, and claims examples are synthetic and do not verify insurance participation or current service activity.
