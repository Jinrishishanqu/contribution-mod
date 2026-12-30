# Validate the entire batch, stage in the destination directories, then publish.
# No wildcard is used to write, replace or move files.
function Install-ContributionArtifacts {
    param(
        [Parameter(Mandatory)] [array] $Targets,
        [Parameter(Mandatory)] [string] $BackupRoot
    )
    $ErrorActionPreference = 'Stop'
    $plan = [Collections.Generic.List[object]]::new()
    $undo = [Collections.Generic.Stack[object]]::new()
    $token = [Guid]::NewGuid().ToString('N')
    $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)

    foreach ($target in $Targets) {
        if (-not (Test-Path -LiteralPath $target.Path -PathType Container)) { throw "Missing directory: $($target.Path)" }
        $folder = (Resolve-Path -LiteralPath $target.Path).Path
        if ($folder.TrimEnd('\') -ne $target.Path.TrimEnd('\') -or
            $target.FileName -ne [IO.Path]::GetFileName($target.FileName) -or
            $target.FileName -notlike $target.Pattern -or $target.Name -notmatch '^[a-zA-Z0-9_-]+$' -or
            -not $seen.Add($folder)) { throw "Unexpected target: $folder" }
        $destination = Join-Path $folder $target.FileName
        $files = @(Get-ChildItem -LiteralPath $folder -File -Filter $target.Pattern)
        $keep = (Test-Path -LiteralPath $destination -PathType Leaf) -and
            ((Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash -eq $target.Hash)
        $older = [Collections.Generic.List[object]]::new()
        foreach ($old in $files) {
            if ($old.DirectoryName.TrimEnd('\') -ne $folder.TrimEnd('\') -or
                $old.Name -notlike $target.Pattern -or ($old.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
                throw "Unexpected old artifact: $($old.FullName)"
            }
            if ($old.FullName -eq $destination -and $keep) { continue }
            try {
                $handle = [IO.File]::Open($old.FullName, 'Open', 'ReadWrite', 'None')
                $handle.Dispose()
            } catch {
                throw "File is in use. Stop Minecraft/server before installing: $($old.FullName)"
            }
            if ($old.FullName -ne $destination) { $older.Add($old) }
        }
        if ($keep -and $older.Count -eq 0) {
            Write-Host "Already current: $destination"
            continue
        }
        $plan.Add(@{
            Target = $target
            Keep = $keep
            Older = $older
            Destination = $destination
            Stage = "$destination.$token.new"
            Staged = $false
            Previous = [IO.File]::Exists($destination)
            Backup = Join-Path $BackupRoot $target.Name
        })
    }
    if ($plan.Count -eq 0) { return }
    if (Test-Path -LiteralPath $BackupRoot) { throw "Backup directory already exists: $BackupRoot" }
    try {
        foreach ($item in $plan) {
            [IO.Directory]::CreateDirectory($item.Backup) | Out-Null
            if ($item.Keep) { continue }
            [IO.File]::Copy($item.Target.Source, $item.Stage, $false)
            $item.Staged = $true
            if ((Get-FileHash -LiteralPath $item.Stage -Algorithm SHA256).Hash -ne $item.Target.Hash) {
                throw "Staged checksum mismatch: $($item.Destination)"
            }
        }
        foreach ($item in $plan) {
            foreach ($old in $item.Older) {
                $backup = Join-Path $item.Backup $old.Name
                [IO.File]::Move($old.FullName, $backup)
                $undo.Push(@{ File = $old.FullName; Backup = $backup })
            }
            if ($item.Keep) { continue }
            $backup = Join-Path $item.Backup $item.Target.FileName
            if ($item.Previous) {
                [IO.File]::Replace($item.Stage, $item.Destination, $backup)
            } else {
                [IO.File]::Move($item.Stage, $item.Destination)
            }
            $item.Staged = $false
            $undo.Push(@{ File = $item.Destination; Backup = $backup; Installed = $item.Target.Hash; Previous = $item.Previous })
            if ((Get-FileHash -LiteralPath $item.Destination -Algorithm SHA256).Hash -ne $item.Target.Hash) {
                throw "Installed checksum mismatch: $($item.Destination)"
            }
        }
        Write-Host "Installed and verified all changed artifacts. Backups at $BackupRoot"
    } catch {
        $problem = $_
        $unrestored = [Collections.Generic.List[string]]::new()
        while ($undo.Count) {
            $action = $undo.Pop()
            try {
                if (-not $action.Installed) {
                    [IO.File]::Move($action.Backup, $action.File)
                } else {
                    # Refuse to overwrite an unrelated file changed by another process.
                    if ((Get-FileHash -LiteralPath $action.File -Algorithm SHA256).Hash -ne $action.Installed) {
                        throw "File changed after install: $($action.File)"
                    }
                    $rejected = "$($action.Backup).unpublished"
                    if ($action.Previous) {
                        [IO.File]::Replace($action.Backup, $action.File, $rejected)
                    } else {
                        [IO.File]::Move($action.File, $rejected)
                    }
                }
            } catch {
                $unrestored.Add("$($action.File) ($_)")
            }
        }
        if ($unrestored.Count) {
            throw "$problem. Manual recovery needed at $BackupRoot for $($unrestored -join ', ')"
        }
        throw "Installation canceled and prior files restored. $problem"
    } finally {
        foreach ($item in $plan) {
            if ($item.Staged -and [IO.File]::Exists($item.Stage)) {
                Remove-Item -LiteralPath $item.Stage -ErrorAction Continue
            }
        }
    }
}
