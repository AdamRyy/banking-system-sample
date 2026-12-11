# 0014. Test source roots per layer, one owner per rule

Status: Accepted
Date: 2026-12-11
Supersedes: 0006

## Context
ADR 0006 kept unit tests in `src/test/java` and integration tests in a sibling root, `src/integrationTest/java`. An
end-to-end layer was added, and the integration root sat outside `src/test`. The same rules were also tested on several
layers at once (e.g. JWT checks in `JwtConfigTest` and again through MockMvc), so one broken rule failed many tests.

## Decision
- Three test source roots under `src/test`, packages unchanged so package-private helpers still work:

  | Root | Contents | Class name | Runner |
  | --- | --- | --- | --- |
  | `src/test/unit/java` | unit and web-slice (`@WebMvcTest`) tests | anything else | Surefire, `./mvnw test` |
  | `src/test/integration/java` | Testcontainers PostgreSQL / Kafka tests | `*IntegrationTest` | Failsafe, `./mvnw verify` |
  | `src/test/e2e/java` | real HTTP on a random port, PostgreSQL + Kafka | `*E2ETest` | Failsafe, `./mvnw verify` |

- `pom.xml` sets `testSourceDirectory` to the unit root; `build-helper-maven-plugin` adds the other two. Surefire
  excludes `*IntegrationTest` and `*E2ETest`, Failsafe includes only those.
- A rule is tested in full only in the test of the class that owns it. Other layers keep at most one case that proves
  the wiring (e.g. one invalid token → 401 through the filter chain).

## Consequences
- All roots compile into `target/test-classes`, so integration and E2E tests can use helpers from the unit root
  (e.g. `controller/TestHeaders`).
- The runner is still chosen by class name, not by directory: a test in the wrong root with the wrong suffix runs in
  the wrong phase.
- E2E runs in every `./mvnw verify` (there is no CI to run it separately).
