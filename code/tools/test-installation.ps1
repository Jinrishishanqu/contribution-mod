$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'install-artifacts.ps1')
$root = Join-Path (Split-Path -Parent $PSScriptRoot) ('build\install-test-' + [Guid]::NewGuid().ToString('N'))
[IO.Directory]::CreateDirectory($root) | Out-Null
$artifact = Join-Path $root 'artifact'
[IO.File]::WriteAllText($artifact, 'release')
$digest = (Get-FileHash -LiteralPath $artifact -Algorithm SHA256).Hash
$targets = foreach ($name in 'client','server','pack') {
    $path = Join-Path $root $name
    [IO.Directory]::CreateDirectory($path) | Out-Null
    [IO.File]::WriteAllText((Join-Path $path 'mod-old.jar'), 'legacy')
    [IO.File]::WriteAllText((Join-Path $path 'mod-current.jar.new'), 'user')
    if ($name -ne 'server') { [IO.File]::WriteAllText((Join-Path $path 'mod-current.jar'), 'previous') }
    @{ Name = $name; Path = $path; Source = $artifact; FileName = 'mod-current.jar'; Hash = $digest; Pattern = 'mod-*.jar' }
}

function Assert-InstallFixture([bool]$Published) {
    foreach ($target in $targets) {
        $files = @(Get-ChildItem -LiteralPath $target.Path -File)
        if ($files.Count -ne $(if ($Published -or $target.Name -eq 'server') { 2 } else { 3 })) { throw 'Staging residue or lost file' }
        $prior = Join-Path $target.Path 'mod-old.jar'
        $current = Join-Path $target.Path 'mod-current.jar'
        if ([IO.File]::ReadAllText("$current.new") -ne 'user') { throw 'Unrelated staging file overwritten' }
        if ($Published) {
            if ([IO.File]::Exists($prior) -or [IO.File]::ReadAllText($current) -ne 'release') { throw 'Missing publication' }
        } else {
            if ([IO.File]::ReadAllText($prior) -ne 'legacy') { throw 'Lost old build' }
            if ($target.Name -ne 'server' -and [IO.File]::ReadAllText($current) -ne 'previous') { throw 'Incomplete rollback' }
        }
    }
}
function Test-ExpectedInstallFailure([string]$Folder, [string]$Message) {
    try { Install-ContributionArtifacts -Targets $targets -BackupRoot (Join-Path $root $Folder) }
    catch {
        if ($_.Exception.Message -notlike "*$Message*") { throw }
        Assert-InstallFixture $false
        return
    }
    throw "Expected failure: $Folder"
}
$locked = [IO.File]::Open((Join-Path $root 'pack\mod-old.jar'), 'Open', 'Read', 'Read')
try { Test-ExpectedInstallFailure 'locked' 'in use' } finally { $locked.Dispose() }
$targets[2].Hash = 'wrong'
Test-ExpectedInstallFailure 'stage' 'checksum mismatch'
$targets[2].Hash = $digest
# Simulate a publish failure after one replace and one new installation.
$targets[2].FileName = 'mod-blocked.jar'
[IO.Directory]::CreateDirectory((Join-Path $root 'pack\mod-blocked.jar')) | Out-Null
Test-ExpectedInstallFailure 'rollback' 'prior files restored'
$targets[2].FileName = 'mod-current.jar'
Install-ContributionArtifacts -Targets $targets -BackupRoot (Join-Path $root 'success')
Assert-InstallFixture $true
if ([IO.File]::ReadAllText((Join-Path $root 'success\client\mod-current.jar')) -ne 'previous') { throw 'Missing backup' }
Install-ContributionArtifacts -Targets $targets -BackupRoot (Join-Path $root 'repeat')
if ([IO.Directory]::Exists((Join-Path $root 'repeat'))) { throw 'Already installed files were replaced' }
Assert-InstallFixture $true
Write-Host 'INSTALLATION_PASS lock, staging, rollback, backup and idempotency'
