# Connect and charts

Written for: notebook users connecting APIs to space data and plotting results.

The Recipe Book ends with **Connect**, then **Charts**. Selecting or inserting a recipe performs no HTTP request and runs no code. Execute the inserted cells explicitly. These recipes use block notebooks; the simple sample connections/plots need no AgentSpaces peer, while REST import and space charts require a configured group and space.

## Public examples and automated checks

REST examples use [JSONPlaceholder](https://jsonplaceholder.typicode.com/), whose documented API offers sample posts without registration. Its POST example returns a simulated creation response; the demo does not persist those writes.

OAuth examples use [Duende’s public IdentityServer demo](https://demo.duendesoftware.com/). Its published machine-to-machine client is `m2m`, with the public demo credential `secret` and scope `api`. The protected sample resource is `/api/test`. The recipe discovers the token endpoint from the issuer’s OIDC metadata, obtains a client-credentials access token, and calls that resource. These are deliberately public demonstration settings, not private credentials.

This is OAuth2 machine-to-machine authorization using OIDC discovery. It does not perform browser/user login, request an ID token, or claim to validate user identity. Interactive authorization-code/PKCE login would require a separate callback/session workflow.

The normal Maven build executes the same recipe source against a loopback HTTP/OIDC fixture. It checks the form grant, bearer authorization, redaction, rejection of redirects/plain remote HTTP, and body limits without depending on internet availability. The **Public Connect recipe checks** workflow is manually dispatched and performs an automated public REST/discovery/authenticated-API build check. It uses no account registration or repository secrets. Run the public check locally with:

```bash
mvn -B -ntp -pl console -am verify -Dtest=PublicConnectTest \
  -Dsurefire.failIfNoSpecifiedTests=false -Dconsole.network=true
```

The public recipe check passed locally against JSONPlaceholder and Duende during this change. Public-service availability remains outside the normal deterministic build.

## Connect recipes

| Recipe | Behavior |
|---|---|
| REST / read JSON | GET `/posts/1`, parse JSON, and display the sample object. |
| REST / POST JSON | Send a sample JSON body to `/posts`; the public demo simulates persistence. |
| REST / import into a space | Fetch a post and write a typed WebPost into the selected space with a ten-minute lease. |
| OIDC / discover an issuer | Fetch metadata and require its issuer to match the configured issuer. |
| OAuth2 / authenticated REST | Discover, request a bearer token using client credentials, then call the protected resource. |

Override settings through environment variables before launching the console:

| Variable | Default |
|---|---|
| AGCONSOLE_REST_BASE | `https://jsonplaceholder.typicode.com` |
| AGCONSOLE_OIDC_ISSUER | `https://demo.duendesoftware.com` |
| AGCONSOLE_OAUTH_CLIENT_ID | Public demo `m2m` |
| AGCONSOLE_OAUTH_CLIENT_SECRET | Public demo `secret` |
| AGCONSOLE_OAUTH_SCOPE | `api` |
| AGCONSOLE_OAUTH_RESOURCE | Issuer URL plus `/api/test` |
| AGCONSOLE_HTTP_LOOPBACK | Off; set `true` only to permit HTTP loopback test endpoints. |

NotebookHttp uses HTTPS for remote calls, connection/request deadlines, a 1 MiB response limit, JSON response checks, and no redirects. Token endpoints must share the configured issuer’s origin. The current machine-to-machine example uses client-secret POST authentication. Tokens remain local to the helper and are not returned to script bindings/results; known credential fields and token text are redacted from the API response. Do not add your own token/secret printing. HTTP errors report status without copying response bodies into diagnostics. There is no automatic retry, token cache, or refresh; rerunning a write can send new work, and a timeout does not prove the remote operation failed.

## Charts and plotting choices

The implementation uses a data-only chart specification and headless Java2D rendering. The worker returns the specification, the desktop renders a scaled inline preview below the editor, and **Open chart…** opens a larger native view. Chart views survive editor rebuilds and are disposed with their notebook. HTML export embeds a full-size PNG with no JavaScript or external assets. No file or browser is opened automatically.

| Option considered | Fit for this console |
|---|---|
| Java2D, selected | Already bundled with Java; works headlessly, crosses the worker boundary as validated data, and exports offline PNGs. Appropriate for the initial static plot set. |
| [XChart](https://knowm.org/open-source/xchart/) | Bundled for category-bar rendering in the readiness notebooks. Set `spec.renderer = 'xchart'` on a bar chart specification; the result still crosses the worker boundary as data and exports offline. |
| [Plotly.js](https://plotly.com/javascript/) | A browser chart library with interactive/scientific plots; would require a web renderer and JavaScript asset integration in this Swing application. |

Initial recipes cover line, bar, scatter, histogram, pie, and a sales chart read from a space. The space recipe writes leased, batch-tagged sample Sales records, reads this peer’s local batch, groups by region, and plots EU 170 / US 80. It does not claim a global transactional snapshot.

Return the chart as the final cell expression:

```groovy
import ai.badmonkey.agentspaces.groovy.console.NotebookCharts
NotebookCharts.plot('bar', 'Orders by region', ['EU', 'US'], [170, 80])
```

`plot(kind, title, x, y)` accepts one series of matching lists with 1–200 finite values. Line/scatter x values are numeric and retain input order. Bars/pies use category labels. Pie charts allow at most 16 categories and require nonnegative values with positive total. `histogram(title, values, bins)` accepts up to 200 observations and 1–40 bins. Titles/labels are bounded; exported labels are escaped. These are static basic plots, with no interactive zoom, multi-axis, or multi-series layer yet. Inspect the returned spec for underlying values; `NotebookCharts.png(spec)` returns PNG bytes for an explicitly authored file export.

Tests execute every chart recipe in an isolated worker, decode rendered PNGs, validate malformed/oversized data rejection, verify space-derived totals, and check embedded HTML images. The desktop test exercises the inline tab, larger view, and retained result after rebuilding editors.
