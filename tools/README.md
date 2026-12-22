# tools — what judges panorama, and the briefs of those who build it

Everything here is covered by the lock ([METHOD.md](/METHOD.md)): the implementing session
cannot change it.

## tools/specs — the checks

Taken from drome's `tools/python/specs/`, cut to what panorama has. They need the packages of
`tools/specs/requirements.txt`.

| Script | Does | Run |
|---|---|---|
| `check_specs.py` | numbering without gaps, citations that exist, a Verify and a scenario for every FS, each Scenarios line equal to the tags | every push |
| `check_gherkin.py` | the Gherkin parses; placeholders and Examples columns match | every push |
| `regen_features.py` | copies a part's Gherkin into `test/features/`; `--check` fails if a file differs | by the tester; `--check` on every push |
| `check_coverage.py` | a behave report as a result per FS, with `test/GATE` applied | every push, once there is code |
| `drome_bin.py` | prints the pinned drome's path, after checking its digest against `tools/drome.pin` | before BS-1, in CI and by a session |
| `check_lock.py` | fails a pull request of `drome-coder` that changes what judges it | every pull request |

## tools/claude — the role sessions

- **`test-session.md`** and **`implement-session.md`** are the briefs. The owner starts a
  session with the line each brief quotes, naming the batch, the approved tag, the scenarios and
  the coordinating session.
- **`tester.json`** and **`implementer.json`** are each session's early stop, copied to its
  clone's `.claude/settings.local.json` before it starts. They are not what holds: the lock is
  on the account, checked on every pull request.
