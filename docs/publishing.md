# Publishing Substrate

Publication is opt-in. A module is part of the supported Maven surface only when its `module.yaml`
applies `publishing.module-template.yaml`. The template supplies the shared `io.opensrc.substrate`
coordinates, Maven Central signing, sources, license, developer, website, and SCM metadata. Each
published module supplies its own description.

## Maven Central modules

The public Maven surface is:

- Core contracts: `substrate.context`, `substrate.logging`, `substrate.service`, `substrate.protocol.contract`,
  `substrate.host.contract`, and `substrate.gateway.contract`.
- Runtime: `substrate.host`, `substrate.host.webapp`, `substrate.protocol.jsonrpc`, `substrate.protocol.rsocket`,
  `substrate.proxy.factory`, `substrate.gateway`,
  `substrate.gateway.ktor`, `substrate.gateway.typescript`, `substrate.actuator`, `substrate.service.explorer`,
  `substrate.telemetry.otel` and `substrate.subsystem`.
- Build-time libraries: `substrate.contract.ksp`, `substrate.rpc.schema.ksp`, `substrate.subsystem.ksp`,
  `substrate.rpc.compiler`, and `substrate.rpc.typescript.ksp`.
- Supporting libraries: `substrate.test` and `substrate.stdlib`.

## Deliberately excluded

- `test.*` modules are executable specifications and examples, not supported dependencies.
- `substrate.build.gateway` and `substrate.build.jib` are Kotlin Toolchain plugins rather than Maven library
  modules. Their distribution needs a separate plugin publication path.
- TypeScript packages under `typescript/` use npm publication rather than Maven Central.

## npm packages

Publish `@opensrc/substrate-rpc-sdk` first. The three transports depend on that exact version.

- `@opensrc/substrate-rpc-sdk-rsocket`
- `@opensrc/substrate-rpc-sdk-jsonrpc`
- `@opensrc/substrate-rpc-sdk-http`

## Local verification

Run `./scripts/verify` from the checkout, or `./scripts/verify --native` on Apple silicon with full
Xcode. The script installs a fresh unsigned compiler plugin in Maven local and checks that a consumer
missing its descriptor reports the correct compiler error. It then tests the JVM modules, generates
gateway artifacts, installs locked npm dependencies, checks generated SDKs, and compares the Explorer
client and assets with fresh output. The workflow uses Node 26. The unsigned bootstrap uses an isolated
copy of the plugin project with Central disabled. Release signing settings are unchanged.

## Release commands

Use the root script from any working directory:

```shell
./publish                       # Show options; do nothing
./publish all                   # Maven Central, then npm
./publish npm                   # npm only
./publish mavenCentral          # Maven Central only
./publish local                 # Signed Maven local publication and npm tarballs
./publish local --dry-run       # Preview local commands; no credentials needed
```

`--dry-run` works with each mode (`all`, `npm`, `mavenCentral`, and `local`), before or after the
mode name. Without a mode, including with only `--dry-run`, the script shows help and exits.

The script builds the TypeScript packages and bundled Service Explorer first. For Maven it bootstraps
`substrate.rpc.compiler` into Maven local before compiling consumers, then explicitly selects modules that
reference `publishing.module-template.yaml`. This excludes test modules and local build plugins
from the Maven release. Local npm tarballs go to
`build/npm-release/`. The script stops on the first failed command; it does not bump versions, commit,
push, or tag. Tests should already have passed for the release commit.

For Maven, the script finds your existing GPG secret signing key and asks privately for its passphrase
(press Enter for an unencrypted key). If several usable keys exist, it shows a numbered selection.
Set `signing.keyId` in the local credentials file or `SUBSTRATE_SIGNING_KEY_ID` in the environment to a
fingerprint to skip that selection. It exports the key directly into
memory and passes the key and passphrase only to the Kotlin publishing processes; no private-key file
is created. A missing key or failed export stops the script before building or publishing.

For automation, you can still supply `KOTLIN_TOOLCHAIN_SIGNING_KEY` and
`KOTLIN_TOOLCHAIN_SIGNING_KEY_PASSPHRASE`; set the latter to an empty string for an unencrypted key.
These also avoid the terminal prompt. `--dry-run` never accesses GPG or prompts.

Set up the local credentials file:

```shell
cp -n repository-credentials.properties.example repository-credentials.properties
chmod 600 repository-credentials.properties
```

Fill in `mavenCentral.username` and `mavenCentral.password` with your Central user-token credentials,
and optionally `signing.keyId` with your GPG fingerprint. The file is Git-ignored. Store neither the
private key nor its passphrase there; the script reads only these three properties.

The script accepts literal single-line `key=value` entries, with optional whitespace before the key
and value, and lines starting with `#` or `!` as comments. Do not quote values or use Java properties
escapes or continuations. Characters such as `=`, `$`, and `#` inside values are literal. Other
properties are ignored, so repository credentials used by the toolchain can coexist in this file.
This loading is provided by `./publish`; direct `./kotlin publish` commands still need the environment
variables. Help, dry runs, and npm-only publication do not read the file.

Environment variables override file values, including explicitly empty values:

- `KOTLIN_TOOLCHAIN_MAVEN_CENTRAL_USERNAME`: Central user-token username, for `mavenCentral` and `all`.
- `KOTLIN_TOOLCHAIN_MAVEN_CENTRAL_PASSWORD`: Central user-token password, for `mavenCentral` and `all`.
- `SUBSTRATE_SIGNING_KEY_ID`: GPG fingerprint.

Central credentials are passed only to Kotlin publishing processes, not npm lifecycle scripts.

For npm, run `npm login` first. `all` checks npm authentication and required Maven variables before
publishing anything. Keep the terminal interactive if npm requests browser or one-time-password
authentication. Maven uses `publishingMode: auto`: uploading is followed by validation and publication.

If a release stops partway through, check which packages are already published before retrying.
The script does not skip existing versions or roll back successful publications. To resume with a
single package, run a command such as `npm publish --workspace @opensrc/substrate-rpc-sdk-http`
from `typescript/`.
Verify remote Maven/npm availability and a clean consumer before tagging the release.
