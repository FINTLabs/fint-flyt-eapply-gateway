# FINT Flyt eApply Gateway

Receives eApply form definitions as integration metadata and eApply instances, as JSON or multipart, and hands them to
FINT Flyt through [flyt-gateway-starter](https://github.com/FINTLabs/fint-flyt-gateway-starter).
C4 diagrams are in [docs/architecture.md](docs/architecture.md).

## API

| Method | Path                                                         | Description                                                                                               |
|--------|--------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------|
| `POST` | `/api/eapply/metadata`                                       | Receives a form definition as integration metadata. `422` if it is invalid                                |
| `POST` | `/api/eapply/instances`                                      | Receives an instance as JSON, or as multipart with an `instance` part (`application/json`) and file parts |
| `GET`  | `/api/eapply/instances/{sourceApplicationInstanceId}/status` | The archive case ID of an instance, from history-service. `404` if it is not archived yet                 |

Only tokens from eApply's NAM client are accepted (`novari.flyt.security.external`, source application
`EAPPLY`). The client ID is read from `fint.flyt.eapply.sso.client-id`, loaded from the secret
`fint-flyt-eapply-oauth2-client`, which authorization-service owns.

Each overlay sets `server.servlet.context-path` to its prefix, for example `/beta/fintlabs-no`, and the ingress forwards
the full path. The paths above, and `novari.flyt.security.external.paths`, are inside that context path.

## Technology

Spring Boot 4.2, Jackson 3, Java 25 and Kotlin, with flyt-gateway-starter 6 (versions in `gradle/libs.versions.toml`).

Swagger UI is at `/api/eapply/swagger-ui`, with the OpenAPI document at `/api/eapply/v3/api-docs` (`.yaml` for YAML).
They lie under `/api`, where flyt-security-starter only allows exact public paths, so each file the UI loads is listed
in `novari.flyt.security.public-paths`. `SwaggerAccessTest` fails if a springdoc upgrade needs another.

In a multipart instance, a value with `partName` refers to a file part: the file is stored in file-service and the value
becomes its file ID. `EapplyFormDefinitionValidator` checks the form definitions (unique element IDs, only groups can
have children and repeat), and Bean Validation checks that instances have `metadata.formId`, `metadata.instanceId` and
elements with `id`.

## Running Locally

Start Kafka on `localhost:9092` with `docker compose up -d` (`--profile tools` adds Kafdrop on http://localhost:19000),
then run `./gradlew bootRun --args='--spring.profiles.active=local-staging'`.

- Calls need a token from eApply's NAM client, and `fint.flyt.eapply.sso.client-id` set to that client ID.
- The status endpoint asks `fint-flyt-history-service` on `http://localhost:8083`.
- The gateway calls FLYT services with `fint-flyt-authorization-oauth2-client` and file-service with
  `fint-flyt-file-oauth2-client`, so set `FINT_FLYT_AUTHORIZATION_SSO_CLIENT_ID`,
  `FINT_FLYT_AUTHORIZATION_SSO_CLIENT_SECRET`, `FINT_SSO_CLIENT_ID` and `FINT_SSO_CLIENT_SECRET` from a beta namespace.

`./gradlew check` runs the tests and ktlint.

## Dependency Locking

The build uses [Gradle dependency locking](https://docs.gradle.org/current/userguide/dependency_locking.html), so every build resolves exactly the same direct and transitive versions. The locked versions live in the committed `gradle.lockfile` files. A pull request therefore shows every transitive version change it causes. Gradle plugins are not locked, because Dependabot only updates `gradle.lockfile`; their versions are pinned in `gradle/libs.versions.toml` instead.

**Automatic (Dependabot):** Dependabot updates the lockfiles in its own pull requests, so no manual step is needed. If two Dependabot pull requests conflict in a lockfile, Dependabot rebases the remaining one after the first is merged. If it does not, comment `@dependabot recreate` on the pull request.

**Manual:** Any change you make by hand that affects dependency resolution requires regenerating the lockfiles. That covers versions, constraints, and adding or removing a dependency:

```bash
./gradlew dependencies --write-locks
```

Commit the updated lockfiles together with the change. If you forget, the build fails both locally and in CI with an error saying the resolved version "is not part of the dependency lock state".
