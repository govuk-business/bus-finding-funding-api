# Architecture

What the funding data API does, how a request passes through it, and why it is built the way it is.

## What it is for

GOV.UK Business is building Find funding, a website where a business answers a few questions and is shown the funding it could apply for: loans, grants and equity investment.

This API holds the funding schemes and publishes them as JSON. Its clients are Find funding, which reads the schemes, and the Funding admin, the staff website that loads and changes them. Keeping the schemes behind an API means other services can use the same data later, and the work of collecting and checking schemes can change without the website changing.

It is a prototype. Schemes can be read, and added, changed and closed, one at a time or as a set. See [application ADR-008](https://gov-uk.atlassian.net/wiki/spaces/GDSBU/pages/6125355052) for what was decided and why, and [planned endpoints](planned-endpoints.yaml) for how the endpoints look.

```mermaid
flowchart LR
    business([A business]) --> website["Find funding<br/>Node.js website"]
    website -- "GET /v1/schemes<br/>with a token" --> api["Funding data API<br/>this repository"]
    api --> database[("Postgres<br/>the schemes")]
    workbook["One Platform schema workbook<br/>kept by TPX and DBT"] -. "uploaded by staff" .-> admin["Funding admin<br/>staff website"]
    admin -- "POST /v1/scheme-changes<br/>with a token" --> api
```

The schemes come from a workbook kept by TPX and the Department for Business and Trade. Staff upload it to the [Funding admin](https://github.com/govuk-business/bus-finding-funding-admin), which shows what it would change and, when they confirm, sends the changes to this API as one set. Where the data comes from in future is being worked out in [FF-191](https://gov-uk.atlassian.net/browse/FF-191).

## The parts

| Part | What it is |
| ---- | ---------- |
| Language | Java 25 |
| Framework | Spring Boot 4: Spring MVC for the endpoints, Spring Security for tokens |
| Database | PostgreSQL 18, read with SQL through Spring's `JdbcClient`. Schemes are saved with database mapping classes, through Hibernate |
| Database changes | Flyway, from the SQL files in `src/main/resources/db/migration` |
| Specification | OpenAPI 3.1, produced from the code by springdoc and shown with Swagger UI |
| Build | Gradle, with Spotless for the code style |
| Tests | JUnit, against a real Postgres database started by Testcontainers |
| Hosting | A container image. Heroku for the prototype, then the GOV.UK Business platform on AWS |

## How a request passes through

A request for schemes goes through the same steps every time.

```mermaid
sequenceDiagram
    participant C as Client
    participant F as Filters
    participant S as Spring Security
    participant R as SchemeResource
    participant V as SchemeService
    participant P as SchemeRepository
    participant D as Postgres
    C->>F: GET /v1/schemes?type=loan, with a token
    F->>S: adds headers, refuses plain HTTP
    S->>R: checks the token and works out its roles
    R->>V: checks the role and the filter names
    V->>P: checks the types asked for
    P->>D: one SQL query
    D-->>P: each scheme, already as JSON
    P-->>V: schemes
    V-->>R: the list, with its count
    R-->>C: 200, JSON
```

1. **Filters** (`config/ResponseHeadersFilter`, `config/HttpsOnlyFilter`) run first. They add the headers every response has, and refuse a request that arrived over plain HTTP.
2. **Spring Security** (`config/ResourceServerConfiguration`) checks the token: its signature, that it has not expired, who issued it and who it is for. `config/TokenRolesConverter` turns the token's contents into roles. A request with no valid token stops here with status 401.
3. **The resource** (`resource/SchemeResource`) is the endpoint. Spring checks the role named in its `@PreAuthorize` before the method runs. The method reads the request and calls the service. It holds no rules and no SQL.
4. **The service** (`service/SchemeService`) holds the rules: which types are allowed, and what happens when a scheme does not exist.
5. **The repository** (`jpa/repository/SchemeRepository`) runs one SQL query. The database builds each scheme as JSON, and the repository reads that into a `Scheme`.
6. **Errors** take a different way back. An error in the request is an `ApiException`, and `resource/ApiExceptionHandler` turns it into a response. A refusal by a filter or by Spring Security is written by `config/ProblemWriter`.

### How a scheme is added

A request to add a scheme, `POST /v1/schemes`, passes through the same layers, with more checks.

1. **Spring Security** refuses any request that is not a read unless its token has the write role. (The one exception is below, in [When a page has not changed](#when-a-page-has-not-changed).) It does this before the request's contents are read.
2. **The resource** takes the scheme as it was sent, the service and the token's identifier from the token, and the person from the `X-Changed-By` header. `service/WhoMadeChanges` leaves the person out, and does not read the header, when the `RECORD_WHO_MADE_CHANGES` setting is off.
3. **The checks** (`service/SchemeChecker`) read the scheme one property at a time and collect every problem, so that the person who sent it can put them all right at once. The rules began as those of the TypeScript API's import, and the Funding admin checks a workbook by the same rules, so a row it passes is not refused here for the same reason.
4. **The service** saves the scheme, reads it back in the published format, and records the change. All of that is one transaction: if any part fails, nothing is saved.

If two requests add the same ID at the same moment, the database lets only one through, and the other gets status 409. An ID that was used by a scheme that is no longer held is refused too, because the history of that scheme is kept and the two would be mixed.

### How a scheme is changed

A request to change a scheme, `PUT /v1/schemes/{id}`, takes the same way. It sends the whole scheme, and the version it was made from.

- **The version** is the number of changes in the scheme's history. It is not held anywhere else, so the two cannot differ. It is sent in the `ETag` header when a scheme is read or added, and comes back in the `If-Match` header. The response to a change does not give it: the HTTP standard allows that only when what was sent is saved exactly as it was, and the API puts lists in order.
- **A migration can change what a scheme says**, for example by changing which districts are in a county. After each migration, `db/migration/afterEachMigrate.sql` gives a new version, of kind `loaded`, to any scheme that is no longer as its history says. Schemes can be read while a migration runs, but not changed, and the new versions are saved together with the migration. So nobody can save a change made from what a scheme said before.
- **No change can be lost.** The service holds the scheme's row until the change is saved, so two changes to one scheme are made one after the other. The second was made from a version that is now out of date, so it is refused with status 412.
- **The ID, the type and the origin cannot change.** The checks report an attempt to change one like any other problem.
- **What is recorded** is found by reading the scheme before and after, in the published format. If it is the same, there is no new version.
- **A scheme is always sent in full**, even to a client that says it already has that version. If a migration fills in a new property before the code that publishes it is live, a client that read a scheme in between has the new version without the property. An answer of "not modified" would leave it without. [Guidelines for developers](../guidelines.md#adding-an-endpoint-that-changes-data) says how to avoid that.

### How a set of changes is saved

A request with several changes, `POST /v1/scheme-changes`, is handled by `service/ChangeSetService`. It uses the same checks and saves schemes in the same way, in one transaction.

- **A check makes every change and then undoes them all.** It runs the same code as a save, so it cannot say one thing and a save do another. Nobody else sees the changes. It does hold the schemes while it runs, so a change to one of them waits until the check has finished.
- **The version of each scheme** goes out with the check and comes back with the save, as the `ETag` does for one scheme. The versions are compared before the rules are checked. If any is out of date, nothing is saved.
- **Schemes are held, and added, in order of ID**, so that two sets sent at once cannot each wait for the other.
- **New schemes are added first without `replacedBy`**, if they name another new scheme. The database needs a scheme to be there before another can name it.
- **If another request adds a scheme with the same ID at the same moment**, the set is tried again from the start. The scheme is there by then, so it is reported in the usual way.
- **The history** has the same `change_set_id` for each change the set made.

### The layers

These are the layers in [Guidelines for developers](../guidelines.md#layers). The package names, and much of the structure, follow the Ministry of Justice's HMPPS services.

## The data

A scheme is spread over several tables, because loans, grants and equity investment have different details.

```mermaid
erDiagram
    schemes ||--o| loan_details : "if a loan"
    schemes ||--o| grant_details : "if a grant"
    schemes ||--o| equity_details : "if equity"
    schemes ||--o{ scheme_eligibility : "who can apply"
    schemes ||--o{ scheme_sectors : "open to"
    schemes ||--o{ scheme_purposes : "can be used for"
    schemes ||--o{ scheme_areas : "available in"
    schemes ||--o| scheme_pages_unchanged : "page last found unchanged"
    scheme_areas }o--|| areas : "is one of"
    areas ||--o{ county_districts : "a county's districts"
```

- **`schemes`** holds what every scheme has: its name, provider, summary, status, amounts and dates.
- **Where a scheme came from** is in the `origin_kind` and `origin_reference` columns of `schemes`: a workbook, the validator or a person who typed it in, and the source's own reference. It is not published. `GET /v1/scheme-origins` gives it to a client with the write role. By default a row has the One Platform workbook as its origin, as every scheme copied from the TypeScript API did. The API always gives one. The columns are not the same as `source_type`, which says how a scheme was found.
- **`loan_details`, `grant_details`, `equity_details`** hold what only one type has. The database stops a loan having grant details.
- **The list tables** (`scheme_sectors`, `scheme_purposes`, `scheme_areas` and others) hold the lists. An empty list means "open to all", which is why a filter also matches a scheme with no rows.
- **The fixed lists** (`funding_types`, `sectors`, `purposes`, `areas` and others) hold the allowed values. The migrations fill them, and `GET /v1/lists` publishes them, so a caller does not keep a copy of its own.
- **`scheme_changes`** is the history of each scheme, which `GET /v1/schemes/{id}/history` gives. Each row is a change: the scheme as it was published afterwards, the service, the token's identifier, the person's work email address and the time. No row is ever deleted, and a version's number is its place among the scheme's rows. It is not linked to `schemes`, so a record outlives its scheme. Schemes that came from an import have a first row of kind `loaded`, which the database function `record_loaded_schemes()` adds. The migration that creates the function runs it, so does every later migration, and so did each copy from the TypeScript API.
- **`scheme_pages_unchanged`** holds the last day each scheme's page was read by the validator and had not changed, with the page's address, the service and the token's identifier. See [When a page has not changed](#when-a-page-has-not-changed).
- **`county_districts`** says which districts are in each county. A scheme for a county is published as its districts.
- **`area_groups` and `area_group_members`** hold the combined authorities and metropolitan counties, and the local authorities in each. `GET /v1/lists` publishes them as `areaGroups`, so that a client can turn a name such as "South Yorkshire" into its councils. A scheme never holds a group, only the councils. That is why groups are not in `areas`.

The tables are created by the Flyway files in `src/main/resources/db/migration`. The first four came from the TypeScript API this replaced, unchanged. Flyway does not run when the API starts. It runs in a separate **release step**, before a new version goes live, so that a slow change to the database cannot stop the API starting. Locally, the `dev` profile runs it at start-up for convenience.

### When a page has not changed

`PUT /v1/schemes/{id}/page-unchanged` records the day a service read a scheme's page and found it had not changed. It is published as `pageUnchangedOn`.

- **It is held beside the scheme, in a table of its own.** Recording it is not a change that anyone approved, so it makes no version, and the `ETag` stays the same. If it made one, a weekly run would fill the history, and would stop anyone who was changing a scheme at the time.
- **The history leaves it out**, in `SchemeWriter` and in `record_loaded_schemes()`. The two must agree, or each migration would give every scheme a new version.
- **It is apart from `checkedOn`**, which says a person checked the details with the provider. A page that says the same as before is weaker evidence than that.
- **It belongs to one address.** The address is held with it, and it is published only while the scheme still has that address. The service also says which address it read, so a scheme that is given another page during a run is not marked wrongly.
- **It has a role of its own**, so that the validator's token can do this and nothing else. The role counts only from a key on the list, as the write role does, because what it records is published.

### Personal data

The history holds the work email address of each person who changed a scheme, when the `RECORD_WHO_MADE_CHANGES` setting is on.

**On Heroku it is off** ([FF-266](https://gov-uk.atlassian.net/browse/FF-266)). We are not approved to hold staff email addresses outside our own AWS account. While it is off:

- a change does not need the `X-Changed-By` header, and if one is sent it is not kept or logged
- the name in `checkedBy` is not kept either, and one held from before is removed by the scheme's next change
- the history still says what changed, when, and which service and token sent it
- the database accepts a change that names nobody (migration `V10`). With the setting on, the API refuses one, as it did before

This is a proof of concept, and the data is expected to be loaded again before real use, so nothing is lost that is needed. Turn the setting on in AWS. The rest of this section applies from then. Once the API runs only in AWS with the setting on, a new migration can make the database refuse a change that names nobody again.

The name of whoever last checked a scheme with its provider (`checkedBy`) is free text, so it could be a person's name too. It is empty for every scheme that came from the workbook. It is held with the scheme and in the history. It is not in the published format, and only a client with the write role can read it.

- **Why the address is held:** to show who approved what was published.
- **Who can see it:** a service whose token has the write role, and anyone who can read the database. It is never written to the logs.
- **How long it is kept:** two years after the change. The address is then removed from the history, and so is `checkedBy`. The rest of the record is kept. The scheme itself keeps `checkedBy`, which says who last checked the details it has now, until the next check replaces it.
- **Who agreed that:** the Lead Technical Architect for GOV.UK Business, on 16 December 2026. The owner of the funding data is not yet named ([GDSBU-131](https://gov-uk.atlassian.net/browse/GDSBU-131)), and should confirm it.
- **How it is removed:** `service/PersonalDataRemover` runs a minute after the API starts, and every six hours after that. It logs how many records it removed something from, and never what. The time is the `PERSONAL_DATA_KEPT_FOR` setting. `personal_data_removed_at` in `scheme_changes` says when it was done.
- **A name that has been removed does not come back by itself.** `record_loaded_schemes()` does not take its absence for a change. If the scheme does change, its new record has the name from the scheme, and is kept for two years in its turn.
- **Backups** hold the addresses too, for as long as each backup is kept. The [runbook](runbook.md#backups) says how long that is.

### Why the SQL builds the JSON

`SchemeRepository` has one long query that returns each scheme as finished JSON. That is unusual in a Spring service, and deliberate.

- It is the TypeScript API's query, unchanged, so the published JSON stayed the same when Find funding moved over.
- Reading a scheme through database mapping classes (JPA) would take a query for the scheme, one for its details and one for each of seven lists. The SQL takes one.

Saving is different. `SchemeEntity` maps a scheme to its tables, and Hibernate works out the SQL that saves it. It is never used for reading.

## Who can call it

Every request needs a token, apart from a short list of open paths: the health checks, `/info`, the specification and its documentation. The list is `OPEN_PATHS` in `config/ResourceServerConfiguration`. Anything not on it needs a token, so a new path is closed unless someone opens it.

A token is a signed statement of who the client is, what it may do, and when it expires (a JSON Web Token). For now the team issues tokens itself, signed with private keys. The API holds only the public keys, one for each holder of a private key, so it can check a token but cannot issue one. The [README](../README.md#tokens) explains how tokens are made and replaced.

Each endpoint says which role it needs. `FUNDING_DATA__RO` allows reading. `FUNDING_DATA__RW` allows changing schemes, and reading as well. `FUNDING_DATA__PAGE_UNCHANGED__RW` allows reading, and recording that a page has not changed. A test fails the build if an endpoint has no role and is not on a short named list.

The roles are written into a token by whoever signs it, and each developer who calls the API has a key. So the two roles that change anything count only in a token signed with a key that is allowed to carry them. Those keys are listed by fingerprint in the `TOKEN_WRITE_KEYS` setting, and on Heroku the only one is the key that signs the tokens of the staff website and the funding validator. `config/WriteKeyValidator` makes the check, and logs each token it refuses. With no key on the list, no token can change anything. This is decision 10 of [application ADR-008](https://gov-uk.atlassian.net/wiki/spaces/GDSBU/pages/6125355052). It goes when tokens come from a managed service on AWS, which decides which client has which role.

| The request has | Status |
| --------------- | ------ |
| No token | 401, "Token required" |
| A token that is expired, signed with another key, or for another service | 401, "Token not recognised" |
| A token with a role that changes anything, signed with a key that is not allowed to carry it | 401, "Token not recognised" |
| A valid token without the role | 403, "Not allowed" |
| A token with a role that changes anything, that does not say which client it is for, or has no identifier | 401, "Token not recognised", because a change could not be recorded against it |
| A valid token with the role | The endpoint runs |

This is a stop-gap. When the API moves to AWS, tokens will come from a managed service. Two things change then: how a token is checked, and how its contents become roles. The endpoints and their roles stay the same.

### Decisions that look odd until you know why

- **CSRF protection is switched off.** It protects a site that a browser signs in to with a cookie. This API has no cookies and no sessions. A test checks that no response sets a cookie, so the decision is looked at again if that ever changes.
- **Plain HTTP is refused, not sent on to HTTPS.** A client that sends its token over plain HTTP has already exposed it. A redirect would hide that mistake.
- **A path that does not exist gets 401 without a token, not 404.** Nothing about the API is shown to a caller who has not proved who they are.

## Errors

Every error is JSON in the [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem format, with a `title`, a `status` and sometimes a `detail`.

- **An error in the request** is a subclass of `ApiException`. That class is sealed: it lists every such error, and the build fails if one is added without `ApiExceptionHandler` saying which response it gets.
- **A scheme that breaks the rules** gets one response with a list of `errors`. Each has a pointer to the value that is wrong, a code that does not change and a description.
- **An error Spring raises itself**, such as a method the API does not have, keeps its proper status.
- **Anything else** is a failure of the API. It is logged, and the client gets status 500 with no detail.

## The specification

The OpenAPI specification is produced from the code, so it cannot drift from what the API does. The annotations on `SchemeResource` and on the records in `dto` supply the descriptions.

A property that can be missing is marked `@Nullable` in the code. The specification is produced from the same mark, and a test checks every property of a scheme is either required or may be missing.

## Settings

Every setting is an environment variable, listed in `src/main/resources/application.yml` and in the [README](../README.md#settings). Nothing is read from anywhere else, so the same image runs on a laptop, on Heroku and on AWS.

There are three Spring profiles:

| Profile | What it changes | Used |
| ------- | --------------- | ---- |
| `dev` | Runs the migrations at start-up, and connects to the local database without encryption | On a laptop |
| `test` | The same, for the tests | By the tests |
| `release` | Runs the migrations, serves nothing, and stops | In the release step |

## How it runs

The `Dockerfile` builds two images from the same code:

- **`web`** is the API.
- **`release`** runs the database migrations and stops. It runs before a new version of the API goes live.

The API keeps nothing in memory between requests and nothing on disk, so any number of copies can run side by side.

For the prototype it runs on Heroku, as the app `govuk-business-funding-data`, with its own database. Each change merged to `main` is deployed by GitHub Actions, which pushes the two images to Heroku and releases them. The plan is to move to the GOV.UK Business platform on AWS, where the same images can run. The [README](../README.md#deploy-to-heroku) describes the deploy, and the [runbook](runbook.md) how to look after it.

## How it is tested

The tests start the whole API and call it over HTTP, against a real Postgres database in Docker. There is no in-memory database, because the SQL relies on Postgres, and the most likely mistakes are in how the parts fit together. A part is replaced in a test only to cause something that cannot be caused from outside, such as a failure of the database.

Three things are worth knowing:

- **The files in `src/test/resources/expected` were recorded from the TypeScript API this replaced.** The tests check this API still returns exactly the same, so the published format cannot change by accident. Change them only with a change to the format that Find funding has agreed to.
- **Each endpoint is tested in three groups:** security, validation and the working cases.
- **Some tests guard a rule, not a feature.** One fails if an endpoint has no access rule. One fails if a fixed list in the code differs from its table. One fails if any response sets a cookie.

## Decisions

| Decision | Why | Where it is recorded |
| -------- | --- | -------------------- |
| Java on Spring Boot | Java is a core language in the GDS Way, and the developers joining the team are Java developers. The prototype was started in Kotlin and moved | [FF-208](https://gov-uk.atlassian.net/browse/FF-208) |
| The structure of the HMPPS services, without their libraries | Their conventions are proven and open. Their build plugin and library are tied to HMPPS sign-in and hosting | [FF-207](https://gov-uk.atlassian.net/browse/FF-207) |
| SQL for reading schemes | One query, carried over from the TypeScript API, so the published JSON stayed the same | [Guidelines](../guidelines.md#layers) |
| Tokens the team signs itself | A stop-gap until tokens come from a managed service on AWS | [README](../README.md#tokens) |
| The same published JSON as the TypeScript API it replaced | Find funding moved over by changing a setting | [README](../README.md#differences-from-the-typescript-api-it-replaced) |

## What is not here yet

- Deployment to AWS.
- A check for null in the build ([FF-209](https://gov-uk.atlassian.net/browse/FF-209)).
