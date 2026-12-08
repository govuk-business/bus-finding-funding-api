# Runbook

How to look after the funding data API when it is running.

> **This is still being written.** The API has only just been set up to deploy to Heroku. Sections marked "to be written" are filled in once there is experience of running it. Remove this note when none are left.

## The service at a glance

| | |
| --- | --- |
| What it does | Publishes funding schemes as JSON to GOV.UK Business services |
| Who uses it | Find funding. No one else yet |
| What happens if it is down | Find funding keeps showing the schemes it last read, until it is restarted |
| Who owns it | The GOV.UK Business Find funding team (`@govuk-business/govuk-business-finding-funding-dev`) |
| Where it runs | The Heroku app `govuk-business-funding-data`. Its address is on the `heroku` environment in GitHub (**Code > Deployments**) |
| Where its database is | Heroku Postgres, attached to the same app. Separate from the TypeScript API's database |
| Hours of support | To be written. It is a prototype, with no out of hours support |

## Is it healthy?

These need no token.

| Check | Healthy answer | What it tells you |
| ----- | -------------- | ----------------- |
| `GET /health` | Status 200, with `"status":"UP"` in the JSON | The API is running and can reach its database |
| `GET /health/liveness` | Status 200 | The API is running |
| `GET /health/readiness` | Status 200 | The API is ready for requests |
| `GET /info` | Status 200 | Which build is running: its number, commit and branch |

To check that a client can read the schemes, call `/v1/schemes` with a valid token and expect status 200.

To be written: who watches these checks, and how the team is told when one fails.

## Logs

The API writes to standard output: a few lines as it starts, and the details of any unexpected error. It never writes a token to the logs.

A line containing `Unexpected error` means a request failed inside the API, and the client was sent status 500.

On Heroku, read them with `heroku logs --tail -a govuk-business-funding-data`, or under **More > View logs** on the app's page. Heroku keeps only the most recent 1,500 lines, and nothing is kept once they roll off.

## Common tasks

### Issue or replace a client's token

Run the **Issue a token** workflow from the Actions tab. It signs a token, checks the API accepts it, and puts it in the client's setting on Heroku. The [README](../README.md#issue-a-token-for-a-client-on-heroku) has the steps.

A token lasts 90 days unless you choose otherwise. The summary of the workflow run gives the date it expires.

To be written: where the team records each token's expiry date, and who is reminded.

### Change the key pair

Do this if the private key may have been seen by someone who should not have it. Every token signed with the old key stops working at once, so every client needs a new token straight away. The steps are in the [README](../README.md#setting-it-up).

### Deploy a new version

Merge the change to `main`. The **Test and deploy** workflow deploys it once the checks pass, and puts the previous version back by itself if the new one does not start or answer. To deploy `main` again without a change, run the workflow by hand from the Actions tab. The [README](../README.md#deploy-to-heroku) describes each step.

### Go back to the previous version

Run `heroku releases -a govuk-business-funding-data` to find the version to go back to, then `heroku rollback v<number> -a govuk-business-funding-data`. This puts back that version's images and its settings, so a setting changed since then goes back too: check `TOKEN_PUBLIC_KEY` afterwards if the key pair has been changed. A database migration is not undone by going back, which is why a migration must still work with the code that was live before it. See [Guidelines](../guidelines.md#changing-the-database).

Then revert the change on `main`, or the next deploy brings it back.

### Copy schemes from the TypeScript API

`scripts/copy-schemes.sh` replaces the schemes in one database with those in another. See the [README](../README.md#funding-data). It refuses to copy from a database with no schemes.

## When something is wrong

### Every request gets status 401

| What to check | How |
| ------------- | --- |
| Has the client's token expired? | The summary of the workflow run that issued it gives the date |
| Was the key pair changed? | A token signed with the old key is refused. Issue a new token |
| Is `TOKEN_PUBLIC_KEY` set on the API? | `heroku config:get TOKEN_PUBLIC_KEY -a govuk-business-funding-data`. It is a public key, so it is safe to show |

### Requests get status 403, "HTTPS required"

The client is calling an address that starts with `http://`. It must use `https://`. If it sent a token over plain HTTP, issue it a new one.

### The API does not start

It stops as it starts, with a message that names the setting, if `TOKEN_PUBLIC_KEY` is missing or is not a public key, or if `DATABASE_URL` cannot be read. The message never repeats the database password.

Heroku stops the API if it has not started listening within 60 seconds. Migrations run in the release step, not as the API starts, so they do not count towards that limit.

If a migration fails, the release step fails and Heroku keeps the version that was live. The deploy job's log has the release step's log in a section called "Release step log", with Flyway's error. `heroku releases:output -a govuk-business-funding-data` shows it too.

### The API is slow or runs out of memory

To be written, once there are measurements from Heroku. On a laptop the API starts in about a second. Its memory use has not been measured since the move to Java. The Kotlin version used about 220 MB with the memory limits Heroku sets for its smallest size.

## Contacts

To be written: who to tell, and where, when the API is down.

## Changes to this runbook

Change it in the same pull request as the change that makes it out of date.
