# Guidelines for developers

How the funding data API is put together, and the conventions to follow when changing it. They are taken from the Ministry of Justice's HMPPS services. Those are written in Kotlin and this is Java, but the structure is the same, so anyone who has worked on them should feel at home.

## The stack

- **Language:** Java 25
- **Framework:** Spring Boot, with Spring Security for tokens
- **Database:** PostgreSQL, changed only by Flyway migrations
- **Build:** Gradle, through `./gradlew`
- **Code style:** Spotless, with palantir-java-format
- **Documentation:** OpenAPI, produced from the code by springdoc

We use Spring Boot directly. We do not use the HMPPS Gradle plugin or the HMPPS library, because they are tied to HMPPS sign-in and hosting.

## Layers

A request passes through three layers, each in its own package under `uk.gov.business.fundingdata`:

| Package | What belongs there |
| ------- | ------------------ |
| `resource` | Endpoints. Read the request, call a service, return the response. No rules, no SQL |
| `service` | The rules. Marked `@Transactional(readOnly = true)`, with `@Transactional` on any method that changes data |
| `jpa` | The database. `jpa/repository` holds the classes that read and write it, and `jpa` itself the class that maps a scheme to its tables |

Alongside them:

| Package | What belongs there |
| ------- | ------------------ |
| `dto` | The published format of requests and responses, with their OpenAPI descriptions |
| `constants` | Fixed lists as enums, and role names |
| `config` | Spring configuration |

The schemes are read with SQL that builds the published JSON in the database, carried over from the TypeScript API. That stays: always read schemes through `SchemeRepository`.

Schemes are saved through `SchemeWriter`, with a database mapping class (a JPA entity), `SchemeEntity`. It is for saving only. A scheme is spread over its own table, a details table for its type and seven list tables. Reading it through mapping classes would take many queries and could not be checked against the TypeScript API so directly. The SQL takes one query.

## Adding or changing an endpoint

1. Give it an access rule: `@PreAuthorize("hasRole('...')")` on the class or the method, using a role from `constants/Roles.java`: `READ` for an endpoint that reads, `WRITE` for one that changes data. A token with `WRITE` can also read, so an endpoint that reads names only `READ`. The exception is one that gives personal data, such as the history of a scheme, which names `WRITE`. `ResourceSecurityTest` fails the build if an endpoint has none. An endpoint that is meant to be open must be named in that test and in `ResourceServerConfiguration.OPEN_PATHS`.
2. Describe it for the specification: `@Operation` with a summary, the role it needs and every response, including the error responses.
3. Throw an exception for an error in the request. Make it a subclass of `ApiException` and add it to the list that class permits. The build then fails until `ApiExceptionHandler` says which response it gets. Do not build error responses in the endpoint.
4. Test it over HTTP in a class that extends `IntegrationTestBase`, in three nested groups, as `SchemeResourceTest` does:
   - **Security:** no token, an expired or wrongly signed token, a token without the role
   - **Validation:** every way the request can be wrong
   - **HappyPath:** the working cases

## Adding an endpoint that changes data

The steps above apply, and also:

- Take the person from the `X-Changed-By` header and the service from the token, with `ChangedBy`, and record the change in the same transaction as the change itself. There must never be a change without a record of it.
- Check everything that was sent before saving anything, and report every problem together, with `SentProperties`. Do not rely on the database to refuse bad data: its errors would reach the client as a failure of the API.
- Never log what was sent or the person's email address, which is personal data.
- If you record anything else about a person, add it to `SchemeHistoryRepository.removePersonalData` as well, and to [Personal data](docs/architecture.md#personal-data).
- Any request that is not a read needs the write role, apart from the one that records that a page has not changed. `ResourceServerConfiguration` checks that before the request is read, whatever the endpoint says. State the role on the endpoint as well.
- In the tests, check that a request that is refused has saved nothing.

A property added to the published format, `Scheme`, must also be added to `SchemeChecker` and `SchemeEntity`, and to the database function `record_loaded_schemes()` in a new migration. `SchemeHistoryTest` checks the function. `AddSchemeTest` fails until `SchemeChecker` has it. Add it to the scheme in that test too, which checks it is saved and read back.

If the property has values for schemes already held, use two deploys. The first adds the property, with no values. The second has the migration that fills them in. With one deploy, a scheme gets its new version a moment before the code that publishes the property is live. Anyone who read the scheme in that moment could send it back without the property, and it would be cleared.

## Changing the database

- Add a new Flyway file to `src/main/resources/db/migration`, named `V<next number>__<what_it_does>.sql`. Never change one that has been merged.
- After each migration, `afterEachMigrate.sql` gives a new version to each scheme that it changed, or that now reads differently because a list changed. A migration does not need to record this itself. Schemes cannot be added or changed while a migration runs, so keep it short. If it alters the table of a fixed list while someone is adding a scheme, Postgres may stop one of the two. If it stops the migration, nothing has been changed: run the deploy again.
- A migration must still work with the code that was live before it. Add tables and columns rather than renaming or removing them.
- If the change adds a fixed list that the code also holds as an enum, add a test to `ConstantsTableTest` that the two match.

## Tests

- The tests need Docker, because `PostgresTestContainer` starts a real Postgres database. There is no in-memory database: the SQL relies on Postgres.
- `IntegrationTestBase` loads the made-up example schemes in `src/test/resources/db/example-schemes.sql` before each test, so a test can change the data without affecting the next.
- `JwtAuthorisationHelper` signs tokens for the tests. Use `setAuthorisation()` for a token that can read, or `setAuthorisation("A_ROLE")` for other roles. The usual test key can carry the write role. The second key, `secondKey()`, cannot, as a developer's cannot. To check a token is refused, change one thing about a good one, for example `token().issuer("someone-else").sign()`.
- The files in `src/test/resources/expected` were recorded from the TypeScript API this replaced. They fix the published format: change them only with a change to the format that Find funding has agreed to.

## Code style

- Run `./gradlew spotlessApply` before you commit. It formats the code, so there is nothing to argue about. `./gradlew spotlessCheck` runs in GitHub Actions and with every build.
- Four-space indents and a 120 character line.
- The compiler's warnings fail the build. Fix the cause, and do not switch a warning off without a comment saying why.
- A value is never null unless it is marked `@Nullable`. Every package says so in its `package-info.java`. A property that can be missing is marked `@Nullable`, is left out of the JSON, and is described that way in the specification, which a test checks. Elsewhere the marks are checked by your editor, not by the build, so take its warnings about null seriously.
- Use what Java 25 offers where it makes the code clearer: records for values, text blocks for SQL and JSON, sealed classes for a closed list, and `var` where the type is plain from the line.
- Comments say why, in plain English, for the next developer.

## Tokens and secrets

- The API holds only public keys. A private key that signs tokens is never in the repository.
- Never log a token, and never put one in a test name, an error message or a pull request.
- The write role, and the role for unchanged pages, count only in a token signed with a key on the list in `TOKEN_WRITE_KEYS`. Do not add a setting, a profile or a test shortcut that turns that check off. On a laptop and in the tests, the local key is put on the list.
- Settings come from environment variables, listed in `application.yml`. Do not add a setting anywhere else.

## Commits and pull requests

- Every branch name, commit message and pull request title starts with its Jira key, for example `FF-207: Add the scheme endpoints`.
- `main` is protected. Changes go through a pull request, reviewed by a code owner.
