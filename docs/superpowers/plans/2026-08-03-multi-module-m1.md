# Multi-module M1 Implementation Plan

> **For agentic workers:** Execute task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn the monolith into a Maven parent with empty sibling modules; all production code stays in `claw-app` and still builds/runs.

**Architecture:** Root `packaging=pom` aggregator; `claw-app` holds current `src/`; other `claw-*` modules are empty jars for future phases. No business logic moves in M1.

**Tech Stack:** Maven, Spring Boot 4.1.0, Java 21

## Global Constraints

- Keep `com.example.demo` package names unchanged.
- Do not move domain/service code out of app yet.
- `desktop-app/` stays outside Maven modules.
- `${user.dir}/data/*` must still resolve to **repo root** `data/` when using `mvn -pl claw-app spring-boot:run` (set workingDirectory to parent basedir).
- After M1: `mvn -q verify` green.

---

## File Structure

| Path | Responsibility |
|------|----------------|
| `pom.xml` | Parent aggregator (`claw-parent`), modules list, shared properties |
| `claw-app/pom.xml` | Boot app; inherits deps from current root pom; spring-boot plugin |
| `claw-app/src/**` | Existing monolith sources (moved) |
| `claw-infra/pom.xml` | Empty jar placeholder |
| `claw-agent-core/pom.xml` | Empty jar placeholder |
| `claw-domain-travel/pom.xml` | Empty jar placeholder |
| `claw-domain-culture/pom.xml` | Empty jar placeholder |
| `claw-domain-didi/pom.xml` | Empty jar placeholder |
| `claw-domain-mcdonalds/pom.xml` | Empty jar placeholder |
| `claw-adapter-ilink/pom.xml` | Empty jar placeholder |
| `claw-adapter-desktop/pom.xml` | Empty jar placeholder |
| `docker-compose.yml` | Point schema volume at `claw-app/src/...` |
| `docs/design/multi-module-architecture-design.md` | Mark M1 done |

Optional later (not M1): `claw-bom`, `claw-adapter-shell`.

---

## Task 1: Parent POM + empty modules

- [ ] Replace root `pom.xml` with parent (`artifactId` `claw-parent`, `packaging` `pom`)
- [ ] Create each empty module `pom.xml` (jar, minimal, parent relativePath `../pom.xml`)
- [ ] Create `claw-app/pom.xml` with current dependencies + boot plugin
- [ ] Wire `claw-app` to depend on empty modules (optional; design allows assemble later — **M1: app may depend on empty modules to prove reactor**, or only list them without deps; prefer **list in modules without forcing app deps yet** so empty jars don't change classpath semantics)

## Task 2: Move sources

- [ ] `git mv src claw-app/src` (preserve history)
- [ ] Update `docker-compose.yml` schema path
- [ ] Configure `spring-boot-maven-plugin` + `surefire` `workingDirectory` = `${project.parent.basedir}`
- [ ] Brief note in `desktop-app/README.md` start command

## Task 3: Verify

- [ ] `mvn -q verify`
- [ ] Update design doc Phase M1 checkboxes + 审阅记录
- [ ] Do not commit unless user asks

---

## Risks

- IDE run configs: set Working directory to repo root (same as today for data/).
- Hot reload path changes; cold restart still recommended.
