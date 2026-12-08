# FBL conformance corpus

The example bindings (`*.fbl`) and their grammars (`*.lark`), the round-trip fixtures (`fixtures/`), the refused bindings (`refused/`), the example registrations (`registrations/`), the linked documents (`links-example/`) and the JSON Schema of FBL, the Format Binding Language, as `specifications/fbl/` holds them.

| | |
| --- | --- |
| Source | [`specifications/fbl/`](https://github.com/etalii-adp/etalii.adp/tree/4b3e4c32df13b00867dc995fe94de78c496b68d7/specifications/fbl) in `etalii-adp/etalii.adp` |
| Commit | `4b3e4c32df13b00867dc995fe94de78c496b68d7` |
| Licence | [Apache License 2.0](https://github.com/etalii-adp/etalii.adp/blob/4b3e4c32df13b00867dc995fe94de78c496b68d7/LICENSE) (`Apache-2.0`), Copyright © Peter Vrenken 2026 |

These files are never edited here. Every one is byte for byte the blob of that commit: fixtures state byte offsets, so `.gitattributes` keeps `fbl/testdata/**` from line-ending conversion, and `CorpusUnchangedTest` compares each file with its line in `SHA256SUMS`.

A newer FBL is taken up by copying again, which replaces this folder and `../definitions/` as a whole:

```sh
scripts/sync-fbl-corpus.sh --adp-ref <commit> --standalone-ref <commit>
```

On Windows: `.\scripts\sync-fbl-corpus.ps1 -AdpRef <commit> -StandaloneRef <commit>`. Both read git objects, so nothing is converted. Tests that the newer corpus brings and the library does not pass yet are listed in `../pending.json` (etalii.adp spec 108).
