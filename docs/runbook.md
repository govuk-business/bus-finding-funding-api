# Runbook

How to look after the funding data API when it is running.

> **This is still being written.** The API has only just been set up to deploy to Heroku. Sections marked "to be written" are filled in once there is experience of running it. Remove this note when none are left.

## The service at a glance

| | |
| --- | --- |
| What it does | Publishes funding schemes as JSON to GOV.UK Business services |
| Who uses it | Find funding, which reads the schemes, the funding validator, which reads them to prepare drafts, and the Funding admin, the staff website that loads and changes them |
| What happens if it is down | Find funding keeps showing the schemes it last read, until it is restarted. Staff cannot load or change schemes through the Funding admin, and the funding validator cannot build drafts |
| Who owns it | The GOV.UK Business Find funding team (`@govuk-business/govuk-business-finding-funding-dev`) |
| Where it runs | The Heroku app `govuk-business-funding-data`. Its address is on the `heroku` environment in GitHub (**Code > Deployments**) |
| Where its database is | Heroku Postgres, attached to the same app |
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

The API writes JSON lines to standard output: a few as it starts, the details of any unexpected error, and one for each request. The [README](../README.md#logs) lists the fields. It never writes a token or an IP address to the logs.

A line containing `Unexpected error` means a request failed inside the API, and the client was sent status 500. Its `http.request.id` matches the request's own line.

On Heroku, read them with `heroku logs --tail -a govuk-business-funding-data`, or under **More > View logs** on the app's page. Heroku keeps only the most recent 1,500 lines, and nothing is kept once they roll off.

To see the requests only, and who made them:

```sh
heroku logs -n 1500 -a govuk-business-funding-data | grep -o '{.*RequestLogFilter.*}' | jq -c '{time: ."@timestamp", id: .http.request.id, client: .user.name, request: .message}'
```

Heroku's router writes its own line for each request, with the caller's IP address. Its `request_id` is the same as the API's `http.request.id`, so the two can be matched when that is needed.

## Common tasks

### Issue or replace a client's token

Run the **Issue a token** workflow from the Actions tab. It signs a token, checks the API accepts it, and puts it in the client's setting on Heroku. The [README](../README.md#issue-a-token-for-a-client-on-heroku) has the steps.

A token lasts 90 days unless you choose otherwise. The summary of the workflow run gives the date it expires.

To be written: where the team records each token's expiry date, and who is reminded.

### The keys the API accepts

The API accepts a token signed with any of these keys. `scripts/public-keys.sh list` shows the fingerprints of the keys it has now, and marks those that can carry the write role. Each should be on this list, and each on this list should be there.

| Fingerprint | Whose | Private key kept | Can carry the write role |
| ----------- | ----- | ---------------- | ------------------------ |
| `79a101b86598d7d0` | The **Issue a token** workflow, for clients that read | As the `TOKEN_PRIVATE_KEY` secret of the `tokens` environment in GitHub | No |
| `e3e6365d6718ceab` | Michael Willis, for calling the API from the command line | On his laptop, in `~/.funding-api-key` | No |
| `6ca115d0b5dd382c` | The **Issue a token** workflow, for the staff website and the funding validator | As the `TOKEN_WRITE_PRIVATE_KEY` secret of the `write-tokens` environment in GitHub | Yes |

The staff website's key, added on 18 December 2026, is the only one that can carry the write role. The [README](../README.md#setting-up-the-write-key) has the steps that set it up.

To add a developer's key, see [Call the API on Heroku from the command line](../README.md#call-the-api-on-heroku-from-the-command-line).

### The keys that can carry the write role

A token with the role that changes schemes, or the one that records that a page has not changed, is accepted only from a key that `scripts/public-keys.sh list` marks "can carry the write role". The fingerprints are in the API's `TOKEN_WRITE_KEYS` setting. The [README](../README.md#the-write-role) explains why.

- Only the key that signs the tokens of the staff website and the funding validator belongs there. Never add a developer's key, your own included.
- With no key marked, no token can change anything.

To stop every change to schemes at once, for example if the staff website's token may have been seen by someone who should not have it:

```sh
scripts/public-keys.sh stop-write <fingerprint>
```

The tokens of the staff website and the funding validator are then refused, for reading as well, until each has a token from a new key. The two share a key, so one cannot be stopped without the other. Find funding is not affected. To let a key carry the role, after adding the key: `scripts/public-keys.sh allow-write <fingerprint>`.

### Remove a key

Do this at once when someone leaves the team, or when a private key may have been seen by someone who should not have it:

```sh
scripts/public-keys.sh remove <fingerprint>
```

Every token signed with that key stops working as soon as Heroku has restarted the API, which takes a few seconds. Other keys are not affected. If the key could carry the write role, the script takes it off that list first. Take the key off the list above.

If it was the workflow's key for clients that read, Find funding stops reading schemes until it has a new token. Add a new key for the workflow first, as the [README](../README.md#setting-it-up) says, issue Find funding a new token, then remove the old key.

If it was the key for the staff website and the funding validator, neither can read or change anything until it has a new token. Make a new key pair and store its private key as in [Setting up the write key](../README.md#setting-up-the-write-key), add the public key and let it carry the write role with `scripts/public-keys.sh allow-write`, issue each of them a new token, then remove the old key. Issuing each token needs a second person's approval.

### Deploy a new version

Merge the change to `main`. The **Test and deploy** workflow deploys it once the checks pass, and puts the previous version back by itself if the new one does not start or answer. To deploy `main` again without a change, run the workflow by hand from the Actions tab. The [README](../README.md#deploy-to-heroku) describes each step.

### Go back to the previous version

Run `heroku releases -a govuk-business-funding-data` to find the version to go back to, then `heroku rollback v<number> -a govuk-business-funding-data`. This puts back that version's images and its settings, so a setting changed since then goes back too: run `scripts/public-keys.sh list` afterwards if a key has been added or removed since. A database migration is not undone by going back, which is why a migration must still work with the code that was live before it. See [Guidelines](../guidelines.md#changing-the-database).

Then revert the change on `main`, or the next deploy brings it back.

### Load the schemes again

If the database is lost or emptied, staff load the latest workbook again through the Funding admin. The schemes come back, but their history does not. On Heroku this needs the Funding admin's token: see [Setting up the write key](../README.md#setting-up-the-write-key).

### Check that personal data is being removed

On Heroku, `RECORD_WHO_MADE_CHANGES` is off, so no new personal data is kept, and the line below usually says `Records changed: 0`. When the API starts, it writes `Not recording who made each change to a scheme`. If it says `Recording` instead, remove the setting with `heroku config:unset RECORD_WHO_MADE_CHANGES -a govuk-business-funding-data`.

The API removes work email addresses, and the names of those who checked schemes, from the history two years after each change. The [architecture](architecture.md#personal-data) document says why. It does this by itself, a minute after it starts and every six hours after that, and writes one line each time:

```sh
heroku logs -n 1500 -a govuk-business-funding-data | grep -i 'personal data'
```

- `Removed personal data kept for P2Y from the history of schemes. Records changed: 0` is the usual line. No change is two years old before December 2028.
- `Personal data could not be removed` means it failed. The line has the reason. It is tried again six hours later, or as soon as the API is restarted.
- If there is no line at all from the last six hours, the API may have been restarted less than a minute ago, or Heroku no longer has the line.

### Backups

The database on Heroku is not backed up. Heroku is for trying out what the API does. Before the API is used in production it moves to the GOV.UK Business platform on AWS, with its database on Amazon RDS, and backups are set up there. The Lead Technical Architect for GOV.UK Business decided this on 16 December 2026.

So a change made through the API on Heroku cannot be recovered if the database is lost. The schemes can be loaded again from the latest workbook, as in [Load the schemes again](#load-the-schemes-again), but their history is lost.

The database is on Heroku's `essential-0` plan. To check that there are still no backups, and no schedule for making them:

```sh
heroku pg:info -a govuk-business-funding-data
heroku pg:backups -a govuk-business-funding-data
heroku pg:backups:schedules -a govuk-business-funding-data
```

If someone does make a backup, it holds the same work email addresses as the history, for as long as it is kept. On this plan, [Heroku keeps](https://devcenter.heroku.com/articles/heroku-postgres-backups):

- backups made on a schedule: daily ones for 7 days, and one weekly
- backups made by hand: the latest 5, however old they are. One can outlast the two years, so delete it when it is no longer needed, with `heroku pg:backups:delete <backup> -a govuk-business-funding-data`.

Heroku stores both kinds in the United States, wherever the database is.

Heroku also keeps copies of its own, which it calls continuous protection. On this plan we cannot restore from them, and Heroku does not say how long it keeps them.

Restoring a backup brings back any address that was removed after it was made. The API removes it again about a minute after it starts, or within six hours if it is already running.

## When something is wrong

### Every request gets status 401

| What to check | How |
| ------------- | --- |
| Has the client's token expired? | The summary of the workflow run that issued it gives the date |
| Does the API still have the key the token was signed with? | `scripts/public-keys.sh list`, compared with [the keys the API accepts](#the-keys-the-api-accepts). Public keys are safe to show |
| Does the token carry a role that changes anything, from a key that cannot carry it? | The API logs a warning for each one, with the key's fingerprint: `heroku logs -n 1500 -a govuk-business-funding-data \| grep 'TOKEN_WRITE_KEYS'`. If the fingerprint is a developer's, ask them what they were doing |

### Requests get status 403, "HTTPS required"

The client is calling an address that starts with `http://`. It must use `https://`. If it sent a token over plain HTTP, issue it a new one.

### The API does not start

It stops as it starts, with a message that names the setting, if `TOKEN_PUBLIC_KEY` is missing, is not a public key or has other text in it, or if `DATABASE_URL` cannot be read. The message never repeats the database password.

It also stops if `TOKEN_WRITE_KEYS` has anything that is not a fingerprint, or the fingerprint of a key the API does not have. `scripts/public-keys.sh list` says which of these it is:

- For the fingerprint of a key the API does not have, `scripts/public-keys.sh stop-write <fingerprint>` takes it out.
- For anything else, including a setting with only commas in it, empty the setting with `heroku config:unset TOKEN_WRITE_KEYS -a govuk-business-funding-data`. Then run `scripts/public-keys.sh allow-write <fingerprint>` for each key that should carry the write role. The script never shows a value that is not a fingerprint, in case it is secret. If it was a token or a key, treat it as leaked and replace it.

It also stops if `PERSONAL_DATA_KEPT_FOR` is empty, is not a length of time or is less than a month, and so does the release step. To go back to two years, remove the setting with `heroku config:unset PERSONAL_DATA_KEPT_FOR -a govuk-business-funding-data`.

Heroku stops the API if it has not started listening within 60 seconds. Migrations run in the release step, not as the API starts, so they do not count towards that limit.

If a migration fails, the release step fails and Heroku keeps the version that was live. The deploy job's log has the release step's log in a section called "Release step log", with Flyway's error. `heroku releases:output -a govuk-business-funding-data` shows it too.

### The API is slow or runs out of memory

To be written, once there are measurements from Heroku. On a laptop the API starts in about a second. Its memory use has not been measured since the move to Java. The Kotlin version used about 220 MB with the memory limits Heroku sets for its smallest size.

## Contacts

To be written: who to tell, and where, when the API is down.

## Changes to this runbook

Change it in the same pull request as the change that makes it out of date.
