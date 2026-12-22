param(
    [int]$Port = 8765,
    [switch]$NoOpen,
    [string]$PythonPath = ''
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$servePy = Join-Path $root 'serve.py'

function Get-PythonVersion {
    param(
        [string]$Exe,
        [string[]]$Prefix = @()
    )
    if (-not $Exe) { return $null }
    if (-not (Test-Path -LiteralPath $Exe -PathType Leaf)) { return $null }
    try {
        $version = & $Exe @Prefix --version 2>&1 | Out-String
        if ($LASTEXITCODE -ne 0) { return $null }
        if ($version -match 'Python\s+(\d+)\.(\d+)') {
            $major = [int]$Matches[1]
            $minor = [int]$Matches[2]
            if ($major -eq 3 -and $minor -ge 9) {
                return "$major.$minor"
            }
        }
    } catch {
        return $null
    }
    return $null
}

$candidates = New-Object System.Collections.ArrayList

function Add-Candidate {
    param(
        [string]$Exe,
        [string[]]$Prefix = @()
    )
    if (-not $Exe) { return }
    foreach ($existing in $candidates) {
        if ($existing.Exe -ieq $Exe -and (($existing.Prefix -join ' ') -eq ($Prefix -join ' '))) {
            return
        }
    }
    [void]$candidates.Add([pscustomobject]@{ Exe = $Exe; Prefix = $Prefix })
}

if ($PythonPath) {
    Add-Candidate -Exe $PythonPath
} else {
    if ($env:DEMO_PYTHON) { Add-Candidate -Exe $env:DEMO_PYTHON }
    if ($env:DSH_PYTHON) { Add-Candidate -Exe $env:DSH_PYTHON }

    foreach ($name in @('python', 'python3')) {
        $command = Get-Command $name -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($command -and $command.Source) { Add-Candidate -Exe $command.Source }
    }

    $py = Get-Command py -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($py -and $py.Source) {
        foreach ($versionArg in @('-3', '-3.13', '-3.12', '-3.11', '-3.10', '-3.9')) {
            Add-Candidate -Exe $py.Source -Prefix @($versionArg)
        }
    }

    foreach ($relative in @('.venv\Scripts\python.exe', 'venv\Scripts\python.exe')) {
        Add-Candidate -Exe (Join-Path $root $relative)
    }

    $patterns = New-Object System.Collections.ArrayList

    # DeepSeek Harness 自带的运行时（若存在）
    if ($env:DSH_HOME) {
        [void]$patterns.Add((Join-Path $env:DSH_HOME 'dsh-runtimes\*\dependencies\python\python.exe'))
    }

    # 从 IPython / Conda 环境变量推断现有解释器，避免依赖 PATH
    if ($env:IPYTHONDIR) {
        $parent = Split-Path -Parent $env:IPYTHONDIR
        if ($parent) {
            $base = Split-Path -Parent $parent
            if ($base) { [void]$patterns.Add((Join-Path $base 'python.exe')) }
        }
    }
    if ($env:CONDA_PREFIX) {
        [void]$patterns.Add((Join-Path $env:CONDA_PREFIX 'python.exe'))
    }
    if ($env:CONDA_EXE) {
        $condaRoot = Split-Path -Parent $env:CONDA_EXE
        if ($condaRoot) { [void]$patterns.Add((Join-Path $condaRoot 'python.exe')) }
    }

    $bases = @($env:USERPROFILE, $env:LOCALAPPDATA, 'C:\ProgramData', 'C:\', 'D:\', 'E:\') | Where-Object { $_ }
    foreach ($base in $bases) {
        foreach ($leaf in @('anaconda3\python.exe', 'miniconda3\python.exe', 'miniforge3\python.exe', 'mambaforge\python.exe')) {
            [void]$patterns.Add((Join-Path $base $leaf))
        }
    }
    if ($env:LOCALAPPDATA) {
        [void]$patterns.Add((Join-Path $env:LOCALAPPDATA 'Programs\Python\Python3*\python.exe'))
    }
    if ($env:ProgramFiles) {
        [void]$patterns.Add((Join-Path $env:ProgramFiles 'Python3*\python.exe'))
    }
    if (${env:ProgramFiles(x86)}) {
        [void]$patterns.Add((Join-Path ${env:ProgramFiles(x86)} 'Python3*\python.exe'))
    }
    foreach ($drive in @('C:', 'D:', 'E:')) {
        [void]$patterns.Add("$drive\Python3*\python.exe")
    }

    foreach ($pattern in $patterns) {
        try {
            Get-ChildItem -Path $pattern -File -ErrorAction SilentlyContinue | Sort-Object FullName | ForEach-Object {
                Add-Candidate -Exe $_.FullName
            }
        } catch {
            # 单个探测路径不可读不影响其他候选
        }
    }
}

$selected = $null
$selectedVersion = $null
foreach ($candidate in $candidates) {
    $version = Get-PythonVersion -Exe $candidate.Exe -Prefix $candidate.Prefix
    if ($version) {
        $selected = $candidate
        $selectedVersion = $version
        break
    }
}

if (-not $selected) {
    Write-Host '未找到可用的 Python 3（3.9+）。' -ForegroundColor Yellow
    Write-Host '已尝试 PATH、Conda/Anaconda、虚拟环境与常见安装目录。'
    Write-Host '请安装 Python 3.9+ 后重试；或手动指定解释器：'
    Write-Host '  .\start-demo.ps1 -PythonPath C:\Path\to\python.exe'
    Write-Host '只想离线体验可双击 offline.html（旧版小服练习场）。'
    exit 1
}

Write-Host "使用 Python $selectedVersion：$($selected.Exe)" -ForegroundColor DarkGray

$arguments = @()
$arguments += $selected.Prefix
$arguments += @($servePy, '--port', "$Port")
if ($NoOpen) {
    $arguments += '--no-open'
}

& $selected.Exe @arguments
exit $LASTEXITCODE
