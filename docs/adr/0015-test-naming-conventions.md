# 0015. Test naming: `shouldXWhenY` methods, mandatory class suffixes

Status: Accepted
Date: 2026-12-23

## Context
Test methods were named `behaviour_scenario_expectedResult`. That puts the method under test first and the outcome
last. The name of a failing test should say first what was expected and then under which state. Maven also picks
the runner from the class name (ADR 0014), but the suffixes were only described there, not stated as a rule.

## Decision
- Test method names (`@Test`, `@ParameterizedTest`, `@ArchTest` members) follow
  `shouldExpectedBehaviourWhenStateUnderTest`: one camelCase identifier, no underscores, both parts required
  (`should[A-Z]...When[A-Z]...`). Examples: `shouldThrowJwtExceptionWhenHs256TokenIsExpired`,
  `shouldReturnNotFoundWhenTransfersRequestedForUnknownAccount`. When a class tests several methods, the `When` part
  names the action. Exceptions are named by type.
- Test class suffixes are mandatory per root:

  | Root | Class name | Run only this layer |
  | --- | --- | --- |
  | `src/test/unit/java` | neither suffix below | `./mvnw test` |
  | `src/test/integration/java` | `*IntegrationTest` | `./mvnw test-compile failsafe:integration-test failsafe:verify -Dit.test='*IntegrationTest'` |
  | `src/test/e2e/java` | `*E2ETest` | `./mvnw test-compile failsafe:integration-test failsafe:verify -Dit.test='*E2ETest'` |

## Consequences
- Nothing checks the rules automatically: they are kept by review and by `CLAUDE.md`.
- `-Dit.test` replaces Failsafe's `<includes>` for one run. Calling the Failsafe goals directly skips Surefire and
  `spotless:check`.
- Support classes (`*TestSupport`, `TestAccounts`, configurations) contain no tests and need no suffix.
