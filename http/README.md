# Requests for calling the API

`schemes.http` holds requests for the API, for the HTTP Client built into IntelliJ IDEA. Each request checks its own answer.

## Use them

1. Get a token. For the API on your laptop:

   ```sh
   scripts/local-token.sh
   ```

   To add or change schemes on your laptop, use `scripts/local-token.sh --write`. The API must first be started with your key on its list of write keys: see "Get a local token with the write role" in the README.

   For the API on Heroku, once your public key is on it (see "Call the API on Heroku from the command line" in the README):

   ```sh
   scripts/local-token.sh --env heroku
   ```

   The script saves the token in `http/http-client.private.env.json`, which git ignores and only you can read. The token lasts a day. Run the script again when it expires.
2. Open `schemes.http` in IntelliJ. Choose the environment, `local` or `heroku`, in the list at the top of the editor.
3. Run a request with the green arrow beside it, or run them all. The results show which checks passed.

On `local`, load the example schemes first, as the getting started guide shows, or the lists come back empty.

## Without IntelliJ

The same requests work from the command line with JetBrains' `ijhttp` tool, or in Docker:

```sh
docker run --rm --network host -v "$PWD/http:/workdir" jetbrains/intellij-http-client \
  --env-file http-client.env.json --private-env-file http-client.private.env.json --env local schemes.http
```

On a Mac, Docker cannot reach `localhost` on the laptop this way. Add `-V baseUrl=http://host.docker.internal:8080` to the end of the options.

With curl, `scripts/local-token.sh` prints the token, so it can be used straight away:

```sh
curl -H "Authorization: Bearer $(scripts/local-token.sh)" http://localhost:8080/v1/schemes
```

## Files

| File | What it holds | In git |
| ---- | ------------- | ------ |
| `schemes.http` | The requests | Yes |
| `http-client.env.json` | Each environment's address | Yes |
| `http-client.private.env.json` | Your tokens, written by `scripts/local-token.sh` | No |
