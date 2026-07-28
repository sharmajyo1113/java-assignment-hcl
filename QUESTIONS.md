# Questions

Here are 2 questions related to the codebase. There's no right or wrong answer - we want to understand your reasoning.

## Question 1: API Specification Approaches

When it comes to API spec and endpoints handlers, we have an Open API yaml file for the `Warehouse` API from which we generate code, but for the other endpoints - `Product` and `Store` - we just coded everything directly. 

What are your thoughts on the pros and cons of each approach? Which would you choose and why?

**Answer:**
```txt
OpenAPI-first (Warehouse):

Pros:
- The YAML file is the single source of truth for the contract. Frontend/mobile
  teams, API gateways, and other services can consume it directly (mock servers,
  client SDKs, contract tests) without waiting on the Java implementation.
- The generated interface (WarehouseResource) forces the implementation to match
  the spec at compile time - if the YAML changes, the build breaks until the impl
  catches up, so spec and code can't silently drift.
- Request/response DTOs, validation annotations, and status codes are generated
  consistently, so you don't get one endpoint validating a field and another
  forgetting to.

Cons:
- Extra build step (code generation) adds friction: IDE setup (marking generated
  sources root), slower incremental builds, and generated code that's sometimes
  awkward to work with (e.g. WarehouseResourceImpl has to convert between the
  generated `com.warehouse.api.beans.Warehouse` and the domain `Warehouse` model).
  This assignment's own GETTING_STARTED.md needs a manual step to mark the
  generated-sources folder, which is a bit of a smell.
- YAML for anything non-trivial (oneOf/anyOf, complex validation, conditional
  fields) gets verbose and harder to review than the equivalent Java.
- Two things to keep in sync mentally: the YAML and the generator's mapping
  behavior/quirks (e.g. how it handles optional fields, ID types, etc.).

Hand-coded (Product, Store):

Pros:
- Faster to iterate for a small/internal API - no codegen step, no generated
  classes to reconcile with domain models. You see exactly what runs.
- Full control: you can use Panache entities directly as the "API model" for
  simple CRUD, add custom error handling (see StoreResource's ExceptionMapper),
  and keep everything in one file that's easy to trace end-to-end.

Cons:
- Nothing enforces the contract - it's implicit in the code. There's no
  machine-readable spec unless someone remembers to generate it from annotations
  and keep it accurate, so external consumers or contract tests have nothing
  authoritative to build against.
- Easy for endpoints to drift from each other in convention (Store returns the
  Panache entity directly with public mutable fields; nothing stops a future
  endpoint from leaking persistence details into the API differently).

Which would I choose:

It depends on who consumes the API, not just how "important" the resource is:
- For a resource that's genuinely internal, low-churn, and only consumed by this
  monolith's own UI (arguably Product/Store here), hand-coding is fine and
  faster - the ceremony of OpenAPI generation isn't earning its keep.
- For anything with external/cross-team consumers, non-trivial validation rules,
  or where the contract itself is a deliverable (Warehouse, which has real
  business rules around capacity/location/archiving), I'd go OpenAPI-first. The
  build-time coupling between spec and implementation is worth the extra
  friction, and it gives you a natural place to generate docs/SDKs/mocks.

In this specific codebase I'd actually push to make it consistent one way -
having two different conventions in the same monolith means every new engineer
has to learn "which style does this resource use" before touching it. If I had
to pick one default for the whole project, I'd lean OpenAPI-first even for
Product/Store, since the annotation/DTO boilerplate it saves compounds as the
API surface grows, and the compile-time contract enforcement has caught real
bugs for us elsewhere (e.g. it would have caught it immediately if a required
field were silently dropped from a response).
```

---

## Question 2: Testing Strategy

Given the need to balance thorough testing with time and resource constraints, how would you prioritize tests for this project? 

Which types of tests (unit, integration, parameterized, etc.) would you focus on, and how would you ensure test coverage remains effective over time?

**Answer:**
```txt
Prioritization, roughly in order of ROI for this specific project:

1. Domain/unit tests on the use cases (Archive/Replace/CreateWarehouseUseCase).
   These are cheap (no DB, no HTTP, run in milliseconds), and this is where the
   actual business rules live (capacity limits, archived-state checks, location
   validation). Every validation branch should have a test - this is the
   highest value-per-minute-spent category, and it's the safety net that lets
   you refactor the domain layer with confidence.

2. Parameterized tests for validation edge cases. WarehouseValidationTest and
   ReplaceWarehouseUseCaseTest already do this well (capacity > location max,
   stock > capacity, invalid location, duplicate code) - one test method,
   many scenarios via @MethodSource. This scales much better than writing a
   new @Test method per edge case, and it makes it obvious when a case is
   missing (you just add a row).

3. Concurrency/optimistic-locking tests, but only for the specific data paths
   that are actually mutated concurrently in production (warehouse capacity/
   stock/archive here). These are the most expensive tests to write and the
   easiest to get wrong (as this codebase demonstrated - the repository's
   update() method used a bulk JPQL UPDATE that silently bypassed the @Version
   column, so lost updates were possible even though a concurrency test
   existed and "passed" under the lucky timing). I'd keep a small number of
   deterministic, targeted tests here (like WarehouseOptimisticLockingTest,
   which directly manipulates two EntityManager references to force a version
   conflict) rather than relying only on ExecutorService/CountDownLatch races,
   which are inherently timing-dependent and prone to flakiness or false
   confidence. Thread-based races are still worth having for the "does the
   whole path work under real contention" story, but the deterministic test
   should be the one you trust to catch a regression in CI.

4. Integration tests through the real HTTP layer (RestAssured against
   @QuarkusTest/@QuarkusIntegrationTest), for the handful of critical flows:
   create -> get -> archive -> replace-rejected-because-archived, and the
   store creation -> legacy-system-sync-only-on-commit flow. These are slower
   and more brittle (they break on unrelated refactors), so I'd keep them
   focused on end-to-end business flows and transaction-boundary behavior
   rather than re-testing validation logic already covered at the unit level.

5. Database-specific tests (unique constraints, null handling, JPQL queries)
   only where the behavior genuinely depends on the DB engine, not general
   CRUD - e.g. WarehouseTestcontainersIT's unique-constraint test is worth
   having since it verifies a guarantee the domain layer relies on but doesn't
   itself enforce.

What I would NOT spend much time on: testing framework/library behavior (e.g.
that Panache's listAll() returns a list), or duplicating the same validation
check at both the unit and HTTP-integration level for every single rule -
pick the cheapest layer that can prove that behavior and let the more
expensive layer cover only the things unique to it (routing, serialization,
status codes, transaction boundaries).

Keeping coverage effective over time:
- Treat a bug fix as incomplete without a regression test that fails on the
  old code - this is exactly how I approached the transaction-boundary bug in
  StoreResource (fireAsync firing regardless of commit/rollback) and the
  optimistic-locking bug in WarehouseRepository.update(): both already had
  tests that should have caught them (StoreTransactionIntegrationTest and the
  concurrency tests), so the real lesson is to make sure new tests are
  actually asserting the specific thing you changed, not just a loose "either
  outcome is fine" condition that can silently start passing for the wrong
  reason.
- Prefer deterministic tests over timing-dependent ones wherever the same
  guarantee can be proven without a race (e.g. WarehouseOptimisticLockingTest
  over relying solely on WarehouseConcurrencyIT's executor-based races).
- Run the suite multiple times in CI (or at minimum before merging anything
  touching concurrency/transactions) to catch flakiness before it lands -
  a test that passes once under a race condition proves nothing.
- Keep unit tests fast and DB-free so they run on every save/compile; reserve
  Testcontainers/HTTP-level tests for a separate, slower CI stage so the fast
  feedback loop doesn't degrade as the suite grows.
```
