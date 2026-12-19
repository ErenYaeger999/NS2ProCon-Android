# Refresh this asset after a Cargo.lock change, using only locked local sources.
$ErrorActionPreference = 'Stop'
$manifest = Join-Path $PSScriptRoot 'bridge/Cargo.toml'
$metadata = & cargo metadata --manifest-path $manifest --locked --offline --filter-platform aarch64-linux-android --format-version 1
if ($LASTEXITCODE) { throw 'Run cargo fetch --locked for native/bridge first.' }
$packages = ($metadata | ConvertFrom-Json).packages
$sections = @('NS2ProCon Android | Rust components and build dependencies')
foreach ($package in $packages | Sort-Object name,version) {
    if ($package.name -eq 'ns2-android') { continue }
    $dir = Split-Path $package.manifest_path
    $sections += "=== $($package.name) $($package.version) ==="
    if ($package.name -eq 'cesu8') {
        $sections += 'Copyright 2012-2014 The Rust Project Developers and Eric Kidd.'
        $sections += Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $dir 'COPYRIGHT-RUST.txt')
    } else {
        if ($package.name -eq 'jni-sys-macros') {
            $dir = Split-Path ($packages | Where-Object { $_.name -eq 'jni-sys' -and $_.version -eq $package.version }).manifest_path
        }
        $file = if (Test-Path -LiteralPath (Join-Path $dir 'LICENSE-MIT')) { 'LICENSE-MIT' } else { 'LICENSE' }
        $sections += Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $dir $file)
        if ($package.license -like '*Unicode-3.0*') {
            $sections += Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $dir 'LICENSE-UNICODE')
        }
    }
}
$output = Join-Path $PSScriptRoot '../app/src/main/assets/Rust-NOTICES.txt'
$content = (($sections | ForEach-Object { $_.TrimEnd() }) -join ([Environment]::NewLine * 2))
[IO.File]::WriteAllText($output, $content + [Environment]::NewLine, [Text.UTF8Encoding]::new($false))
