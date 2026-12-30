# Documentation

For developers joining the funding data API. Read in this order.

| Document | What it is for |
| -------- | -------------- |
| [Getting started](getting-started.md) | From a new laptop to the API running, its tests passing and a first change made |
| [Architecture](architecture.md) | What the API does, how a request passes through it, and why it is built this way |
| [Guidelines for developers](../guidelines.md) | The conventions to follow when you change the code |
| [Runbook](runbook.md) | How to look after the API when it is running. Parts are still to be written |
| [Planned endpoints](planned-endpoints.yaml) | The endpoints for adding and changing schemes, in the OpenAPI format. All of them are built. The endpoint that records an unchanged page is not in it. See below |

The [README](../README.md) is the reference: every setting, every command, and how tokens work.

The website that uses this API is [Find funding](https://github.com/govuk-business/business-finding-funding). It has its own getting started guide, written for a developer who knows Java and is new to TypeScript.

## Working with the planned endpoints

The endpoints for adding and changing schemes are built, as [application ADR-008](https://gov-uk.atlassian.net/wiki/spaces/GDSBU/pages/6125355052) decides. To use the real ones on a laptop, see [Get a local token with the write role](../README.md#get-a-local-token-with-the-write-role). A service can also be built against a stand-in. It needs Node.js, and is run from this repository:

```bash
npx @stoplight/prism-cli mock -p 4010 docs/planned-endpoints.yaml
```

The stand-in answers at `http://localhost:4010` with the examples in the file. It saves nothing.

- It needs an `Authorization: Bearer` header, but accepts any token.
- It checks that a request has the right shape, for example that a scheme has an `origin`. It does not check the rules, for example that the lowest amount is below the highest.
- A request with the wrong shape always gets the same example of a 400 response, whatever is wrong with it. The real reason is in the stand-in's own output, and in the `sl-violations` header of the response.
- To see how your service copes with an error, send a good request with a header that asks for it, for example `Prefer: code=412`.
- Without an `If-Match` header it answers 400, where the API answers 428.
- A set of changes gets the answer to a check. For the answer to a save, add the header `Prefer: example=save`.

The file is checked with `npx @redocly/cli lint docs/planned-endpoints.yaml`.
