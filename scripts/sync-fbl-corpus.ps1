<#
.SYNOPSIS
Copies FBL's conformance corpus and the bindings today's tool definitions name into fbl/testdata/.

.DESCRIPTION
The PowerShell form of scripts/sync-fbl-corpus.sh (etalii.adp spec 108, contracts/corpus-copy.md), for
Windows PowerShell 5 and PowerShell 7. Both copy byte for byte from git objects and write SHA256SUMS and
README.md beside the copies; with -Check, nothing is copied, no other repository is read, and the exit code
is not 0 when a file differs from its SHA256SUMS line, is missing, or is not listed.

.EXAMPLE
.\scripts\sync-fbl-corpus.ps1 -Check
.\scripts\sync-fbl-corpus.ps1 -AdpRef origin/develop -StandaloneRef origin/develop
#>
param(
    [string]$Adp,
    [string]$AdpRef = 'origin/develop',
    [string]$Standalone,
    [string]$StandaloneRef = 'origin/develop',
    [switch]$Check
)

$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $PSScriptRoot
if (-not $Adp) { $Adp = Join-Path (Split-Path -Parent $here) 'etalii.adp' }
if (-not $Standalone) { $Standalone = Join-Path (Split-Path -Parent $here) 'etalii.adp.ide.standalone' }
$conformance = Join-Path $here 'fbl/testdata/conformance'
$definitions = Join-Path $here 'fbl/testdata/definitions'
$utf8 = New-Object System.Text.UTF8Encoding($false)

function Get-ListedFiles([string]$folder) {
    $root = (Resolve-Path $folder).Path
    # Ordinal order, as LC_ALL=C sort writes it, so both scripts write the same file.
    $files = @(Get-ChildItem -Path $root -Recurse -File | Where-Object { $_.Name -ne 'SHA256SUMS' } |
        ForEach-Object { $_.FullName.Substring($root.Length + 1).Replace('\', '/') })
    [Array]::Sort($files, [System.StringComparer]::Ordinal)
    return $files
}

function Write-Sums([string]$folder) {
    $lines = foreach ($file in (Get-ListedFiles $folder)) {
        $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath (Join-Path $folder $file)).Hash.ToLowerInvariant()
        "$hash  $file"
    }
    [System.IO.File]::WriteAllText((Join-Path $folder 'SHA256SUMS'), (($lines -join "`n") + "`n"), $utf8)
}

function Test-Sums([string]$folder) {
    $sums = Join-Path $folder 'SHA256SUMS'
    if (-not (Test-Path $sums)) { Write-Host "${folder}: no SHA256SUMS"; return $false }
    $listed = @{}
    foreach ($line in [System.IO.File]::ReadAllLines($sums)) {
        if ($line.Length -gt 66) { $listed[$line.Substring(66)] = $line.Substring(0, 64) }
    }
    $ok = $true
    foreach ($file in (Get-ListedFiles $folder)) {
        if (-not $listed.ContainsKey($file)) { Write-Host "not listed: $file"; $ok = $false; continue }
        $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath (Join-Path $folder $file)).Hash.ToLowerInvariant()
        if ($hash -ne $listed[$file]) { Write-Host "differs: $file"; $ok = $false }
        $listed.Remove($file)
    }
    foreach ($file in $listed.Keys) { Write-Host "listed and missing: $file"; $ok = $false }
    return $ok
}

if ($Check) {
    $a = Test-Sums $conformance
    $b = Test-Sums $definitions
    if ($a -and $b) { Write-Host 'The copies under fbl/testdata are as recorded.'; exit 0 }
    exit 1
}

function Invoke-Git([string]$repo, [string[]]$arguments) {
    $output = & git -C $repo @arguments
    if ($LASTEXITCODE -ne 0) { throw "git $($arguments -join ' ') failed in $repo" }
    return $output
}

# The bytes of one blob, never converted: read from git's standard output as a stream, not as text.
function Copy-Blob([string]$repo, [string]$commit, [string]$path, [string]$target) {
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
    $info = New-Object System.Diagnostics.ProcessStartInfo
    $info.FileName = 'git'
    $info.Arguments = "-C `"$repo`" cat-file blob `"${commit}:$path`""
    $info.RedirectStandardOutput = $true
    $info.UseShellExecute = $false
    $process = [System.Diagnostics.Process]::Start($info)
    $stream = [System.IO.File]::Create($target)
    try { $process.StandardOutput.BaseStream.CopyTo($stream) } finally { $stream.Dispose() }
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) { throw "git cat-file blob ${commit}:$path failed in $repo" }
}

function Get-BlobText([string]$repo, [string]$commit, [string]$path) {
    return (Invoke-Git $repo @('cat-file', 'blob', "${commit}:$path")) -join "`n"
}

$adpCommit = (Invoke-Git $Adp @('rev-parse', '--verify', "$AdpRef^{commit}")).Trim()
$standaloneCommit = (Invoke-Git $Standalone @('rev-parse', '--verify', "$StandaloneRef^{commit}")).Trim()

# 1. The corpus: everything under specifications/fbl/ but its prose and drafts.
if (Test-Path $conformance) { Remove-Item -Recurse -Force $conformance }
New-Item -ItemType Directory -Force -Path $conformance | Out-Null
foreach ($path in (Invoke-Git $Adp @('ls-tree', '-r', '--name-only', $adpCommit, 'specifications/fbl/'))) {
    if ($path -match '^specifications/fbl/(FBL-specification\.md|SPEC\.md)$' -or $path -match '\.draft$') { continue }
    Copy-Blob $Adp $adpCommit $path (Join-Path $conformance $path.Substring('specifications/fbl/'.Length))
}

$readme = @"
# FBL conformance corpus

The example bindings (``*.fbl``) and their grammars (``*.lark``), the round-trip fixtures (``fixtures/``), the refused bindings (``refused/``), the example registrations (``registrations/``), the linked documents (``links-example/``) and the JSON Schema of FBL, the Format Binding Language, as ``specifications/fbl/`` holds them.

| | |
| --- | --- |
| Source | [``specifications/fbl/``](https://github.com/etalii-adp/etalii.adp/tree/$adpCommit/specifications/fbl) in ``etalii-adp/etalii.adp`` |
| Commit | ``$adpCommit`` |
| Licence | [Apache License 2.0](https://github.com/etalii-adp/etalii.adp/blob/$adpCommit/LICENSE) (``Apache-2.0``), Copyright © Peter Vrenken 2026 |

These files are never edited here. Every one is byte for byte the blob of that commit: fixtures state byte offsets, so ``.gitattributes`` keeps ``fbl/testdata/**`` from line-ending conversion, and ``CorpusUnchangedTest`` compares each file with its line in ``SHA256SUMS``.

A newer FBL is taken up by copying again, which replaces this folder and ``../definitions/`` as a whole:

``````sh
scripts/sync-fbl-corpus.sh --adp-ref <commit> --standalone-ref <commit>
``````

On Windows: ``.\scripts\sync-fbl-corpus.ps1 -AdpRef <commit> -StandaloneRef <commit>``. Both read git objects, so nothing is converted. Tests that the newer corpus brings and the library does not pass yet are listed in ``../pending.json`` (etalii.adp spec 108).

The library reads every construct of FBL 0.28 in all seven families (``yaml``, ``json``, ``xml``, ``lines``, ``blocks``, ``bullets`` and ``grammar``), so ``../pending.json`` lists only what has been raised in etalii.adp as a defect of the corpus.

"@
[System.IO.File]::WriteAllText((Join-Path $conformance 'README.md'), $readme.Replace("`r`n", "`n"), $utf8)
Write-Sums $conformance
# The library reports what a binding of a newer FBL writes beyond this schema (FBL 2.7), so it carries the schema too.
$resources = Join-Path $here 'fbl/src/main/resources/etalii/adp/fbl/document'
New-Item -ItemType Directory -Force -Path $resources | Out-Null
Copy-Item -Force (Join-Path $conformance 'fbl.schema.json') (Join-Path $resources 'fbl.schema.json')

# 2. The bindings the definitions name, their grammars, and the examples beside them.
if (Test-Path $definitions) { Remove-Item -Recurse -Force $definitions }
New-Item -ItemType Directory -Force -Path $definitions | Out-Null
$standalonePrefix = 'https://raw.githubusercontent.com/etalii-adp/etalii.adp.ide.standalone/develop/'
$rows = New-Object System.Collections.Generic.List[string]
foreach ($def in (Invoke-Git $Adp @('ls-tree', '-r', '--name-only', $adpCommit, 'definitions/'))) {
    if ($def -notmatch '\.(dis|des)$') { continue }
    $text = Get-BlobText $Adp $adpCommit $def
    $refs = [regex]::Matches($text, '"([^" ]*\.fbl#[^" ]*)"') | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique
    foreach ($ref in $refs) {
        $file = $ref.Substring(0, $ref.IndexOf('#'))
        $fragment = $ref.Substring($ref.IndexOf('#') + 1)
        $defDir = $def.Substring(0, $def.LastIndexOf('/'))
        if ($file.StartsWith($standalonePrefix)) {
            $rows.Add("etalii.adp.ide.standalone`t$($file.Substring($standalonePrefix.Length))`t$fragment`t$def")
        } else {
            & git -C $Adp cat-file -e "${adpCommit}:$defDir/$file" 2>$null
            if ($LASTEXITCODE -eq 0) {
                $rows.Add("etalii.adp`t$defDir/$file`t$fragment`t$def")
            } else {
                $module = [System.IO.Path]::GetFileNameWithoutExtension($def)
                $found = Invoke-Git $Standalone @('ls-tree', '-r', '--name-only', $standaloneCommit, "src/diagrams/$module/") | Where-Object { $_.EndsWith("/$file") } | Select-Object -First 1
                if (-not $found) { throw "No binding $file for $def" }
                $rows.Add("etalii.adp.ide.standalone`t$found`t$fragment`t$def")
            }
        }
    }
}
$table = @($rows | Sort-Object -Unique)
[Array]::Sort($table, [System.StringComparer]::Ordinal)

function Copy-From([string]$repoName, [string]$path) {
    if ($repoName -eq 'etalii.adp') { Copy-Blob $Adp $adpCommit $path (Join-Path $definitions "etalii.adp/$path") }
    else { Copy-Blob $Standalone $standaloneCommit $path (Join-Path $definitions "etalii.adp.ide.standalone/$path") }
}

$bindings = $table | ForEach-Object { $parts = $_.Split("`t"); "$($parts[0])`t$($parts[1])" } | Sort-Object -Unique
foreach ($binding in $bindings) {
    $repoName, $path = $binding.Split("`t")
    $repo = if ($repoName -eq 'etalii.adp') { $Adp } else { $Standalone }
    $commit = if ($repoName -eq 'etalii.adp') { $adpCommit } else { $standaloneCommit }
    Copy-From $repoName $path
    $dir = $path.Substring(0, $path.LastIndexOf('/'))
    $text = Get-BlobText $repo $commit $path
    foreach ($lark in ([regex]::Matches($text, '"([^"/]*\.lark)"') | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)) {
        Copy-From $repoName "$dir/$lark"
    }
    if ($repoName -eq 'etalii.adp') { $examples = "$dir/examples/" }
    else { $examples = ($path -replace '^(src/diagrams/[^/]+)/.*', '$1') + '/examples/' }
    foreach ($example in (Invoke-Git $repo @('ls-tree', '-r', '--name-only', $commit, $examples))) {
        if ($example) { Copy-From $repoName $example }
    }
}

# 3. The inputs of fixtures that leave the corpus, such as an example a definition's folder holds, and the whole
#    vendored folder one lies in, so that its licence comes with it.
foreach ($fixture in (Get-ChildItem -Path (Join-Path $conformance 'fixtures') -Recurse -Filter fixture.json | Sort-Object FullName)) {
    $fixtureInput = (Get-Content -Raw -LiteralPath $fixture.FullName | ConvertFrom-Json).input
    if (-not $fixtureInput) { continue }
    $folder = [System.IO.Path]::GetRelativePath($conformance, $fixture.DirectoryName).Replace('\', '/')
    $segments = New-Object System.Collections.Generic.List[string]
    foreach ($segment in ("specifications/fbl/$folder/$fixtureInput").Split('/')) {
        if ($segment -eq '..') { $segments.RemoveAt($segments.Count - 1) }
        elseif ($segment -ne '.' -and $segment -ne '') { $segments.Add($segment) }
    }
    $path = $segments -join '/'
    if ($path.StartsWith('specifications/fbl/')) { continue }
    if ($path -match '^(.*/vendored/[^/]+)/') {
        foreach ($file in (Invoke-Git $Adp @('ls-tree', '-r', '--name-only', $adpCommit, "$($Matches[1])/"))) {
            if ($file) { Copy-From 'etalii.adp' $file }
        }
    }
    else { Copy-From 'etalii.adp' $path }
}

$lines = New-Object System.Collections.Generic.List[string]
$lines.Add('# The bindings of ADP''s tool definitions')
$lines.Add('')
$lines.Add('Every binding a tool definition under etalii.adp''s `definitions/` names, with the grammars beside it and the example documents of its module or definitions folder, copied so that the library is tried on the bindings tool engineers use (etalii.adp spec 108, FR-013 and FR-014). Paths are kept under the name of the repository each file comes from.')
$lines.Add('')
$lines.Add('| | |')
$lines.Add('| --- | --- |')
$lines.Add("| etalii.adp | [``definitions/``](https://github.com/etalii-adp/etalii.adp/tree/$adpCommit/definitions), commit ``$adpCommit`` |")
$lines.Add("| etalii.adp.ide.standalone | [``src/diagrams/``](https://github.com/etalii-adp/etalii.adp.ide.standalone/tree/$standaloneCommit/src/diagrams), commit ``$standaloneCommit`` |")
$lines.Add('| Licence | Apache License 2.0 (`Apache-2.0`), Copyright © Peter Vrenken 2026. Third-party example data keeps the licence file vendored beside it in its source. |')
$lines.Add('')
$lines.Add('These files are never edited here; `CorpusUnchangedTest` compares each with its line in `SHA256SUMS`, and `scripts/sync-fbl-corpus.sh` copies them again with the corpus.')
$lines.Add('')
$lines.Add('## Bindings')
$lines.Add('')
$lines.Add('| Repository | Binding | Fragment | Named by |')
$lines.Add('| --- | --- | --- | --- |')
foreach ($row in $table) {
    $repoName, $path, $fragment, $def = $row.Split("`t")
    $lines.Add("| $repoName | ``$path`` | ``$fragment`` | ``$def`` |")
}
[System.IO.File]::WriteAllText((Join-Path $definitions 'README.md'), (($lines -join "`n") + "`n"), $utf8)
Write-Sums $definitions

Write-Host "Copied etalii.adp $adpCommit and etalii.adp.ide.standalone $standaloneCommit into fbl/testdata/conformance and fbl/testdata/definitions."
