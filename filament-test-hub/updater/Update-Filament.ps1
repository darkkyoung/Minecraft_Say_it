# Updates only the isolated FILAMENT Fabric 26.4 mods directory.
param([switch]$SelfTest,[string]$PackDirectory)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$Repo = 'darkkyoung/Minecraft_Say_it'
$Prefix = 'filament-hub-26.4-'
$Names = 'bountyhunter','beddefense','sayit','filamenthub','fabric-api'
$JarRule = '^(bountyhunter|beddefense|sayit|filamenthub|fabric-api)-[0-9][0-9A-Za-z.+-]*\.jar$'
function Hash($p) { (Get-FileHash -LiteralPath $p -Algorithm SHA256).Hash.ToLowerInvariant() }
function Assert-Plain($p) {
    if (Test-Path -LiteralPath $p) {
        if ((Get-Item -LiteralPath $p -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Unsafe link: $p" }
    }
}
function Check-File($path,$sha,$size) {
    if ($sha -cnotmatch '^[0-9a-f]{64}$' -or [long]$size -le 0 -or (Get-Item -LiteralPath $path).Length -ne [long]$size -or (Hash $path) -cne $sha) {
        throw "Integrity verification failed: $path"
    }
}
function Get-Manifest($m) {
    if ($m.schema -ne 1 -or $m.minecraft -cne '26.4' -or $m.fingerprint -cnotmatch '^[0-9a-f]{64}$' -or
        $m.tag -cne ($Prefix + $m.fingerprint) -or [long]$m.runId -le 0 -or @($m.files).Count -ne 5 -or
        $m.archive.name -cne 'filament-test-26.4.zip' -or $m.archive.sha256 -cnotmatch '^[0-9a-f]{64}$' -or
        [long]$m.archive.size -le 0 -or [long]$m.archive.size -gt 1073741824) { throw 'Invalid pack manifest' }
    $seen = @{}
    foreach ($f in $m.files) {
        if ($f.name -cnotmatch $JarRule -or $f.sha256 -cnotmatch '^[0-9a-f]{64}$' -or [long]$f.size -le 0 -or [long]$f.size -gt 536870912) { throw 'Invalid mod file' }
        $null = $f.name -cmatch $JarRule
        $id = $Matches[1]
        if ($seen.ContainsKey($id)) { throw 'Duplicate mod' }
        $seen[$id] = $true
    }
    foreach ($id in $Names) { if (!$seen.ContainsKey($id)) { throw "Missing mod: $id" } }
    return $m
}
function Assert-Profile($root) {
    # Do not follow a junction/symlink or touch a populated non-FILAMENT mods directory.
    Assert-Plain (Split-Path -Parent $root)
    Assert-Plain $root
    $mods = Join-Path $root 'mods'
    Assert-Plain $mods
    if (Test-Path -LiteralPath $mods) {
        $items = @(Get-ChildItem -LiteralPath $mods -Force)
        $seen = @{}
        foreach ($item in $items) {
            if ($item.PSIsContainer -or $item.Name -cnotmatch $JarRule) { throw "Unrelated file in test mods: $($item.Name)" }
            Assert-Plain $item.FullName
            $null = $item.Name -cmatch $JarRule
            $id = $Matches[1]
            if ($seen.ContainsKey($id)) { throw "Duplicate mod: $id" }
            $seen[$id] = $true
            if ($id -in @('bountyhunter','beddefense','sayit') -and $item.Name -cnotmatch '-hub\.1\+26\.4\.jar$') { throw 'Standalone mod detected. Refusing to replace it.' }
        }
        if ($items.Count -ne 0 -and $seen.Count -ne 5) { throw 'Existing directory is not a complete FILAMENT pack. Back it up manually first.' }
    }
}
function Test-Installed($root,$m) {
    $mods=Join-Path $root 'mods'
    if (!(Test-Path -LiteralPath $mods)) { return $false }
    if (@(Get-ChildItem -LiteralPath $mods -Force).Count -ne 5) { return $false }
    foreach ($f in $m.files) {
        $p=Join-Path $mods $f.name
        if (!(Test-Path -LiteralPath $p -PathType Leaf)) { return $false }
        try { Check-File $p $f.sha256 $f.size } catch { return $false }
    }
    return $true
}
function Install-Pack($root,$archive,$m,[switch]$SimulateSwapFailure) {
    $null=Get-Manifest $m
    Check-File $archive $m.archive.sha256 $m.archive.size
    Assert-Profile $root
    if (Test-Installed $root $m) { return 'already current' }
    New-Item -ItemType Directory -Path $root -Force | Out-Null
    $mods=Join-Path $root 'mods'
    $nonce=[Guid]::NewGuid().ToString('N')
    $stage=Join-Path $root ('.filament-stage-'+$nonce)
    $backup=Join-Path $root ('.filament-backup-'+$nonce)
    New-Item -ItemType Directory -Path $stage | Out-Null
    $swapped=$false
    try {
        $zip=[IO.Compression.ZipFile]::OpenRead($archive)
        try {
            $actual=@{}
            $allowed=@{}
            foreach ($f in $m.files) { $allowed['mods/'+$f.name]=$f }
            foreach ($e in $zip.Entries) {
                if ($e.FullName -ceq 'README.md' -or $e.FullName -ceq 'SHA256SUMS.txt') { continue }
                if (!$allowed.ContainsKey($e.FullName) -or $actual.ContainsKey($e.FullName)) { throw "Unexpected archive entry: $($e.FullName)" }
                $f=$allowed[$e.FullName]
                if ($e.FullName -cne ('mods/'+$f.name) -or $e.Length -ne [long]$f.size) { throw 'Archive entry mismatch' }
                $p=Join-Path $stage $f.name
                [IO.Compression.ZipFileExtensions]::ExtractToFile($e,$p)
                Check-File $p $f.sha256 $f.size
                $actual[$e.FullName]=$true
            }
            if ($actual.Count -ne 5) { throw 'Missing archive entries' }
        } finally { $zip.Dispose() }
        # Recheck profile and require Minecraft closed immediately before switching.
        Assert-Profile $root
        if (!$SelfTest -and @(Get-Process -Name java,javaw -ErrorAction SilentlyContinue).Count -gt 0) { throw 'Close Minecraft and other Java processes before updating.' }
        if (Test-Path -LiteralPath $mods) { Move-Item -LiteralPath $mods -Destination $backup }
        try {
            if ($SimulateSwapFailure) { throw 'Simulated failure' }
            Move-Item -LiteralPath $stage -Destination $mods
            $swapped=$true
        } catch {
            if ((Test-Path -LiteralPath $backup) -and !(Test-Path -LiteralPath $mods)) { Move-Item -LiteralPath $backup -Destination $mods }
            throw
        }
    } finally {
        if (Test-Path -LiteralPath $stage) { Remove-Item -LiteralPath $stage -Recurse -Force }
    }
    if (!$swapped) { throw 'Update not committed' }
    if (Test-Path -LiteralPath $backup) { Write-Host "Previous pack retained: $backup" }
    return 'updated'
}
function Start-OfficialLauncher {
    try {
        foreach ($base in @(${env:ProgramFiles(x86)},$env:ProgramFiles,$env:LOCALAPPDATA)) {
            if (!$base) { continue }
            $exe=Join-Path $base 'Minecraft Launcher/MinecraftLauncher.exe'
            if (Test-Path -LiteralPath $exe -PathType Leaf) { Start-Process -FilePath $exe; return }
        }
        $shell=New-Object -ComObject Shell.Application
        foreach ($item in $shell.NameSpace('shell:AppsFolder').Items()) {
            if ($item.Path -like 'Microsoft.4297127D64EC6_8wekyb3d8bbwe!*') {
                Start-Process -FilePath explorer.exe -ArgumentList ('shell:AppsFolder\'+$item.Path)
                return
            }
        }
    } catch { Write-Host "Launcher discovery: $($_.Exception.Message)" }
    Write-Host 'Open the official Minecraft Launcher manually and select FILAMENT Fabric 26.4.'
}
function Run-Tests {
    $temp=Join-Path ([IO.Path]::GetTempPath()) ('filament-test-'+[Guid]::NewGuid())
    New-Item -ItemType Directory -Path $temp | Out-Null
    try {
        $root=Join-Path $temp 'profile'
        $source=Join-Path $temp 'source'
        New-Item -ItemType Directory -Path (Join-Path $source 'mods') -Force | Out-Null
        $files=@()
        foreach ($id in $Names) {
            $suffix=if ($id -in @('bountyhunter','beddefense','sayit')) {'1.0.0-hub.1+26.4.jar'} else {'1.0.0+26.4.jar'}
            $name="$id-$suffix"; $p=Join-Path (Join-Path $source 'mods') $name
            [IO.File]::WriteAllText($p,$id)
            $files+=@{name=$name;sha256=(Hash $p);size=(Get-Item $p).Length}
        }
        $archive=Join-Path $temp 'pack.zip'
        # Match the production Python pack's forward-slash ZIP entry names.
        $zip=[IO.Compression.ZipFile]::Open($archive,[IO.Compression.ZipArchiveMode]::Create)
        try {
            foreach ($f in $files) {
                [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,(Join-Path (Join-Path $source 'mods') $f.name),('mods/'+$f.name)) | Out-Null
            }
        } finally { $zip.Dispose() }
        $fp='a'*64
        $m=[pscustomobject]@{schema=1;minecraft='26.4';fingerprint=$fp;tag=$Prefix+$fp;runId=1;files=$files;archive=@{name='filament-test-26.4.zip';sha256=(Hash $archive);size=(Get-Item $archive).Length}}
        if ((Install-Pack $root $archive $m) -ne 'updated' -or !(Test-Installed $root $m)) {throw 'Fresh install failed'}
        if ((Install-Pack $root $archive $m) -ne 'already current') {throw 'No-op failed'}
        $save=Join-Path $root 'saves';New-Item -ItemType Directory -Path $save | Out-Null
        [IO.File]::WriteAllText((Join-Path $save 'sentinel'),'saved')
        $old=Join-Path (Join-Path $root 'mods') $files[0].name
        [IO.File]::WriteAllText($old,'older')
        $failed=$false
        try { Install-Pack $root $archive $m -SimulateSwapFailure | Out-Null } catch { $failed=$true }
        if (!$failed -or [IO.File]::ReadAllText($old) -ne 'older') {throw 'Rollback failed'}
        if ((Install-Pack $root $archive $m) -ne 'updated' -or !(Test-Installed $root $m)) {throw 'Update failed'}
        if ([IO.File]::ReadAllText((Join-Path $save 'sentinel')) -ne 'saved') {throw 'Save modified'}
        $m.archive.sha256='b'*64; $failed=$false
        try { Install-Pack $root $archive $m | Out-Null } catch {$failed=$true}
        if (!$failed -or !(Test-Installed $root $m)) {throw 'Bad hash accepted'}
        [IO.File]::WriteAllText((Join-Path (Join-Path $root 'mods') 'other.jar'),'unrelated')
        $failed=$false;try {Assert-Profile $root} catch {$failed=$true}
        if (!$failed) {throw 'Unrelated file accepted'}
        if ($PackDirectory) {
            $real=Get-Manifest (Get-Content -LiteralPath (Join-Path $PackDirectory 'filament-manifest.json') -Raw | ConvertFrom-Json)
            $realRoot=Join-Path $temp 'real-profile'
            if ((Install-Pack $realRoot (Join-Path $PackDirectory $real.archive.name) $real) -ne 'updated' -or !(Test-Installed $realRoot $real)) {
                throw 'Production pack verification failed'
            }
            Write-Host 'Production pack install passed'
        }
        Write-Host 'FILAMENT updater self-test passed' 
    } finally {Remove-Item -LiteralPath $temp -Recurse -Force}
}
if ($SelfTest) { Run-Tests; exit 0 }
try {
    [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12
    $root=Join-Path (Join-Path $env:APPDATA '.minecraft') 'filament-test-26.4'
    Assert-Profile $root
    if (@(Get-Process -Name java,javaw -ErrorAction SilentlyContinue).Count -gt 0) { throw 'Close Minecraft and other Java processes before updating.' }
    $mutex=New-Object Threading.Mutex($false,'Local\FILAMENT-Test-26.4-Update')
    if (!$mutex.WaitOne(0)) { throw 'An update is already running.' }
    $temp=Join-Path ([IO.Path]::GetTempPath()) ('filament-download-'+[Guid]::NewGuid())
    New-Item -ItemType Directory -Path $temp | Out-Null
    try {
        $headers=@{'User-Agent'='FILAMENT-Test-Updater/1';'Accept'='application/vnd.github+json'}
        $release=$null
        for ($page=1;$page -le 10;$page++) {
            $entries=Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases?per_page=100&page=$page" -Headers $headers -TimeoutSec 30
            foreach ($r in $entries) {
                if (!$r.draft -and $r.tag_name -cmatch ('^'+[regex]::Escape($Prefix)+'[0-9a-f]{64}$') -and
                    @($r.assets | Where-Object {$_.name -eq 'filament-manifest.json' -and $_.state -eq 'uploaded'}).Count -eq 1 -and
                    @($r.assets | Where-Object {$_.name -eq 'filament-test-26.4.zip' -and $_.state -eq 'uploaded'}).Count -eq 1) { $release=$r; break }
            }
            if ($null -ne $release -or @($entries).Count -lt 100) {break}
        }
        if ($null -eq $release) { throw 'No verified FILAMENT release found.' }
        $base="https://github.com/$Repo/releases/download/$($release.tag_name)"
        $asset=$release.assets | Where-Object {$_.name -eq 'filament-manifest.json'}
        if (!$asset.digest -or $asset.digest -cnotmatch '^sha256:[0-9a-f]{64}$' -or $asset.size -gt 65536) {throw 'Missing manifest digest'}
        $manifestPath=Join-Path $temp 'manifest.json'
        Invoke-WebRequest -UseBasicParsing -Uri "$base/filament-manifest.json" -OutFile $manifestPath -Headers $headers -TimeoutSec 60
        Check-File $manifestPath $asset.digest.Substring(7) $asset.size
        $m=Get-Manifest (Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json)
        if ($m.tag -cne $release.tag_name) { throw 'Release/manifest mismatch' }
        if (Test-Installed $root $m) { Write-Host 'FILAMENT is already up to date.'; Start-OfficialLauncher; exit 0 }
        $archive=Join-Path $temp $m.archive.name
        Write-Host 'Downloading verified FILAMENT test pack...'
        Invoke-WebRequest -UseBasicParsing -Uri "$base/filament-test-26.4.zip" -OutFile $archive -Headers $headers -TimeoutSec 300
        $result=Install-Pack $root $archive $m
        Write-Host "FILAMENT: $result"
        Write-Host "Open Fabric 26.4 FILAMENT in Minecraft Launcher. Game directory: $root"
        Start-OfficialLauncher
    } finally {
        if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp -Recurse -Force }
        $mutex.ReleaseMutex(); $mutex.Dispose()
    }
} catch {
    Write-Host "Update stopped: $($_.Exception.Message)" -ForegroundColor Red
    Write-Host 'No unverified pack was installed. Keep using the previous verified pack, if present.'
    exit 1
}
