$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$workspaceRoot = Split-Path -Parent $projectRoot
$versionLine = Get-Content -LiteralPath (Join-Path $projectRoot 'gradle.properties') |
    Where-Object { $_ -match '^mod_version=([0-9]+\.[0-9]+\.[0-9]+)$' } | Select-Object -First 1
if (-not $versionLine) { throw 'Missing or invalid mod_version' }
$modVersion = $versionLine.Split('=')[1]
$artifactName = "CSU-YSU-contribution-system-$modVersion.jar"
$artifact = Join-Path $projectRoot "build\libs\$artifactName"
if (-not (Test-Path -LiteralPath $artifact -PathType Leaf)) { throw "Built JAR is missing: $artifact" }
$packName = "CSU-YSU-items-$modVersion-resource-pack.zip"
$packArtifact = Join-Path $projectRoot "build\libs\$packName"
if (-not (Test-Path -LiteralPath $packArtifact -PathType Leaf)) { throw "Built resource pack is missing: $packArtifact" }
$release = Get-Content -LiteralPath (Join-Path $projectRoot "build\libs\CSU-YSU-contribution-system-$modVersion-release.json") -Raw -Encoding UTF8 | ConvertFrom-Json
if ($release.version -ne $modVersion) { throw "Unexpected manifest version" }
foreach ($file in @($artifact,$packArtifact)) {
    $name = Split-Path $file -Leaf
    if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $release.sha256.$name) {
        throw "File does not match release manifest: $name"
    }
}
Write-Host "Validated build $($release.build) / V$($release.migration)"
$targets = @(
    @{ Name = 'client'; Path = 'F:\我的世界\PCL2\.minecraft\versions\26.3-Fabric 0.19.5\mods'; Source = $artifact; FileName = $artifactName; Pattern = 'CSU-YSU-contribution-system-*.jar' },
    @{ Name = 'server'; Path = 'F:\server\server263\mods'; Source = $artifact; FileName = $artifactName; Pattern = 'CSU-YSU-contribution-system-*.jar' },
    @{ Name = 'resourcepacks'; Path = 'F:\我的世界\PCL2\.minecraft\versions\26.3-Fabric 0.19.5\resourcepacks'; Source = $packArtifact; FileName = $packName; Pattern = 'CSU-YSU-items-*.zip' }
)

foreach ($target in $targets) {
    $target.Hash = $release.sha256.($target.FileName)
}
. (Join-Path $projectRoot 'tools\install-artifacts.ps1')
$backupRoot = Join-Path $workspaceRoot ("mod-backups\" + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
Install-ContributionArtifacts -Targets $targets -BackupRoot $backupRoot
Write-Host "Installation verified. Restart Minecraft/server to load modified files."
