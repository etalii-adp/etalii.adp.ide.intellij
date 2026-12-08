#!/usr/bin/env bash
# Copies FBL's conformance corpus and the bindings today's tool definitions name into fbl/testdata/,
# byte for byte from git objects, and writes SHA256SUMS and README.md beside them (etalii.adp spec 108,
# contracts/corpus-copy.md). With --check it copies nothing, reads no other repository, and exits with
# a code other than 0 when a file differs from its SHA256SUMS line, is missing, or is not listed.
#
#   scripts/sync-fbl-corpus.sh [--adp <path>] [--adp-ref <ref>] [--standalone <path>] [--standalone-ref <ref>] [--check]
set -euo pipefail

here="$(cd "$(dirname "$0")/.." && pwd)"
adp="$here/../etalii.adp"
adp_ref="origin/develop"
standalone="$here/../etalii.adp.ide.standalone"
standalone_ref="origin/develop"
check=0

while [ $# -gt 0 ]; do
    case "$1" in
        --adp) adp="$2"; shift 2 ;;
        --adp-ref) adp_ref="$2"; shift 2 ;;
        --standalone) standalone="$2"; shift 2 ;;
        --standalone-ref) standalone_ref="$2"; shift 2 ;;
        --check) check=1; shift ;;
        *) echo "Unknown option: $1" >&2; exit 2 ;;
    esac
done

conformance="$here/fbl/testdata/conformance"
definitions="$here/fbl/testdata/definitions"
export LC_ALL=C

# Every file under a folder, relative to it, sorted, without SHA256SUMS itself.
listed_files() {
    (cd "$1" && find . -type f ! -name SHA256SUMS | sed 's#^\./##' | sort)
}

write_sums() {
    local sums
    sums="$(mktemp)"
    (cd "$1" && listed_files . | while IFS= read -r f; do sha256sum -- "$f"; done) > "$sums"
    chmod 644 "$sums"
    mv "$sums" "$1/SHA256SUMS"
}

check_sums() {
    local folder="$1" problems=0
    if [ ! -f "$folder/SHA256SUMS" ]; then
        echo "$folder: no SHA256SUMS" >&2
        return 1
    fi
    local expected actual
    expected="$(sed -E 's/^[0-9a-f]{64}  //' "$folder/SHA256SUMS" | sort)"
    actual="$(listed_files "$folder")"
    if [ "$expected" != "$actual" ]; then
        diff <(printf '%s\n' "$expected") <(printf '%s\n' "$actual") | sed -n 's/^< /listed and missing: /p; s/^> /not listed: /p' >&2
        problems=1
    fi
    if ! (cd "$folder" && sha256sum --quiet --check SHA256SUMS 2>/dev/null); then
        (cd "$folder" && sha256sum --check SHA256SUMS 2>/dev/null | grep -v ': OK$' | sed 's/^/differs: /') >&2 || true
        problems=1
    fi
    return $problems
}

if [ $check -eq 1 ]; then
    status=0
    check_sums "$conformance" || status=1
    check_sums "$definitions" || status=1
    if [ $status -eq 0 ]; then echo "The copies under fbl/testdata are as recorded."; fi
    exit $status
fi

# The bytes of one blob, never converted: git cat-file reads the object as stored.
copy_blob() { # <repo> <commit> <path in repo> <target file>
    mkdir -p "$(dirname "$4")"
    git -C "$1" cat-file blob "$2:$3" > "$4"
}

adp_commit="$(git -C "$adp" rev-parse --verify "$adp_ref^{commit}")"
standalone_commit="$(git -C "$standalone" rev-parse --verify "$standalone_ref^{commit}")"

# 1. The corpus: everything under specifications/fbl/ but its prose and drafts.
rm -rf "$conformance"
mkdir -p "$conformance"
git -C "$adp" ls-tree -r --name-only "$adp_commit" specifications/fbl/ \
    | grep -v -E '^specifications/fbl/(FBL-specification\.md|SPEC\.md)$' \
    | grep -v -E '\.draft$' \
    | while IFS= read -r path; do
        copy_blob "$adp" "$adp_commit" "$path" "$conformance/${path#specifications/fbl/}"
    done

cat > "$conformance/README.md" <<EOF
# FBL conformance corpus

The example bindings (\`*.fbl\`) and their grammars (\`*.lark\`), the round-trip fixtures (\`fixtures/\`), the refused bindings (\`refused/\`), the example registrations (\`registrations/\`), the linked documents (\`links-example/\`) and the JSON Schema of FBL, the Format Binding Language, as \`specifications/fbl/\` holds them.

| | |
| --- | --- |
| Source | [\`specifications/fbl/\`](https://github.com/etalii-adp/etalii.adp/tree/$adp_commit/specifications/fbl) in \`etalii-adp/etalii.adp\` |
| Commit | \`$adp_commit\` |
| Licence | [Apache License 2.0](https://github.com/etalii-adp/etalii.adp/blob/$adp_commit/LICENSE) (\`Apache-2.0\`), Copyright © Peter Vrenken 2026 |

These files are never edited here. Every one is byte for byte the blob of that commit: fixtures state byte offsets, so \`.gitattributes\` keeps \`fbl/testdata/**\` from line-ending conversion, and \`CorpusUnchangedTest\` compares each file with its line in \`SHA256SUMS\`.

A newer FBL is taken up by copying again, which replaces this folder and \`../definitions/\` as a whole:

\`\`\`sh
scripts/sync-fbl-corpus.sh --adp-ref <commit> --standalone-ref <commit>
\`\`\`

On Windows: \`.\\scripts\\sync-fbl-corpus.ps1 -AdpRef <commit> -StandaloneRef <commit>\`. Both read git objects, so nothing is converted. Tests that the newer corpus brings and the library does not pass yet are listed in \`../pending.json\` (etalii.adp spec 108).

The library reads every construct of FBL 0.28 in all seven families (\`yaml\`, \`json\`, \`xml\`, \`lines\`, \`blocks\`, \`bullets\` and \`grammar\`), so \`../pending.json\` lists only what has been raised in etalii.adp as a defect of the corpus.
EOF
write_sums "$conformance"
# The library reports what a binding of a newer FBL writes beyond this schema (FBL 2.7), so it carries the schema too.
mkdir -p "$here/fbl/src/main/resources/etalii/adp/fbl/document"
cp "$conformance/fbl.schema.json" "$here/fbl/src/main/resources/etalii/adp/fbl/document/fbl.schema.json"

# 2. The bindings the definitions name, their grammars, and the examples beside them.
rm -rf "$definitions"
mkdir -p "$definitions"
table="$(mktemp)"
trap 'rm -f "$table"' EXIT

standalone_prefix="https://raw.githubusercontent.com/etalii-adp/etalii.adp.ide.standalone/develop/"

git -C "$adp" ls-tree -r --name-only "$adp_commit" definitions/ | { grep -E '\.(dis|des)$' || true; } | while IFS= read -r def; do
    git -C "$adp" cat-file blob "$adp_commit:$def" | { grep -oE '"[^" ]*\.fbl#[^" ]*"' || true; } | tr -d '"' | sort -u | while IFS= read -r ref; do
        file="${ref%%#*}"
        fragment="${ref#*#}"
        if [[ "$file" == "$standalone_prefix"* ]]; then
            echo "etalii.adp.ide.standalone	${file#"$standalone_prefix"}	$fragment	$def"
        elif git -C "$adp" cat-file -e "$adp_commit:$(dirname "$def")/$file" 2>/dev/null; then
            echo "etalii.adp	$(dirname "$def")/$file	$fragment	$def"
        else
            module="$(basename "$def")"
            module="${module%.*}"
            found="$(git -C "$standalone" ls-tree -r --name-only "$standalone_commit" "src/diagrams/$module/" | grep -E "/$file\$" | head -1 || true)"
            if [ -z "$found" ]; then
                echo "No binding $file for $def" >&2
                exit 1
            fi
            echo "etalii.adp.ide.standalone	$found	$fragment	$def"
        fi
    done
done | sort -u > "$table"

copy_from() { # <repo name> <path>
    case "$1" in
        etalii.adp) copy_blob "$adp" "$adp_commit" "$2" "$definitions/etalii.adp/$2" ;;
        *) copy_blob "$standalone" "$standalone_commit" "$2" "$definitions/etalii.adp.ide.standalone/$2" ;;
    esac
}

repo_path() { case "$1" in etalii.adp) echo "$adp" ;; *) echo "$standalone" ;; esac; }
repo_commit() { case "$1" in etalii.adp) echo "$adp_commit" ;; *) echo "$standalone_commit" ;; esac; }

cut -f1,2 "$table" | sort -u | while IFS=$'\t' read -r repo path; do
    copy_from "$repo" "$path"
    dir="$(dirname "$path")"
    # The grammars a binding names lie beside it.
    git -C "$(repo_path "$repo")" cat-file blob "$(repo_commit "$repo"):$path" | { grep -oE '"[^"/]*\.lark"' || true; } | tr -d '"' | sort -u | while IFS= read -r lark; do
        copy_from "$repo" "$dir/$lark"
    done
    # The examples: a standalone module's examples/, or the definitions' own examples/.
    case "$repo" in
        etalii.adp) examples="$(dirname "$path")/examples/" ;;
        *) examples="$(echo "$path" | sed -E 's#^(src/diagrams/[^/]+)/.*#\1/examples/#')" ;;
    esac
    git -C "$(repo_path "$repo")" ls-tree -r --name-only "$(repo_commit "$repo")" "$examples" | while IFS= read -r example; do
        copy_from "$repo" "$example"
    done
done

# 3. The inputs of fixtures that leave the corpus, such as an example a definition's folder holds, and the whole
#    vendored folder one lies in, so that its licence comes with it.
find "$conformance/fixtures" -name fixture.json | sort | while IFS= read -r fixture; do
    { grep -oE '"input"[[:space:]]*:[[:space:]]*"[^"]*"' "$fixture" || true; } | sed -E 's/.*"([^"]*)"$/\1/' | while IFS= read -r input; do
        folder="$(dirname "${fixture#"$conformance/"}")"
        path="$(realpath -m --relative-to=/ "/specifications/fbl/$folder/$input")"
        case "$path" in
            specifications/fbl/*) ;;
            */vendored/*)
                vendored="$(echo "$path" | sed -E 's#^(.*/vendored/[^/]+)/.*#\1/#')"
                git -C "$adp" ls-tree -r --name-only "$adp_commit" "$vendored" | while IFS= read -r file; do
                    copy_from etalii.adp "$file"
                done ;;
            *) copy_from etalii.adp "$path" ;;
        esac
    done
done

{
    cat <<EOF
# The bindings of ADP's tool definitions

Every binding a tool definition under etalii.adp's \`definitions/\` names, with the grammars beside it and the example documents of its module or definitions folder, copied so that the library is tried on the bindings tool engineers use (etalii.adp spec 108, FR-013 and FR-014). Paths are kept under the name of the repository each file comes from.

| | |
| --- | --- |
| etalii.adp | [\`definitions/\`](https://github.com/etalii-adp/etalii.adp/tree/$adp_commit/definitions), commit \`$adp_commit\` |
| etalii.adp.ide.standalone | [\`src/diagrams/\`](https://github.com/etalii-adp/etalii.adp.ide.standalone/tree/$standalone_commit/src/diagrams), commit \`$standalone_commit\` |
| Licence | Apache License 2.0 (\`Apache-2.0\`), Copyright © Peter Vrenken 2026. Third-party example data keeps the licence file vendored beside it in its source. |

These files are never edited here; \`CorpusUnchangedTest\` compares each with its line in \`SHA256SUMS\`, and \`scripts/sync-fbl-corpus.sh\` copies them again with the corpus.

## Bindings

| Repository | Binding | Fragment | Named by |
| --- | --- | --- | --- |
EOF
    sort "$table" | while IFS=$'\t' read -r repo path fragment def; do
        echo "| $repo | \`$path\` | \`$fragment\` | \`$def\` |"
    done
} > "$definitions/README.md"
write_sums "$definitions"

echo "Copied etalii.adp $adp_commit and etalii.adp.ide.standalone $standalone_commit into fbl/testdata/conformance and fbl/testdata/definitions."
