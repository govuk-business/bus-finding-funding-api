# Funding data API (bus-finding-funding-api)

A JSON API over the funding schemes that UK businesses can apply for: loans, grants and equity investment. It is owned by the GOV.UK Business team (code owners: `@govuk-business/govuk-business-finding-funding-dev`).

This is a prototype. It began as a copy of the two read endpoints of the [TypeScript funding data API](https://github.com/govuk-business/business-finding-funding-api), in Java and [Spring Boot](https://spring.io/projects/spring-boot), and has replaced it. Schemes are added and changed through it as well, by the [Funding admin](https://github.com/govuk-business/bus-finding-funding-admin). See Jira [FF-207](https://gov-uk.atlassian.net/browse/FF-207). It is written in Java 25, one of the core languages in the [GDS Way](https://gds-way.digital.cabinet-office.gov.uk/standards/programming-languages.html). It was started in Kotlin and moved to Java: [FF-208](https://gov-uk.atlassian.net/browse/FF-208) is the choice of language.

It reads the schemes from a [Postgres](https://www.postgresql.org/) database, with the tables and the SQL it took over from the TypeScript API, and publishes the same JSON. The tests check this against responses recorded from that API.

New to the code? Read [guidelines.md](guidelines.md) first.

## Documentation

New to this repository? Start with [Getting started](docs/getting-started.md), then read the [Architecture](docs/architecture.md). The [docs folder](docs/README.md) lists everything, including the [guidelines](guidelines.md) to follow when changing the code.

This README is the reference for settings, commands and tokens.

## What it includes

| Path | Purpose |
| ---- | ------- |
| `/v1/schemes` | Lists the schemes. Filter with `type`, `sector` and `purpose`, repeating a filter to match any of its values, for example `?type=loan&type=grant`. Needs a token |
| `POST /v1/schemes` | Adds a scheme. Needs a token with the write role. See [Add a scheme](#add-a-scheme) |
| `PUT /v1/schemes/{id}` | Changes or closes a scheme. Needs a token with the write role. See [Change or close a scheme](#change-or-close-a-scheme) |
| `POST /v1/scheme-changes` | Checks or saves several changes to schemes as one set. Needs a token with the write role. See [Send several changes as one set](#send-several-changes-as-one-set) |
| `/v1/schemes/{id}` | One scheme. Needs a token |
| `PUT /v1/schemes/{id}/page-unchanged` | Records the day a scheme's page was read and had not changed. Needs a token with a role of its own. See [Record that a page has not changed](#record-that-a-page-has-not-changed) |
| `/v1/schemes/{id}/history` | Every version of a scheme, and who made each change. Needs a token with the write role. See [See the history of a scheme](#see-the-history-of-a-scheme) |
| `/v1/scheme-origins` | Where each scheme came from, and what else is held but not published. Filter with `id`, `kind` and `reference`. Needs a token with the write role. See [Where schemes came from](#where-schemes-came-from) |
| `/v1/lists` | The allowed values for each list a scheme uses, such as the sectors and the areas, with the code and name of each value. Also the combined authorities and metropolitan counties, with the local authorities in each. Needs a token |
| `/openapi.json` | The OpenAPI 3.1 specification, produced from the code |
| `/docs` | Documentation, using Swagger UI |
| `/` | Redirects to `/docs` |
| `/health` | Health check that returns status 200 with `"status":"UP"`, or status 503 if the database cannot be reached. `/health/liveness` and `/health/readiness` are also there for a platform that wants them |
| `/info` | The build number and commit the API was built from |
| `/robots.txt` | Stops search engines crawling the API |

- Reading the schemes and the lists needs a token with the role `FUNDING_DATA__RO`. See [Tokens](#tokens).
- Adding or changing a scheme, and reading the history of one or where schemes came from, need a token with the role `FUNDING_DATA__RW`, which can also read. See [The write role](#the-write-role). On Heroku only the staff website's key may carry that role, so a developer can do these only on a laptop.
- Any path not in the table above also needs a token, so a new endpoint cannot be left open by mistake.
- Errors use the [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem format. Filters that are not recognised are errors, not ignored.
- The client that asked for a scheme response can cache it for 5 minutes, and the lists for an hour, because they change only when a migration adds a value. Shared caches cannot keep either. The history of a scheme, and where schemes came from, are not cached at all, because they can hold personal data.
- Every response sends an `X-Robots-Tag: noindex, nofollow` header, and a `Content-Security-Policy` header that allows nothing to load except on the documentation page.

## How the code is organised

The layout follows the Ministry of Justice's HMPPS services, which are written in Kotlin. Their structure and conventions are kept here in Java. [guidelines.md](guidelines.md) explains them.

| Folder or file | Purpose |
| -------------- | ------- |
| `src/main/java/.../resource` | The endpoints, and the class that turns errors into problem responses |
| `src/main/java/.../service` | The rules: which filters are valid, what happens when a scheme is not found, and the checks on a scheme that is sent |
| `src/main/java/.../jpa` | The class that maps a scheme to its tables, for saving it |
| `src/main/java/.../jpa/repository` | Reads the schemes from the database, and saves them |
| `src/main/java/.../dto` | The published format of a scheme and of an error |
| `src/main/java/.../constants` | Fixed lists, such as the types of funding, and the role names |
| `src/main/java/.../config` | Settings: token checking, response headers, the specification and the database address |
| `src/main/resources/application.yml` | Every setting, with the environment variable it comes from |
| `src/main/resources/db/migration` | The SQL that creates the tables and fills the fixed lists, run by Flyway |
| `src/test` | The tests. `src/test/resources/expected` holds responses recorded from the TypeScript API, which this API must still match |
| `scripts/` | Make a key pair, issue a token, get a token for yourself, change the keys the API on Heroku accepts, deploy to Heroku |
| `http/` | Saved requests for IntelliJ's HTTP Client, which check their own answers |
| `Dockerfile`, `compose.yaml` | The container images, and a local database |

## Tokens

A client sends a token with every request for schemes:

```sh
curl -H "Authorization: Bearer $FUNDING_API_TOKEN" http://localhost:8080/v1/schemes
```

A token is a signed statement of who the client is, what it may do and when the token expires (a JSON Web Token). We issue tokens ourselves for now, signed with private keys the team holds. The API holds only the matching public keys, so it can check a token but cannot issue one. It has one public key for each holder of a private key: the **Issue a token** workflow, and each developer who calls it from the command line. Taking a public key away stops every token signed with its private key, and no others. When the API moves to AWS, tokens will come from an AWS managed service instead. Two things will change then: how a token is checked (`jwtDecoder` in `ResourceServerConfiguration`), because such a service publishes its keys at an address and replaces them from time to time, and how a token's contents become roles (`TokenRolesConverter`). The endpoints and their roles should not need to change.

The API refuses a token, with status 401, unless it:

- is signed with one of our private keys
- has not expired, and has an expiry time
- was issued by us, for this API

A valid token without the role an endpoint needs gets status 403.

### The write role

There are three roles:

- `FUNDING_DATA__RO` allows reading.
- `FUNDING_DATA__RW`, the write role, allows changing schemes, and reading as well.
- `FUNDING_DATA__PAGE_UNCHANGED__RW` allows reading, and one change: [recording that a page has not changed](#record-that-a-page-has-not-changed). It is for the funding validator.

The role is written into a token by whoever signs it, and every developer who calls the API has a key that can sign one. So the API accepts the write role, and the one for unchanged pages, only from a key that is allowed to carry them:

- `TOKEN_WRITE_KEYS` lists those keys, by fingerprint. With none on the list, no token can change anything.
- A token that carries either role and is signed with any other key is refused altogether, with status 401, "Token not recognised". The API logs the attempt, with the key's fingerprint, the client and the token's identifier.
- On Heroku the only key on the list is the one that signs the tokens of the staff website and the funding validator. No developer's key is ever added. A developer's key can still read.
- There is no setting that turns this off. To change schemes on your own laptop, put your local key on the list: see [Get a local token with the write role](#get-a-local-token-with-the-write-role).

The reasons are in [application ADR-008](https://gov-uk.atlassian.net/wiki/spaces/GDSBU/pages/6125355052), decision 10.

### Make a key pair

Once for each place the API runs:

```sh
scripts/create-key.sh
```

This writes `local/token-private.pem` and `local/token-public.pem`. The `local` folder is never committed. Give the API the public key in its `TOKEN_PUBLIC_KEY` setting. Keep the private key secret: anyone who has it can issue tokens. It must never be in a repository, a pull request or a ticket. For the Heroku app, the private key is kept as a secret in GitHub. See [Issue a token for a client on Heroku](#issue-a-token-for-a-client-on-heroku).

### Issue a token

```sh
scripts/issue-token.sh --client find-funding
```

This prints a token for that client, with the role `FUNDING_DATA__RO`, valid for 90 days. Use `--days` for a different life and `--key` for a private key somewhere else.

A token cannot be withdrawn before it expires, other than by removing the public key that checks it, which stops every token signed with that key. So treat a token as a password: hold it only in the client's settings, and keep its life short.

To replace a token before it expires, issue a new one and change the client's setting. Both work until the old one expires, so there is no break in service.

### Issue a token for a client on Heroku

On Heroku a token is issued by the **Issue a token** workflow, so that nobody sees the token or the private key it is signed with.

1. In GitHub, go to **Actions > Issue a token > Run workflow**, and leave the branch as `main`.
2. Choose the client, and how many days the token lasts.
3. If the `tokens` environment asks for approval, another member of the team approves the run.

The workflow signs a token and checks the API accepts it. It then changes two of the client's settings on Heroku in one go: the token, and the API's address, which it sets to `FUNDING_API_URL` from the `tokens` environment. Heroku restarts the client once. Because both change together, the client never has a token for one API and the address of another. If the API refuses the token, the client is not given it. The summary of the run gives the date the token expires. Issue the next one before then.

A client must be on the list in `scripts/install-token.sh`, with its Heroku app, the names of its two settings and its role, before it can be given a token. That list is changed by pull request.

The client that only reads is Find funding (`find-funding`).

The staff website (`funding-admin`) is the one client given [the write role](#the-write-role). The funding validator (`funding-validator`) is given the role that records that a page has not changed. Their tokens are issued by a second job of the same workflow, signed with a key that is kept for them. That key is a secret of a second environment, `write-tokens`, so a second person must approve each run that uses it, and can see from the environment's name what they are approving.

#### Setting it up

This only needs doing once, by someone with admin access to this repository and access to the Heroku apps.

1. In this repository, go to **Settings > Environments** and create an environment called `tokens`. Limit it to the `main` branch, and add the team as required reviewers so that each token needs a second person.
2. Add an environment variable called `FUNDING_API_URL`: the API's address on Heroku, which the first deploy gives as the `heroku` environment's address (without the `/docs` at the end). Clients are given this address with their token.
3. Create a Heroku API key for this workflow only. In Heroku, go to **Account settings > Applications > Authorizations > Create authorization**. Add it to the environment as a secret called `HEROKU_API_KEY`. It must be able to change the settings of each client's app. An authorisation made this way can do whatever your own account can, on every app you can reach, and stops working if your account is closed. If the team is given a Heroku account for automation that can only reach the clients' apps, use that.
4. Make the key pair, store the private key as a secret, give the API the public key, then delete your copy:

   ```sh
   scripts/create-key.sh ~/funding-api-key
   gh secret set TOKEN_PRIVATE_KEY --env tokens --repo govuk-business/bus-finding-funding-api < ~/funding-api-key/token-private.pem
   heroku config:set TOKEN_PUBLIC_KEY="$(cat ~/funding-api-key/token-public.pem)" -a govuk-business-funding-data
   rm -r ~/funding-api-key
   ```

   This replaces every key the API has, which is right only the first time. After that, use `scripts/public-keys.sh` (see [Call the API on Heroku from the command line](#call-the-api-on-heroku-from-the-command-line)).

GitHub does not show a secret to anyone once it is stored, so after this the private key exists only there.

#### Setting up the write key

This was done on 18 December 2026. It is written down for when it needs doing again, for example for a new environment. It needs someone with admin access to this repository and access to the Heroku apps.

1. In this repository, go to **Settings > Environments** and create an environment called `write-tokens`. Limit it to the `main` branch. Add the team as required reviewers and turn on **Prevent self-review**, so that each token needs a second person.
2. Give it the same `FUNDING_API_URL` variable as the `tokens` environment, and a `HEROKU_API_KEY` secret that can change the settings of the staff website and the funding validator. GitHub does not show a stored secret again, so make a new Heroku key and pass it straight to GitHub, so that nobody sees it:

   ```sh
   heroku authorizations:create --description "bus-finding-funding-api write-tokens" --short | gh secret set HEROKU_API_KEY --env write-tokens --repo govuk-business/bus-finding-funding-api
   ```

   The key can do anything your Heroku account can. It is listed, and can be revoked, under **Account settings > Applications** in Heroku.
3. Add an environment variable called `FUNDING_ADMIN_APP`: the name of the staff website's Heroku app.
4. Make the key pair, store the private key as a secret, give the API the public key, let that key carry the write role, then delete your copy:

   ```sh
   scripts/create-key.sh ~/funding-api-write-key
   gh secret set TOKEN_WRITE_PRIVATE_KEY --env write-tokens --repo govuk-business/bus-finding-funding-api < ~/funding-api-write-key/token-private.pem
   scripts/public-keys.sh add ~/funding-api-write-key/token-public.pem
   scripts/public-keys.sh allow-write <the fingerprint create-key.sh printed>
   rm -r ~/funding-api-write-key
   ```

5. Add the key to the [list in the runbook](docs/runbook.md#the-keys-the-api-accepts), by pull request.

Until step 4 is done, no token can change a scheme on Heroku.

To change the workflow's key pair, make a new pair and store its private key as in step 4, but add the public key with `scripts/public-keys.sh add`, not `heroku config:set`. Then issue each client a new token, and remove the old public key with `scripts/public-keys.sh remove`. Clients keep working throughout, because the API accepts both keys until the old one is removed. The fingerprint of each key is in the [runbook](docs/runbook.md#the-keys-the-api-accepts).

### Call the API on Heroku from the command line

A developer who wants to call the API on Heroku has their own key pair. The private key stays on their laptop, and the API is given the public key.

1. Make your key pair, outside the repository:

   ```sh
   scripts/create-key.sh ~/.funding-api-key
   ```

   It prints the key's fingerprint. Keep the private key, `~/.funding-api-key/token-private.pem`, on your laptop only: not in a repository, a shared drive, a backup or a message.
2. Add your public key to the API. Anyone who can change the Heroku app's settings can do this, with the public key file, which is safe to send:

   ```sh
   scripts/public-keys.sh add ~/.funding-api-key/token-public.pem
   ```

   It checks every key before changing the setting, so a mistake cannot stop the API starting. Heroku restarts the API, which takes a few seconds.
3. Add your name and fingerprint to the [list in the runbook](docs/runbook.md#the-keys-the-api-accepts), by pull request.
4. Issue yourself a short token and call the API:

   ```sh
   token="$(scripts/local-token.sh --env heroku)"
   curl -H "Authorization: Bearer $token" https://govuk-business-funding-data-7afd870ca62a.herokuapp.com/v1/schemes
   ```

   `scripts/local-token.sh --env heroku` signs with `~/.funding-api-key/token-private.pem` and also saves the token for the requests in the `http` folder, under the `heroku` environment.

Keep your tokens to a day. A token cannot be withdrawn, other than by removing the public key that checks it.

Your key can read. It cannot change schemes: a token that carries [the write role](#the-write-role) is refused from a developer's key.

When you leave the team, or if your laptop or private key may have been seen by someone else, remove your key at once, and take it off the list in the runbook:

```sh
scripts/public-keys.sh list
scripts/public-keys.sh remove <your fingerprint>
```

The script never removes the last key.

## Settings

All settings are environment variables. `src/main/resources/application.yml` lists them in one place.

| Environment variable | Purpose |
| -------------------- | ------- |
| `TOKEN_PUBLIC_KEY` | The public keys tokens are checked with: the contents of one or more `token-public.pem` files, one after another. A token signed with any of them is accepted. The API does not start without one, or if anything in the setting is not a public key, so it is never left open or short of a key by mistake. On Heroku, change it with `scripts/public-keys.sh` |
| `TOKEN_WRITE_KEYS` | The fingerprints of the public keys that can carry [the write role](#the-write-role) or the role for unchanged pages, with commas or spaces between them. Unset, no token can change anything. Each must be the fingerprint of a key in `TOKEN_PUBLIC_KEY`, as `scripts/public-keys.sh list` shows it, or the API does not start. On Heroku, change it with `scripts/public-keys.sh allow-write` and `stop-write` |
| `TOKEN_ISSUER`, `TOKEN_AUDIENCE` | Who issues the tokens and who they are for. They are `govuk-business` and `funding-data-api` unless set, and `scripts/issue-token.sh` uses the same values |
| `DATABASE_URL` | The database, in the form Heroku provides: `postgres://user:password@host:port/name` |
| `DATABASE_HOST`, `DATABASE_PORT`, `DATABASE_NAME`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | The database, as separate settings, for platforms that provide it that way. Not needed when `DATABASE_URL` is set. Unset, they are the local database in `compose.yaml` |
| `DATABASE_SSL_MODE` | `require` unless set, so the connection to the database is encrypted. The local database uses `disable` |
| `PORT` | The port to listen on. Heroku sets it. Locally it is 8080 |
| `HTTPS_ONLY` | `true` refuses plain HTTP requests with status 403. Set it on Heroku |
| `RECORD_WHO_MADE_CHANGES` | `true` records who made each change: the work email address in the `X-Changed-By` header, and the name of whoever last checked the scheme. Off unless set. Leave it off on Heroku, which is not approved to hold staff email addresses, and turn it on in AWS. See [Personal data](docs/architecture.md#personal-data) |
| `PERSONAL_DATA_KEPT_FOR` | How long the history of a scheme keeps the work email address of the person who made each change, and the name of whoever last checked the scheme. `P2Y`, two years, unless set. Write it as years or months, such as `P18M`. What is removed cannot be put back, so the API does not start if it is less than a month. See [Personal data](docs/architecture.md#personal-data) |
| `LOG_FORMAT` | The format logs are written in: `ecs` unless set. See [Logs](#logs) |
| `JAVA_TOOL_OPTIONS` | Options for Java. On Heroku it must set the memory limit. See [Deploy to Heroku](#deploy-to-heroku) |
| `BUILD_NUMBER`, `GIT_REF`, `GIT_BRANCH` | What the API was built from, shown at `/info`. The container image sets them |

## Run it locally

Requires Java 25 and Docker. Nothing else needs installing: `./gradlew` fetches Gradle itself.

```sh
scripts/create-key.sh
docker compose up -d --wait
export TOKEN_PUBLIC_KEY="$(cat local/token-public.pem)"
./gradlew bootRun --args='--spring.profiles.active=dev'
```

Then go to http://localhost:8080/docs. To call the API:

```sh
curl -H "Authorization: Bearer $(scripts/local-token.sh)" http://localhost:8080/v1/schemes
```

`scripts/local-token.sh` makes a key pair the first time, issues a token that lasts a day, and saves it for the requests in the `http` folder, which IntelliJ's HTTP Client runs. See [http/README.md](http/README.md).

A token made this way can only read. To add or change schemes, see [Get a local token with the write role](#get-a-local-token-with-the-write-role).

- `docker compose up -d --wait` starts a local Postgres database in Docker, on port 5433 so that it does not clash with another Postgres on the usual port, 5432. It keeps its data when it is stopped.
- The `dev` profile runs the migrations when the API starts and connects to the local database without encryption.
- The database starts with no schemes. See [Funding data](#funding-data) for how to load some.

To stop the database, run `docker compose stop`. To delete it and start again, run `docker compose down --volumes`.

If you do not have Java 25, either use [Run it in Docker](#run-it-in-docker), or run Gradle in a container:

```sh
docker run --rm -v "$PWD":/work -w /work -v gradle-cache:/home/gradle/.gradle gradle:jdk25 gradle build
```

### Get a local token with the write role

To add or change schemes on your laptop, you need a token with the role `FUNDING_DATA__RW`. The API accepts that role only from a key on its list of write keys, so it must be started with your local key on that list.

1. If the API is running, stop it. It reads its keys only when it starts.
2. Start it with your key on both lists. This uses the key pair that `scripts/create-key.sh` made:

   ```sh
   export TOKEN_PUBLIC_KEY="$(cat local/token-public.pem)"
   export TOKEN_WRITE_KEYS="$(scripts/public-keys.sh fingerprint local/token-public.pem)"
   ./gradlew bootRun --args='--spring.profiles.active=dev'
   ```

   If you run the API [in Docker](#run-it-in-docker), run the same two `export` lines, then `docker compose --profile app up --build`.

3. In a second terminal, in the same folder, get the token:

   ```sh
   scripts/local-token.sh --write
   ```

   It prints the token, which lasts a day, and saves it for the requests in the `http` folder. Add `--copy` to put it on the clipboard as well, for the **Authorize** button at http://localhost:8080/docs.

4. Check that it works. Only a token with the write role can read this address:

   ```sh
   curl -i -H "Authorization: Bearer $(scripts/local-token.sh --write)" http://localhost:8080/v1/scheme-origins
   ```

| Status | What it means |
| ------ | ------------- |
| 200 | The token has the write role, and the API accepts it |
| 401, "Token not recognised" | The API was started without your key on one of the lists. Go back to step 1 |
| 403 | The token can only read. Get one with `--write` |

Running `scripts/local-token.sh` without `--write` replaces the token saved for the `http` folder with one that can only read.

This works only for the API on your laptop. On Heroku a developer's key can read and cannot change anything: see [The write role](#the-write-role).

## Add a scheme

With the API running locally and [a token with the write role](#get-a-local-token-with-the-write-role), send the whole scheme in the format the API publishes:

```sh
curl -X POST http://localhost:8080/v1/schemes \
  -H "Authorization: Bearer $(scripts/local-token.sh --write)" \
  -H "X-Changed-By: your.name@example.gov.uk" \
  -H "Content-Type: application/json" \
  -d '{
    "id": "my-test-grant",
    "type": "grant",
    "name": "My test grant",
    "provider": "Example Council",
    "summary": "Grants for new equipment.",
    "url": "https://www.example.com/grant",
    "status": "open",
    "checkedOn": "2026-12-15",
    "eligibility": ["Based in the United Kingdom"],
    "origin": { "kind": "entered-by-hand" }
  }'
```

- The `X-Changed-By` header is the work email address of the person signed in to the service that sends the request. The API cannot check it. When `RECORD_WHO_MADE_CHANGES` is on, it refuses a request without one. When it is off, as on Heroku, the header is not read, and the name in `checkedBy` is not kept either.
- Everything wrong with the scheme is reported in one response. Each problem says where it is, has a code that does not change, and is described in words that can be shown to a person. The rules are in the [specification](#what-it-includes).
- Some details are only for one type of funding, such as `interestRate` for a loan. A scheme of another type with one of them is refused. The specification marks each of these details with its type, as `"x-for-type": "loan"`, so that a service can check a scheme before sending it. The marks are taken from the same rule the API checks against.
- `origin` says where the scheme came from, and is required. See [Where schemes came from](#where-schemes-came-from).
- A scheme with an ID that is already used is refused with status 409. So is one with the ID of a scheme that is no longer held, because its history is kept.
- Each scheme added is recorded in its history, with the service, the token's identifier, the time and, when `RECORD_WHO_MADE_CHANGES` is on, the person.

## Change or close a scheme

Read the scheme first. Its `ETag` header gives the version it is at:

```sh
curl -i http://localhost:8080/v1/schemes/my-test-grant \
  -H "Authorization: Bearer $(scripts/local-token.sh --write)"
```

Then send the whole scheme back with the change made, and that version in the `If-Match` header:

```sh
curl -X PUT http://localhost:8080/v1/schemes/my-test-grant \
  -H "Authorization: Bearer $(scripts/local-token.sh --write)" \
  -H "X-Changed-By: your.name@example.gov.uk" \
  -H 'If-Match: "1"' \
  -H "Content-Type: application/json" \
  -d '{
    "id": "my-test-grant",
    "type": "grant",
    "name": "My test grant",
    "provider": "Example Council",
    "summary": "Grants for new equipment.",
    "url": "https://www.example.com/grant",
    "status": "closed-permanent",
    "statusCheckedOn": "2026-12-16",
    "checkedOn": "2026-12-16",
    "eligibility": ["Based in the United Kingdom"]
  }'
```

- **Send everything, not only what has changed.** A published property that is left out has no value afterwards.
- Read the scheme again before making another change. The response to a change does not give the new version. A client that keeps copies must ask for the latest, with the header `Cache-Control: no-cache`, because a copy can be up to 5 minutes old.
- If someone else has changed the scheme since it was read, the request is refused with status 412 and nothing is saved. Read the scheme again and make the change to the new copy. A request with no `If-Match` header is refused with status 428.
- To close a scheme, change its `status` to `closed-cyclical` or `closed-permanent` and set `statusCheckedOn`. If another scheme takes over, give its ID in `replacedBy`. A closed scheme can still be read. No scheme can be deleted.
- The ID, the type and the origin cannot change. A loan that becomes a grant is a new scheme, and the old one is closed.
- `sourceType` and `checkedBy` are not in the published format, so they are kept as they are if they are left out. Send `null` to clear one. When `RECORD_WHO_MADE_CHANGES` is off, `checkedBy` is not kept, and one held from before is cleared by the scheme's next change, even if nothing else changes.
- Each change is recorded in the scheme's history. Sending a scheme that is the same as the one held changes nothing and records nothing.

## Send several changes as one set

This is for the schemes of one workbook. The set is saved in full or not at all. Send it twice: first to check it, then to save it.

```sh
curl -X POST http://localhost:8080/v1/scheme-changes \
  -H "Authorization: Bearer $(scripts/local-token.sh --write)" \
  -H "X-Changed-By: your.name@example.gov.uk" \
  -H "Content-Type: application/json" \
  -d '{
    "mode": "check-only",
    "origin": { "kind": "workbook", "reference": "my-test-workbook" },
    "changes": [
      {
        "scheme": {
          "id": "my-test-loan",
          "type": "loan",
          "name": "My test loan",
          "provider": "Example Council",
          "summary": "Loans for new equipment.",
          "url": "https://www.example.com/loan",
          "status": "open",
          "checkedOn": "2026-12-16",
          "eligibility": ["Based in the United Kingdom"]
        }
      }
    ]
  }'
```

The response says what would happen to each scheme: `added`, `changed`, `closed` or `unchanged`. For one that is held, it gives the `version` it was compared with and the properties that differ. Nothing is saved.

To save the set, send it again with `mode` set to `save`. Beside each `scheme`, put the `version` that the check gave. A new scheme has none.

- If a scheme has changed since the check, or someone has added one with the same ID, nothing is saved and the status is 412. The response names each one. Check the set again.
- Each scheme is checked by the rules for adding and changing one. Every problem with every scheme is reported together, and each has the scheme's ID.
- A scheme in a set has no `origin`, because the set has one. A set cannot change a scheme that came from anywhere else.
- A scheme from the workbook that is not in the set is left alone, and is listed in `notInSet`. To close one, send it with its new `status`.
- `replacedBy` can name another scheme in the same set.
- A set can hold up to 1,000 schemes.
- The changes saved by one set have the same `changeSetId` in the history of each scheme.

## Record that a page has not changed

The funding validator reads the page of each scheme and compares it with the time before. When a page has not changed, it records the day here. With the API running locally and your key on its list of write keys, as in [Get a local token with the write role](#get-a-local-token-with-the-write-role):

```sh
curl -X PUT http://localhost:8080/v1/schemes/my-test-grant/page-unchanged \
  -H "Authorization: Bearer $(scripts/issue-token.sh --client my-laptop --days 1 --role FUNDING_DATA__PAGE_UNCHANGED__RW)" \
  -H "Content-Type: application/json" \
  -d '{"url": "https://www.example.com/grant", "unchangedOn": "2026-12-30"}'
```

The status is 204, and the scheme is then published with `pageUnchangedOn`.

- It is not the same as `checkedOn`, which says when a person last checked the details with the provider. Neither that nor `reviewBy` changes.
- It is not a change to the scheme. The version stays the same, nothing is added to the history, and a person who is changing the scheme at the time can still save.
- `url` must be the scheme's own `url`, exactly as it is published. If the scheme has been given another page since, the request is refused.
- A day in the future, or before the one held, is refused. The same day can be sent again.
- When a scheme is given another `url`, `pageUnchangedOn` is no longer published, because it was about the old page.
- `pageUnchangedOn` is ignored in a scheme that is sent to be added or changed, so a scheme can be sent back as it was read.

## See the history of a scheme

With the same token, ask for every version of a scheme, newest first:

```sh
curl http://localhost:8080/v1/schemes/my-test-grant/history \
  -H "Authorization: Bearer $(scripts/local-token.sh --write)"
```

- Each version says what the scheme said after the change, the kind of change, when it was made, and the service, token and person that made it.
- It needs the write role, because it holds the work email addresses of staff.
- A scheme that was put in the database by an import has a first version of kind `loaded`, with nobody named.
- The example schemes from the getting started guide have no versions, because they are put straight into the database. To record them, run `select record_loaded_schemes();` in the database.
- The history cannot be changed or removed through the API.
- Two years after a change, the API removes the person's email address and `checkedBy` from its version. The rest of the version is kept.

## Where schemes came from

Every scheme has an origin: the kind of source it came from, and that source's own reference for it. It is set when the scheme is added and never changes. It is there so that an update from one source cannot change schemes that came from another.

| `kind` | `reference` |
| ------ | ----------- |
| `workbook` | A name for the workbook that stays the same from one upload to the next |
| `validator` | The address of the page the scheme was read from |
| `entered-by-hand` | None |

To find the schemes that came from one workbook:

```sh
curl "http://localhost:8080/v1/scheme-origins?kind=workbook&reference=one-platform-workbook" \
  -H "Authorization: Bearer $(scripts/local-token.sh --write)"
```

- It also gives each scheme's version, `sourceType` and `checkedBy`. None of these is in the published format.
- It needs the write role, because `checkedBy` can be a person's name.
- Each filter can be given once. A scheme must match all of them.
- `origin` is not the same as `sourceType`, which says how the scheme was found, for example whether it is a flagship national scheme.
- Every scheme that was held before origins were recorded, and every scheme copied from the TypeScript API, has the origin `workbook`, `one-platform-workbook`. The Funding admin loads the workbook with the same origin, so an upload matches them.

## Run it in Docker

To build the API as a container image and run it with its database (requires only Docker):

```sh
scripts/create-key.sh
export TOKEN_PUBLIC_KEY="$(cat local/token-public.pem)"
docker compose --profile app up --build
```

Then go to http://localhost:8080/docs. Before the API starts, a one-off container runs the release step from the same files, as a deploy does: the database migrations. The API only starts if it succeeds. To stop it, run `docker compose --profile app down`.

About the images:

- they are built in stages, so the final images hold only the Java runtime and the API
- there are two, built from the same files: `web` is the API, and `release` runs the release step and stops
- they are based on Eclipse Temurin Java 25 on Ubuntu, pinned to a digest, and Dependabot keeps them up to date
- they run as an unprivileged user and cannot change their own files
- they need `BUILD_NUMBER`, `GIT_REF` and `GIT_BRANCH` build arguments, so every image says what it was built from. `compose.yaml` sets them to `local`
- `.dockerignore` lists the only files the images are built from, so keys and `.env` files never go into them

GitHub Actions builds the images and checks the API starts, answers a request with a token and refuses one without (the `docker` check). The images are only published to Heroku, by the deploy. See [Deploy to Heroku](#deploy-to-heroku).

## Checks

| Command | What it does |
| ------- | ------------ |
| `./gradlew spotlessCheck` | Checks the code style. `./gradlew spotlessApply` formats the code to match |
| `./gradlew test` | Runs the tests. They need Docker running, because they start their own Postgres database |
| `./gradlew build` | Compiles, runs the tests and builds `build/libs/app.jar` |

The tests start the whole API and call it over HTTP, against a real Postgres database holding made-up example schemes. For each endpoint they check security, validation and the working case. Others check that:

- no endpoint is without an access rule, apart from the open ones named in `ResourceSecurityTest`
- the responses are exactly those recorded from the TypeScript API for the same schemes
- the specification is well formed and describes the same paths, filters and scheme properties as the TypeScript API's did
- the fixed lists in the code match the database tables

GitHub Actions runs the style check and the tests on every pull request and on each change to `main` (see `.github/workflows/test.yml`).

## Funding data

The schemes come from TPX's One Platform schema workbook, which TPX and the Department for Business and Trade keep. Staff load it through the [Funding admin](https://github.com/govuk-business/bus-finding-funding-admin), which reads the workbook, shows what loading it would change, and on confirmation sends the changes to this API as one set. See [Send several changes as one set](#send-several-changes-as-one-set). Where the data comes from in future is being worked out in [FF-191](https://gov-uk.atlassian.net/browse/FF-191).

The schemes on Heroku were copied from the TypeScript API before it was retired in December 2026. Loading the same workbook through the Funding admin publishes the same schemes, and refuses the same rows for the same reasons: [FF-245](https://gov-uk.atlassian.net/browse/FF-245) checked this. Since 18 December 2026, staff change them on Heroku through the Funding admin. Its token was issued with a second person's approval, as [Setting up the write key](#setting-up-the-write-key) describes.

On a laptop, the database starts with no schemes. Either:

- load the made-up example schemes that the tests use, as [Getting started](docs/getting-started.md) shows
- or upload a copy of the workbook through the Funding admin, run on your laptop against this API. Start this API with your key on its list of write keys, as in [Get a local token with the write role](#get-a-local-token-with-the-write-role). In the Funding admin's `.env` file, set `FUNDING_API_URL=http://localhost:8080`, and `FUNDING_API_TOKEN` to a token from `scripts/issue-token.sh --client funding-admin --role FUNDING_DATA__RW --days 1`. The workbook is not kept in any repository, because it holds the names of the people who checked each scheme. Ask the team for a copy, and do not keep it longer than you need it

## Database

The tables are those of the TypeScript API this replaced, with one more, `scheme_changes`, which holds the history of each scheme. The TypeScript API's four migration files were moved to `src/main/resources/db/migration` unchanged, and this API's own follow them. They are run by [Flyway](https://documentation.red-gate.com/fd), which records what it has run in the `flyway_schema_history` table. The TypeScript API's README, in its archived repository, describes the tables and the rules the database enforces.

To change the tables or a fixed list, add a new file, named with the next number, for example `V9__add_business_advice.sql`. Never change a file that has been merged. A migration must still work with the code that was live before it, because a rollback does not undo it: add tables and columns rather than renaming or removing them.

Migrations run in the release step, not when the API starts:

```sh
java -jar build/libs/app.jar --spring.profiles.active=release
```

## Logs

The API writes its logs to standard output as JSON, one object to a line, in the [Elastic Common Schema](https://www.elastic.co/guide/en/ecs/current/index.html), so a log service can search them by field. With the `dev` profile it writes plain lines instead, which are easier to read in a terminal. `LOG_FORMAT` chooses another of [Spring Boot's formats](https://docs.spring.io/spring-boot/reference/features/logging.html#features.logging.structured).

It logs a few lines when it starts, the details of any unexpected error, and **one line for each request**, written by `config/RequestLogFilter.java`:

| Field | What it holds |
| ----- | ------------- |
| `http.request.id` | The request's identifier, also on every other line logged during the request. Taken from the `X-Request-Id` header, which Heroku's router and Find funding send, or made up if there is none. Sent back in the same header |
| `http.request.method`, `url.path`, `url.query` | What was asked for. Only the scheme filters (`type`, `sector`, `purpose`) are kept from the query, so a token or anything else sent in the address by mistake is not logged |
| `labels.query_parts_left_out` | How many parts of the query were not scheme filters and so were left out, such as the filters of `/v1/scheme-origins`, a token sent in the address by mistake, or a part whose name could not be read. Only there when something was left out. Their text is never logged |
| `http.response.status_code` | The status the API answered with |
| `event.duration` | How long the API took, in nanoseconds |
| `user.name`, `token.id` | The client the token was issued to (its `sub`), and the token's own identifier (its `jti`), when the token was valid. Each is left out when the token does not have it, or there was no valid token |

For example:

```json
{"@timestamp":"2026-12-10T15:03:12.364674Z","log":{"level":"INFO","logger":"uk.gov.business.fundingdata.config.RequestLogFilter"},"message":"GET /v1/schemes 200 in 50 ms","http":{"request":{"id":"abc-123","method":"GET"},"response":{"status_code":200}},"url":{"path":"/v1/schemes","query":"type=loan"},"event":{"duration":50127250},"user":{"name":"find-funding"},"token":{"id":"51ee0416f5d512096b980acead110ae9"}}
```

It also logs a warning each time it refuses a token that carries [the write role](#the-write-role), or the role for unchanged pages, from a key that is not allowed to carry it. The line has the request's identifier, the key's fingerprint in `labels.key_fingerprint`, and `user.name` and `token.id` as above.

It writes a line each time it looks for personal data that is due to be removed from the history, with the number of records it was removed from, and an error if that fails. The [runbook](docs/runbook.md#check-that-personal-data-is-being-removed) says how to check it.

The API never logs a token, any other request header, or the caller's IP address, which is personal data. Where IP addresses are needed, for example to look into an attack, they come from the platform's own logs: Heroku's router now, and the load balancer on AWS. Health checks that pass are not logged, because a load balancer makes them every few seconds. `RequestLogTest` checks all of this.

## Deploy to Heroku

The API runs on the Heroku app `govuk-business-funding-data`, as container images, with its own Heroku Postgres database.

### How a deploy works

Every change merged to `main` is deployed once the `test` and `docker` checks pass. The `deploy` job in `.github/workflows/test.yml` runs `scripts/deploy-heroku.sh`, which:

1. builds the `web` and `release` images from the `Dockerfile`, for `x86_64`, the only kind Heroku runs
2. pushes them to Heroku's container registry
3. releases them. Heroku runs the `release` image first, which brings the database up to date. If that fails, the version that was live stays live
4. checks the new version starts, is still running after Heroku's 60 second limit to start, answers `/health` with `"status":"UP"`, and shows the commit that was deployed at `/info`

If a check in step 4 fails, the script puts back the version that was live before. A database migration is not undone. A rollback also puts back that version's settings. So if a setting is changed while a deploy is running, for example a key added with `scripts/public-keys.sh`, the script does not roll back, because that would undo the change: it fails and says so, and someone checks the app by hand. Changing a setting makes a new release that runs the same images, and the script accepts that as the new version having started. To deploy again without a code change, run the **Test and deploy** workflow by hand on `main`. The run's summary links to the API's documentation on Heroku.

### Setting it up

This only needs doing once, by someone with access to the Heroku app and admin access to this repository.

1. Set the app to run container images: `heroku stack:set container -a govuk-business-funding-data`. The deploy script was written for an app on Heroku's Cedar generation, which takes container images through its container registry. Apps on the newer Fir generation are deployed differently.
2. Add a Heroku Postgres database to the app. Heroku sets `DATABASE_URL`.
3. Under **Settings > Config Vars**, set:
   - `HTTPS_ONLY` to `true`
   - `TOKEN_PUBLIC_KEY` (step 4 of [Setting it up](#setting-it-up) for tokens)
   - `JAVA_TOOL_OPTIONS` to `-Xmx300m -Xss512k -XX:CICompilerCount=2` on a 512 MB dyno. These are the limits Heroku's own Java support uses for that size. Java cannot see a dyno's memory limit for itself
4. In this repository, go to **Settings > Environments** and create an environment called `heroku`, limited to the `main` branch. Add a Heroku API key that can deploy the app as a secret called `HEROKU_API_KEY`. Until the team has a Heroku account for automation, this is an authorisation made under **Account settings > Applications > Authorizations**, which can do whatever its owner's account can.

The first deploy cannot be rolled back, because there is no earlier version of the API on the app to go back to.

## Differences from the TypeScript API it replaced

The scheme JSON, the filters and the error format are the same, so Find funding moved over by changing a setting. These are different:

- a token is a signed token with a role and an expiry, not a shared secret, so a token without the role gets status 403
- `/health` returns `"status":"UP"`, Spring Boot's format, not `{"status":"ok"}`
- `/info`, `/health/liveness` and `/health/readiness` are new
- `/v1/lists` is new. The TypeScript API did not publish the allowed values, so each caller kept its own copy
- a request that is not a `GET` gets status 405, not 404
- a request that asks for a format other than JSON, for example `Accept: text/html`, gets status 406. The TypeScript API sent JSON whatever was asked for
- a path that does not exist gets status 401 without a token, and 404 with one
- a plain HTTP request is refused with status 403, not sent on to HTTPS. A client that sends its token over plain HTTP has already exposed it, and a redirect would hide that mistake
- Swagger UI is served by the API itself, not loaded from a CDN, and `/docs` redirects to `/swagger-ui/index.html`
- the specification is produced from the code. It describes the same API, but is not the same file
- the specification is checked by our own test, not with the `swagger-parser` library the HMPPS services use, because that library cannot yet be loaded alongside the version of springdoc used here

## Repository settings

The repository has a protected `main` that needs a pull request, a code owner's review and the `test` check, with Dependabot, secret scanning and CodeQL turned on. GitHub Actions are pinned to a full commit SHA, with the version in a comment, as the organisation requires.

## Acknowledgements

The structure, conventions and several tests follow the Ministry of Justice's open source HMPPS services, mainly [hmpps-incident-reporting-api](https://github.com/ministryofjustice/hmpps-incident-reporting-api) and [hmpps-nomis-prisoner-api](https://github.com/ministryofjustice/hmpps-nomis-prisoner-api), which are MIT licensed, Crown Copyright (Ministry of Justice). Files adapted from them say so at the top.

## Licence

[MIT](LICENCE), Crown Copyright (Government Digital Service).
