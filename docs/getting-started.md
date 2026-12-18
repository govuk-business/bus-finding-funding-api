# Getting started

This takes you from a new laptop to the API running locally, its tests passing, and a first change made. Allow about half an hour, most of it downloads.

It assumes you know Java and Spring Boot. If Spring Boot is new to you, read [Architecture](architecture.md) first.

## 1. What you need

| You need | Why | How to check |
| -------- | --- | ------------ |
| Java 25 | The API is written in Java 25 | `java -version` shows 25 |
| Docker, running | The tests and the local database run in it | `docker info` gives no error |
| Git, and access to the `govuk-business` organisation on GitHub | To get the code and open pull requests | You can open this repository |

On a Mac, Java 25 can be installed with Homebrew. This is the same build the container images use:

```sh
brew install --cask temurin@25
```

You do not need to install Gradle, Postgres or anything else. `./gradlew` fetches Gradle itself, and Postgres runs in Docker.

Commits to `main` must be signed. If you have not set up commit signing, see [GitHub's guide to signing commits](https://docs.github.com/en/authentication/managing-commit-signature-verification/signing-commits).

## 2. Get the code and build it

```sh
git clone git@github.com:govuk-business/bus-finding-funding-api.git
cd bus-finding-funding-api
./gradlew build
```

The first build downloads Gradle and the libraries, so it takes a few minutes. After that a build takes about 10 seconds.

`./gradlew build` checks the code style, compiles, and runs the tests. The tests start their own Postgres database in Docker, so Docker must be running.

It ends with `BUILD SUCCESSFUL`. If it does not, see [When something goes wrong](#when-something-goes-wrong).

## 3. Run it

The API needs two things to start: a database, and the public half of a key pair that it checks tokens with.

```sh
# A Postgres database in Docker, on port 5433
docker compose up -d --wait

# A key pair for your laptop, written to the local/ folder, which is never committed
scripts/create-key.sh

# The API, on port 8080. The dev profile creates the tables as it starts
export TOKEN_PUBLIC_KEY="$(cat local/token-public.pem)"
./gradlew bootRun --args='--spring.profiles.active=dev'
```

Leave that running. It is ready when it prints `Started FundingDataApi`.

The database has its tables but no schemes yet. In a second terminal, in the same folder, load the made-up example schemes that the tests use:

```sh
docker compose exec -T postgres psql -U funding funding < src/test/resources/db/example-schemes.sql
```

Run that once. To empty the database and start again, run `docker compose down --volumes`, then start from the top of this step. You can keep your key pair.

## 4. Call it

Every request for schemes needs a token, even on your laptop. `scripts/local-token.sh` gives you one that lasts a day, signed with your own key, and this command uses it:

```sh
curl -H "Authorization: Bearer $(scripts/local-token.sh)" http://localhost:8080/v1/schemes
```

The script also saves the token for the saved requests in the `http` folder. If you use IntelliJ, open `http/schemes.http`, choose the `local` environment at the top, and run the requests from there. [http/README.md](../http/README.md) explains them.

There is no setting that turns the token check off, on a laptop or anywhere else. A setting like that could be turned on by mistake in a real environment, and the laptop would no longer behave like the real service.

You should see 11 example schemes as JSON. Try these as well:

| Request | What you should see |
| ------- | ------------------- |
| `curl http://localhost:8080/v1/schemes` | Status 401, "Token required" |
| The first command with `?type=loan` on the end of the address | Only the loans |
| The first command with `?typ=loan` | Status 400, "Unknown filter" |
| `curl http://localhost:8080/health` | JSON with `"status":"UP"`, with no token needed |

The documentation page is at http://localhost:8080/docs. To try an endpoint there, choose **Authorize** and paste in a token. `scripts/local-token.sh --copy` puts one on the clipboard.

This token can only read. To add or change schemes, see [Get a local token with the write role](../README.md#get-a-local-token-with-the-write-role).

To look at the database directly:

```sh
docker compose exec postgres psql -U funding funding
```

Or connect a database tool, such as IntelliJ's, to host `localhost`, port `5433`, database `funding`, user `funding`, password `funding`. These are for your laptop only.

## 5. Find your way around

Read these five files, in this order. Together they are one request from start to finish.

| File | What to notice |
| ---- | -------------- |
| `resource/SchemeResource.java` | The two endpoints. The role each needs is on the class, in `@PreAuthorize` |
| `service/SchemeService.java` | The rules: which types are allowed, and what happens when a scheme is not found |
| `jpa/repository/SchemeRepository.java` | One SQL query builds each scheme as JSON in the database |
| `dto/Scheme.java` | The published format. A property that can be missing is marked `@Nullable` |
| `config/ResourceServerConfiguration.java` | Who can call what: every path needs a token unless it is on the list of open paths |

They are under `src/main/java/uk/gov/business/fundingdata/`.

Then read `resource/SchemeResourceTest.java`, under `src/test/java`. It shows how every endpoint is tested: over HTTP, against a real database, in three groups for security, validation and the working cases.

`resource/ListResource.java` is a second, smaller example of the same layers: it publishes the allowed values for each list a scheme uses.

[Architecture](architecture.md) explains how these fit together, and why.

## 6. Make a change

A good first change is one you can see. Try this, and then throw it away:

1. In `service/SchemeNotFoundException.java`, change the wording of the message.
2. Run `./gradlew build`. A test fails, because the wording of every error is checked against responses recorded from the TypeScript API that this API replaced.
3. Put the wording back.

That test failing is the point. The published JSON, including the wording of errors, is a contract with the services that call this API.

For a real change:

1. **Start from a Jira ticket.** The branch name, every commit message and the pull request title start with its key, for example `FF-207: Add the scheme endpoints`. This links them to the ticket.
2. **Write the test first**, in the same three groups as `SchemeResourceTest`.
3. **Format the code** with `./gradlew spotlessApply`. There is nothing to configure and nothing to argue about.
4. **Run `./gradlew build`** before you push. GitHub Actions runs the same thing.
5. **Open a pull request.** It needs the checks to pass and an approval from another member of the team.

[Guidelines for developers](../guidelines.md) has the conventions for endpoints, the database, tests and code style.

## Using IntelliJ IDEA

- Open the repository folder. IntelliJ reads `build.gradle` and sets the project up.
- Set the project's Java version to 25, in **File > Project Structure**.
- To run the API from IntelliJ, run `FundingDataApi` with the active profile `dev` and the environment variable `TOKEN_PUBLIC_KEY` set to the contents of `local/token-public.pem`.
- IntelliJ understands the `@Nullable` marks, and warns when a value that can be null is used as if it cannot. Take those warnings seriously: the build does not check them yet (see [FF-209](https://gov-uk.atlassian.net/browse/FF-209)).
- Leave formatting to `./gradlew spotlessApply`. IntelliJ's own formatter lays some code out differently, and the build fails if the two disagree.

## When something goes wrong

| What you see | Why | What to do |
| ------------ | --- | ---------- |
| Tests fail with `Could not find a valid Docker environment` | Docker is not running | Start Docker and run the build again |
| `docker compose up` says port 5433 is already in use | Another database is using the port, perhaps this one started from another folder | Run `docker ps` to find it, and stop it |
| The API stops as it starts with `TOKEN_PUBLIC_KEY is not set` | The `export` line was not run in this terminal | Run it again, then start the API |
| Every request gets status 401, "Token not recognised" | The token was signed with a different key from the one the API was started with, or it has expired | Restart the API after `export TOKEN_PUBLIC_KEY=...`, and issue a new token |
| A token from `scripts/local-token.sh --write` gets status 401, "Token not recognised" | Your local key is not on the API's list of keys that can carry the write role | Restart the API after `export TOKEN_WRITE_KEYS="$(scripts/public-keys.sh fingerprint local/token-public.pem)"` |
| The build fails at `spotlessJavaCheck` | The code is not formatted | Run `./gradlew spotlessApply` |
| The build fails with a warning shown as an error | The compiler's warnings fail the build | Fix what it reports. See [Guidelines](../guidelines.md#code-style) |
| The build passes very quickly and you doubt the tests ran | Gradle reused the results of an earlier run | Run `./gradlew clean build --no-build-cache` |
| Loading the example schemes says `duplicate key value` | They are already loaded | Nothing. Or start again with `docker compose down --volumes` |

## Where to go next

- [Architecture](architecture.md), for how it fits together.
- The [README](../README.md), for every setting and command, and how tokens work.
- [Find funding](https://github.com/govuk-business/business-finding-funding), the website that calls this API.
