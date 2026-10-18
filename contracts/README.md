# Account contract fixtures

These six public test fixtures are snapshots of the authoritative [Oddward backend fixtures](https://github.com/kaustabhws/oddward-backend/tree/d01c67a/contracts/fixtures), copied from backend commit `d01c67a`. They contain synthetic accounts and no credentials. Android tests use these local copies so this repository works independently.

When the contract changes, update these copies together with Android DTOs/tests. If a sibling `backend/contracts/fixtures` directory exists, `python tools/check_foundation.py` compares the fixture JSON and fails on drift. The separate backend and Convx repositories are optional for ordinary Android builds and tests.
