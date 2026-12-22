## Summary

<!-- What changed and why? -->

## Type of Change

- [ ] Feature
- [ ] Bug fix
- [ ] Refactor / chore
- [ ] Documentation
- [ ] System manifest / skin / locale

## Checklist

- [ ] Stays within the current roadmap stage (no premature Stage 3 network/sync code).
- [ ] Follows deep module boundaries in `docs/architecture.md` (no Tailwind CSS, no SQL outside
  `io.github.spechurkin.storage`).
- [ ] Preserves `extraFields` and round-trip compatibility if `InteropCodec` or manifests changed.
- [ ] Keeps `en` and `ru` locale catalogs synchronized (keys and placeholders) if user-facing text
  changed.
- [ ] Updates `CHANGELOG.md` under `[Unreleased]` for user-visible changes.
- [ ] Relevant checks/tests run (list commands and results below).

## Verification

<!-- Exact commands run and results, plus anything skipped or untested. -->
