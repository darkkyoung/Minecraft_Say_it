# Updates only the isolated FILAMENT Fabric 26.4 mods directory and its dedicated launcher profile.
param([switch]$SelfTest,[switch]$TestRuntime,[string]$PackDirectory,[switch]$FromGame,[long]$GamePid,[string]$ExpectedTag)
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
# The ordinary Say It installer supplies this separate model. FILAMENT must
# provision it in its own isolated config; never access other profiles.
$VoiceName = 'vosk-model-small-ko-0.22'
$VoiceHash = 'eea36124087fed26c59996a4761519458e3bd185e8ea9d9865ad8760c4a1d989'
function Test-VoiceModel($root) {
    $config=Join-Path $root 'config'
    $say=Join-Path $config 'sayit'
    $model=Join-Path $say $VoiceName
    $zip=Join-Path $say ($VoiceName+'.zip')
    foreach ($p in @($config,$say,$model,$zip)) {Assert-Plain $p}
    $am=Join-Path $model 'am'
    $graph=Join-Path $model 'graph'
    $marker=Join-Path $model '.ready'
    foreach ($p in @($am,$graph,$marker,(Join-Path $am 'final.mdl'),(Join-Path $graph 'Gr.fst'))) {Assert-Plain $p}
    if ((Test-Path -LiteralPath $marker -PathType Leaf) -and
        (Test-Path -LiteralPath (Join-Path $am 'final.mdl') -PathType Leaf) -and
        (Test-Path -LiteralPath (Join-Path $graph 'Gr.fst') -PathType Leaf) -and
        ([IO.File]::ReadAllText($marker).Trim() -ceq $VoiceHash)) {return $true}
    return ((Test-Path -LiteralPath $zip -PathType Leaf) -and (Hash $zip) -ceq $VoiceHash)
}
function Install-VoiceModel($root) {
    if (Test-VoiceModel $root) {return}
    New-Item -ItemType Directory -Path $root -Force | Out-Null
    $say=Join-Path (Join-Path $root 'config') 'sayit'
    New-Item -ItemType Directory -Path $say -Force | Out-Null
    $zip=Join-Path $say ($VoiceName+'.zip')
    $temp=Join-Path $say ('.filament-voice-'+[Guid]::NewGuid().ToString('N')+'.part')
    try {
        Write-Host 'Downloading Say It Korean voice model (one-time setup)...'
        Invoke-WebRequest -UseBasicParsing -Uri "https://alphacephei.com/vosk/models/$VoiceName.zip" -OutFile $temp -TimeoutSec 300
        if ((Get-Item -LiteralPath $temp).Length -gt 104857600 -or (Hash $temp) -cne $VoiceHash) {throw 'Voice model checksum mismatch'}
        Assert-Plain $zip
        if (Test-Path -LiteralPath $zip -PathType Leaf) { [IO.File]::Replace($temp,$zip,($zip+'.filament-backup-'+[Guid]::NewGuid().ToString('N'))) }
        else { [IO.File]::Move($temp,$zip) }
        Write-Host 'Say It Korean voice model verified.'
    } finally {
        if (Test-Path -LiteralPath $temp) {Remove-Item -LiteralPath $temp -Force}
    }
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
# Minecraft Launcher's own JSON may contain arbitrary unrelated profile settings.
# Use .NET's JSON dictionary serializer rather than rebuilding the profile list.
$FabricVersion = 'fabric-loader-0.20.1-26.4'
$LauncherProfileKey = 'filament-test-managed-26.4'
$LauncherProfileName = 'FILAMENT 26.4'
function Assert-LauncherClosed {
    if (!$SelfTest -and @(Get-Process -Name 'MinecraftLauncher*','Minecraft Launcher*','Minecraft*Launcher*' -ErrorAction SilentlyContinue).Count -gt 0) {
        throw 'Close Minecraft Launcher completely (including its window) and run FILAMENT-Update.cmd again.'
    }
}
function New-JsonSerializer {
    Add-Type -AssemblyName System.Web.Extensions
    $json=New-Object System.Web.Script.Serialization.JavaScriptSerializer
    $json.MaxJsonLength=16777216
    $json.RecursionLimit=100
    return $json
}
function Read-JsonObject($path,$json) {
    Assert-Plain $path
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw "File missing: $path" }
    $doc=$json.DeserializeObject([IO.File]::ReadAllText($path))
    if ($doc -isnot [System.Collections.IDictionary]) { throw "Expected JSON object: $path" }
    return ,$doc
}
function Same-Directory($a,$b) {
    if ($a -isnot [string] -or [string]::IsNullOrWhiteSpace($a) -or ![IO.Path]::IsPathRooted($a)) {return $false}
    try { return [IO.Path]::GetFullPath($a).TrimEnd([char[]]@('\','/')) -ieq [IO.Path]::GetFullPath($b).TrimEnd([char[]]@('\','/')) } catch {return $false}
}
function Initialize-ProfileJson {
    if ('FilamentProfileJson' -as [type]) { return }
    Add-Type -AssemblyName System.Web.Extensions
    Add-Type -ReferencedAssemblies 'System.Web.Extensions.dll' -TypeDefinition @'
using System;
using System.IO;
using System.Collections.Generic;
using System.Web.Script.Serialization;

public static class FilamentProfileJson {
    static JavaScriptSerializer Serializer() {
        return new JavaScriptSerializer {MaxJsonLength=16777216,RecursionLimit=100};
    }
    static Dictionary<string,object> Parse(string source) {
        var doc=Serializer().DeserializeObject(source) as Dictionary<string,object>;
        if (doc==null) throw new InvalidDataException("Expected an object.");
        return doc;
    }
    static Dictionary<string,object> Profiles(Dictionary<string,object> doc) {
        object value;
        if(!doc.TryGetValue("profiles",out value) || !(value is Dictionary<string,object>))
            throw new InvalidDataException("Invalid launcher profiles.");
        return (Dictionary<string,object>)value;
    }
    static string Value(Dictionary<string,object> p,string k) {
        object o;
        return p.TryGetValue(k,out o) ? o as string : null;
    }
    static bool SameDir(string a,string b) {
        if(String.IsNullOrWhiteSpace(a) || !Path.IsPathRooted(a)) return false;
        try {return String.Equals(Path.GetFullPath(a).TrimEnd('\\','/'),Path.GetFullPath(b).TrimEnd('\\','/'),StringComparison.OrdinalIgnoreCase);}
        catch {return false;}
    }
    static bool EnableAgent(Dictionary<string,object> profile,string java) {
        string args=Value(profile,"javaArgs") ?? "";
        const string flag="-javaagent:filament-agent.jar";
        const string enhanced="-XX:+AllowEnhancedClassRedefinition";
        bool changed=false;
        if(!(" "+args+" ").Contains(" "+flag+" ")) {args=(args+" "+flag).Trim();changed=true;}
        if(!(" "+args+" ").Contains(" "+enhanced+" ")) {args=(args+" "+enhanced).Trim();changed=true;}
        if(Value(profile,"javaDir")!=java) {profile["javaDir"]=java;changed=true;}
        if(changed) profile["javaArgs"]=args;
        return changed;
    }
    public static string Prepare(string original,string directory,string version,string id,string name,string java) {
        var doc=Parse(original);
        var profiles=Profiles(doc);
        object entry;
        if(profiles.TryGetValue(id,out entry)) {
            var existing=entry as Dictionary<string,object>;
            if(existing==null || !SameDir(Value(existing,"gameDir"),directory))
                throw new InvalidDataException("FILAMENT profile ID is already in use for another directory.");
            if(!EnableAgent(existing,java) && Value(existing,"lastVersionId")==version && Value(existing,"type")=="custom" && !String.IsNullOrWhiteSpace(Value(existing,"name"))) return null;
            existing["lastVersionId"]=version;
            existing["type"]="custom";
            if(String.IsNullOrWhiteSpace(Value(existing,"name"))) existing["name"]=name;
        } else {
            bool manual=false, changed=false;
            foreach(var pair in profiles) {
                var p=pair.Value as Dictionary<string,object>;
                if(p==null || !String.Equals(Value(p,"name"),name,StringComparison.OrdinalIgnoreCase)) continue;
                if(SameDir(Value(p,"gameDir"),directory) && Value(p,"lastVersionId")==version) {manual=true; changed |= EnableAgent(p,java);}
                else throw new InvalidDataException("An existing '"+name+"' profile points elsewhere. Rename it manually and retry.");
            }
            if(manual) return changed ? Serializer().Serialize(doc) : null;
            profiles[id]=new Dictionary<string,object> {
                {"name",name},{"type","custom"},{"gameDir",directory},{"lastVersionId",version},
                {"javaArgs","-javaagent:filament-agent.jar -XX:+AllowEnhancedClassRedefinition"},{"javaDir",java},{"icon","Grass"},{"created",DateTime.UtcNow.ToString("o")},{"lastUsed",DateTime.UtcNow.ToString("o")}
            };
        }
        return Serializer().Serialize(doc);
    }
    // Test helper compares normalized JSON after removing the sole managed entry.
    public static string Without(string original,string id) {
        var doc=Parse(original); Profiles(doc).Remove(id); return Serializer().Serialize(doc);
    }
    public static string FixtureEntry(string original,string id,string name,string directory,string version) {
        var doc=Parse(original);
        Profiles(doc)[id]=new Dictionary<string,object>{{"name",name},{"gameDir",directory},{"lastVersionId",version},{"type","custom"}};
        return Serializer().Serialize(doc);
    }
}
'@
}

function Install-FilamentAgent($root,$manifest) {
    $entry=@($manifest.files | Where-Object { $_.name -like 'filamenthub-*.jar' })[0]
    $core=Join-Path (Join-Path $root 'mods') $entry.name
    Check-File $core $entry.sha256 $entry.size
    $agent=Join-Path $root 'filament-agent.jar'
    Assert-Plain $agent
    $temp=$agent+'.'+[Guid]::NewGuid().ToString('N')
    $zip=[IO.Compression.ZipFile]::OpenRead($core)
    try {
        $binary=$zip.GetEntry('filament-agent.bin')
        if ($null -eq $binary -or $binary.Length -gt 1048576) { throw 'Missing FILAMENT agent. Install a Hot Reload release.' }
        [IO.Compression.ZipFileExtensions]::ExtractToFile($binary,$temp)
        if (Test-Path -LiteralPath $agent) {
            if ((Hash $agent) -cne (Hash $temp)) {[IO.File]::Replace($temp,$agent,($agent+'.bak'))}
        } else {[IO.File]::Move($temp,$agent)}
    } finally {
        $zip.Dispose()
        if (Test-Path -LiteralPath $temp) {Remove-Item -LiteralPath $temp -Force}
    }
}
$JbrArchive = 'jbr-25.0.5.1-windows-x64-b635.117.zip'
$JbrSha = '8a655a7e9e2bf4c9f36321256582e44282c699ddd3ae66cb0f113ceec70eeba912a9e1b6433796837e11ac97de32f27ab567e1badbe54ee60266eb902a4cce4d'
function Get-JbrJava($root) {
    Join-Path (Join-Path $root 'runtime/jbr-25.0.5.1-b635.117') 'bin/javaw.exe'
}
function Install-Jbr($root) {
    $runtime=Join-Path $root 'runtime'
    $target=Join-Path $runtime 'jbr-25.0.5.1-b635.117'
    $java=Get-JbrJava $root
    foreach ($p in @($root,$runtime,$target,$java)) {Assert-Plain $p}
    $marker=Join-Path $target '.filament-verified'
    Assert-Plain $marker
    if ((Test-Path -LiteralPath $java -PathType Leaf) -and (Test-Path -LiteralPath $marker -PathType Leaf) -and ([IO.File]::ReadAllText($marker).Trim() -ceq $JbrSha)) {return}
    if (Test-Path -LiteralPath $target) {throw 'Incomplete FILAMENT Java runtime; rename the runtime folder and retry.'}
    New-Item -ItemType Directory -Path $runtime -Force | Out-Null
    $temp=Join-Path $runtime ('.jbr-stage-'+[Guid]::NewGuid().ToString('N'))
    $archive=$temp+'.zip'
    try {
        Write-Host 'Installing FILAMENT enhanced Java 25 runtime (one-time download)...'
        # PowerShell 5.1 progress rendering greatly slows large downloads.
        $ProgressPreference='SilentlyContinue'
        Invoke-WebRequest -UseBasicParsing -Uri "https://cache-redirector.jetbrains.com/intellij-jbr/$JbrArchive" -OutFile $archive -TimeoutSec 600
        if ((Get-Item -LiteralPath $archive).Length -gt 536870912 -or (Get-FileHash -LiteralPath $archive -Algorithm SHA512).Hash.ToLowerInvariant() -cne $JbrSha) {throw 'Java runtime checksum mismatch'}
        [IO.Compression.ZipFile]::ExtractToDirectory($archive,$temp)
        $dirs=@(Get-ChildItem -LiteralPath $temp -Directory)
        if ($dirs.Count -ne 1) {throw 'Invalid Java runtime archive'}
        # $HOME is a read-only automatic variable in Windows PowerShell.
        $jbrHome=$dirs[0].FullName
        $executable=Join-Path $jbrHome 'bin/java.exe'
        if (!(Test-Path -LiteralPath (Join-Path $jbrHome 'bin/javaw.exe') -PathType Leaf)) {throw 'Java runtime executable missing'}
        $oldPreference=$ErrorActionPreference
        try {
            $ErrorActionPreference='Continue'
            $output=(& $executable '-XX:+AllowEnhancedClassRedefinition' '-version' 2>&1 | Out-String)
            if ($LASTEXITCODE -ne 0 -or $output -notmatch 'JBR-25') {throw 'Enhanced Java runtime probe failed'}
        } finally {$ErrorActionPreference=$oldPreference}
        [IO.File]::WriteAllText((Join-Path $jbrHome '.filament-verified'),$JbrSha)
        Move-Item -LiteralPath $jbrHome -Destination $target
        Write-Host 'Enhanced Java runtime verified.'
    } finally {
        if (Test-Path -LiteralPath $temp) {Remove-Item -LiteralPath $temp -Recurse -Force}
        if (Test-Path -LiteralPath $archive) {Remove-Item -LiteralPath $archive -Force}
    }
}
function Register-LauncherProfile($minecraft,$root) {
    Assert-LauncherClosed
    Assert-Plain $minecraft
    Assert-Plain $root
    if (!(Same-Directory $root (Join-Path $minecraft 'filament-test-26.4'))) {throw 'Invalid FILAMENT game directory.'}
    $json=New-JsonSerializer
    Initialize-ProfileJson
    # Reuse the dedicated official Fabric loader entry that's already installed.
    # Never copy another mod's customized loader profile or modify global versions.
    $versions=Join-Path $minecraft 'versions'
    $versionDir=Join-Path $versions $FabricVersion
    Assert-Plain $versions; Assert-Plain $versionDir
    $versionPath=Join-Path $versionDir ($FabricVersion+'.json')
    if (!(Test-Path -LiteralPath $versionPath -PathType Leaf)) {
        throw 'Fabric Loader 0.20.1 for Minecraft 26.4 is missing. Install it with the official Fabric installer, then retry.'
    }
    $v=Read-JsonObject $versionPath $json
    if ($v['id'] -cne $FabricVersion -or $v['inheritsFrom'] -cne '26.4' -or $v['mainClass'] -cne 'net.fabricmc.loader.impl.launch.knot.KnotClient') {
        throw 'The installed Fabric 26.4 version is not a compatible official loader profile.'
    }
    $paths=@(foreach ($n in @('launcher_profiles.json','launcher_profiles_microsoft_store.json')) {
        $p=Join-Path $minecraft $n
        if (Test-Path -LiteralPath $p) {Assert-Plain $p; if (!(Test-Path -LiteralPath $p -PathType Leaf)) {throw "Invalid launcher profile path: $p"}; $p}
    })
    if ($paths.Count -eq 0) {throw 'Official Minecraft Launcher profiles not found. Open it once, close it completely, then retry.'}
    # Validate *all* profile files and build a plan before touching either one.
    $plans=@()
    foreach ($path in $paths) {
        $before=Hash $path
        $content=[FilamentProfileJson]::Prepare([IO.File]::ReadAllText($path),$root,$FabricVersion,$LauncherProfileKey,$LauncherProfileName,(Get-JbrJava $root))
        if ($null -eq $content) {continue}
        $nonce=[Guid]::NewGuid().ToString('N')
        $plans+= [pscustomobject]@{
            Path=$path; Before=$before; Content=$content
            Stage=($path+'.filament-stage-'+$nonce); Backup=($path+'.filament-backup-'+$nonce)
        }
    }
    if ($plans.Count -eq 0) {Write-Host 'FILAMENT launcher profile is already registered.'; return}
    $committed=@()
    try {
        foreach ($plan in $plans) {
            [IO.File]::WriteAllText($plan.Stage,$plan.Content,(New-Object Text.UTF8Encoding($false)))
        }
        foreach ($plan in $plans) {
            Assert-LauncherClosed
            Assert-Plain $plan.Path
            if ((Hash $plan.Path) -cne $plan.Before) {throw 'Launcher profiles changed during update. Close the launcher and retry.'}
            [IO.File]::Replace($plan.Stage,$plan.Path,$plan.Backup)
            $committed+= $plan
        }
    } catch {
        $originalError=$_
        foreach ($plan in $committed) {
            try {
                # Do not overwrite a profile the launcher may already have changed.
                if ([IO.File]::ReadAllText($plan.Path) -cne $plan.Content) {throw 'Profile changed after replacement'}
                [IO.File]::Replace($plan.Backup,$plan.Path,$null)
            } catch {Write-Warning "Profile rollback needs manual attention; backup retained at $($plan.Backup): $_"}
        }
        throw $originalError
    } finally {
        foreach ($plan in $plans) {
            if (Test-Path -LiteralPath $plan.Stage) {Remove-Item -LiteralPath $plan.Stage -Force}
        }
    }
    Write-Host "Registered $LauncherProfileName in $($plans.Count) launcher profile file(s). Original files backed up beside them."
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
function Run-ProfileTests($temp) {
    $mc=Join-Path $temp 'fake-minecraft'
    $instance=Join-Path $mc 'filament-test-26.4'
    $versionDir=Join-Path (Join-Path $mc 'versions') $FabricVersion
    New-Item -ItemType Directory -Path $instance,$versionDir -Force | Out-Null
    [IO.File]::WriteAllText((Join-Path $versionDir ($FabricVersion+'.json')),('{"id":"'+$FabricVersion+'","inheritsFrom":"26.4","mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient"}'))
    $json=New-JsonSerializer
    $original=@{
        profiles=@{
            'bounty-managed-26.4'=@{name='Bounty Hunter 26.4';gameDir='C:\other\bounty';lastVersionId='bounty-fabric-0.20.1-26.4';javaArgs='-Xmx4G';created='2026-12-21T03:00:00.000Z'}
            'fabric-stock'=@{name='Fabric Loader 26.4';lastVersionId=$FabricVersion;type='custom'}
            'sayit-managed-26.4'=@{name='Say It! 26.4';gameDir='C:\other\sayit';lastVersionId='sayit-fabric-0.20.1-26.4'}
            'bed-managed-26.4'=@{name='Bed Defense 26.4';gameDir='C:\other\bed';lastVersionId='bed-fabric-0.20.1-26.4'}
        }
        selectedProfile='fabric-stock'
        settings=@{enableSnapshots=$false;locale='ko-kr';testArray=@(1,'abc',$true)}
    }
    $initial=$json.Serialize($original)
    $paths=@((Join-Path $mc 'launcher_profiles.json'),(Join-Path $mc 'launcher_profiles_microsoft_store.json'))
    foreach ($p in $paths) {[IO.File]::WriteAllText($p,$initial)}
    Register-LauncherProfile $mc $instance
    $hashes=@()
    foreach ($p in $paths) {
        $doc=Read-JsonObject $p $json
        $new=$doc['profiles'][$LauncherProfileKey]
        if ($new['name'] -cne $LauncherProfileName -or $new['lastVersionId'] -cne $FabricVersion -or !(Same-Directory $new['gameDir'] $instance) -or $doc['profiles'].Count -ne 5) {throw 'Profile was not registered correctly'}
        if ($new['javaArgs'] -cne '-javaagent:filament-agent.jar -XX:+AllowEnhancedClassRedefinition' -or $new['javaDir'] -cne (Get-JbrJava $instance)) {throw 'Missing agent argument'}
        $check=[FilamentProfileJson]::Without([IO.File]::ReadAllText($p),$LauncherProfileKey)
        if ($check -cne [FilamentProfileJson]::Without($initial,$LauncherProfileKey)) {throw 'Unrelated launcher profile or setting changed'}
        $hashes+=Hash $p
    }
    if (@(Get-ChildItem -LiteralPath $mc -Filter '*.filament-backup-*').Count -ne 2) {throw 'Missing launcher profile backups'}
    Register-LauncherProfile $mc $instance
    if ((Hash $paths[0]) -cne $hashes[0] -or (Hash $paths[1]) -cne $hashes[1]) {throw 'Profile registration was not idempotent'}
    # Lost managed entry: the already-current path must be able to recreate it.
    [IO.File]::WriteAllText($paths[0],$initial)
    Register-LauncherProfile $mc $instance
    $repaired=Read-JsonObject $paths[0] $json
    if (!$repaired['profiles'].ContainsKey($LauncherProfileKey)) {throw 'Missing profile was not repaired'}
    # Wrong directory using the managed key must not mutate either file.
    $bad=[FilamentProfileJson]::FixtureEntry($initial,$LauncherProfileKey,$LauncherProfileName,'C:\other\unsafe',$FabricVersion)
    [IO.File]::WriteAllText($paths[1],$bad)
    [IO.File]::WriteAllText($paths[0],$initial)
    $a=Hash $paths[0];$b=Hash $paths[1]
    $failed=$false;try {Register-LauncherProfile $mc $instance} catch {$failed=$true}
    if (!$failed -or (Hash $paths[0]) -cne $a -or (Hash $paths[1]) -cne $b) {throw 'Conflicting launcher profile was not protected'}
    # Respect a correct manual entry and do not create a duplicate.
    $manual=[FilamentProfileJson]::FixtureEntry($initial,'manual-filament',$LauncherProfileName,$instance,$FabricVersion)
    foreach ($p in $paths) {[IO.File]::WriteAllText($p,$manual)}
    $a=Hash $paths[0];$b=Hash $paths[1]
    Register-LauncherProfile $mc $instance
    foreach ($p in $paths) {
        $doc=Read-JsonObject $p $json
        if ($doc['profiles'].Count -ne 5 -or $doc['profiles']['manual-filament']['javaArgs'] -cne '-javaagent:filament-agent.jar -XX:+AllowEnhancedClassRedefinition' -or $doc['profiles']['manual-filament']['javaDir'] -cne (Get-JbrJava $instance)) {throw 'Manual profile agent missing'}
    }
    Write-Host 'Launcher profile creation, repair, preservation and no-op passed'
}

function Run-RuntimeTests($temp) {
    # Exercise the real installer (download, pinned hash, extraction, Java
    # launch, atomic move and cache reuse) under Windows PowerShell 5.1.
    $testRoot=Join-Path $temp 'runtime-profile'
    New-Item -ItemType Directory -Path $testRoot -Force | Out-Null
    $originalHome=$HOME
    [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12
    Install-Jbr $testRoot
    $java=Get-JbrJava $testRoot
    $runtime=Join-Path $testRoot 'runtime'
    $marker=Join-Path (Split-Path -Parent (Split-Path -Parent $java)) '.filament-verified'
    if (!(Test-Path -LiteralPath $java -PathType Leaf) -or !(Test-Path -LiteralPath $marker -PathType Leaf) -or
        ([IO.File]::ReadAllText($marker).Trim() -cne $JbrSha) -or $HOME -cne $originalHome) {throw 'Enhanced runtime installation failed'}
    $markerTime=(Get-Item -LiteralPath $marker).LastWriteTimeUtc
    $javaHash=Hash $java
    Install-Jbr $testRoot
    if ((Get-Item -LiteralPath $marker).LastWriteTimeUtc -ne $markerTime -or (Hash $java) -cne $javaHash -or
        @(Get-ChildItem -LiteralPath $runtime -Force -Filter '.jbr-stage-*').Count -ne 0) {throw 'Enhanced runtime cache reuse or cleanup failed'}
    Write-Host 'Enhanced Java runtime fresh install, launch, HOME preservation and cache reuse passed'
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
            Install-FilamentAgent $realRoot $real
            Install-FilamentAgent $realRoot $real
            if (!(Test-Path -LiteralPath (Join-Path $realRoot 'filament-agent.jar'))) {throw 'Agent install failed'}
            Write-Host 'Production pack install passed'
        }
        $validRelease=[pscustomobject]@{draft=$false;tag_name=$Prefix+('a'*64);assets=@(
            [pscustomobject]@{name='filament-manifest.json';state='uploaded';digest='sha256:'+('a'*64);size=100},
            [pscustomobject]@{name='filament-test-26.4.zip';state='uploaded'},
            [pscustomobject]@{name='FILAMENT-Updater.zip';state='uploaded'}
        )}
        if (!(Test-Release $validRelease)) {throw 'Verified release selection failed'}
        $validRelease.draft=$true
        if (Test-Release $validRelease) {throw 'Draft release accepted'}
        $validRelease.draft=$false;$validRelease.tag_name='dev-mc26.4-test'
        if (Test-Release $validRelease) {throw 'Standalone release accepted'}
        $script:GamePid=$PID; $script:ExpectedTag=$Prefix+('a'*64)
        $failed=$false;try {Wait-ForGameExit} catch {$failed=$true}
        if (!$failed) {throw 'Invalid update PID accepted'}
        $script:GamePid=0; $script:ExpectedTag=''
        $voiceRoot=Join-Path $temp 'voice-profile'
        if (Test-VoiceModel $voiceRoot) {throw 'Missing voice model accepted'}
        $voiceDir=Join-Path (Join-Path $voiceRoot 'config') 'sayit'
        New-Item -ItemType Directory -Path $voiceDir -Force | Out-Null
        [IO.File]::WriteAllText((Join-Path $voiceDir ($VoiceName+'.zip')),'bad archive')
        if (Test-VoiceModel $voiceRoot) {throw 'Corrupt voice model accepted'}
        $model=Join-Path $voiceDir $VoiceName
        New-Item -ItemType Directory -Path (Join-Path $model 'am'),(Join-Path $model 'graph') -Force | Out-Null
        [IO.File]::WriteAllText((Join-Path $model 'am/final.mdl'),'fixture')
        [IO.File]::WriteAllText((Join-Path $model 'graph/Gr.fst'),'fixture')
        [IO.File]::WriteAllText((Join-Path $model '.ready'),$VoiceHash)
        if (!(Test-VoiceModel $voiceRoot)) {throw 'Extracted voice model not reused'}
        Install-VoiceModel $voiceRoot # Must not download or alter existing model.
        if ([IO.File]::ReadAllText((Join-Path $voiceDir ($VoiceName+'.zip'))) -cne 'bad archive') {throw 'Ready model caused unnecessary download'}
        Write-Host 'Voice model presence, checksum rejection and ready-cache reuse passed'
        Run-ProfileTests $temp
        if ($TestRuntime) {Run-RuntimeTests $temp}
        Write-Host 'FILAMENT updater self-test passed' 
    } finally {Remove-Item -LiteralPath $temp -Recurse -Force}
}
function Test-Release($r) {
    return (!$r.draft -and $r.tag_name -cmatch ('^'+[regex]::Escape($Prefix)+'[0-9a-f]{64}$') -and
        @($r.assets | Where-Object {$_.name -eq 'filament-manifest.json' -and $_.state -eq 'uploaded' -and $_.digest -cmatch '^sha256:[0-9a-f]{64}$' -and $_.size -gt 0 -and $_.size -le 65536}).Count -eq 1 -and
        @($r.assets | Where-Object {$_.name -eq 'filament-test-26.4.zip' -and $_.state -eq 'uploaded'}).Count -eq 1 -and
        @($r.assets | Where-Object {$_.name -eq 'FILAMENT-Updater.zip' -and $_.state -eq 'uploaded'}).Count -eq 1)
}
function Wait-ForGameExit {
    if ($GamePid -le 0 -or $GamePid -eq $PID -or $ExpectedTag -cnotmatch ('^'+[regex]::Escape($Prefix)+'[0-9a-f]{64}$')) {throw 'Invalid in-game update request.'}
    $game=Get-Process -Id $GamePid -ErrorAction SilentlyContinue
    if ($null -ne $game) {
        if ($game.ProcessName -notin @('java','javaw')) {throw 'The in-game update PID is not Java.'}
        try {Wait-Process -Id $GamePid -Timeout 120 -ErrorAction Stop} catch {
            if (Get-Process -Id $GamePid -ErrorAction SilentlyContinue) {throw 'Minecraft did not close. No update installed.'}
        }
    }
}
function Notify-GameUpdate($message,[switch]$Failure) {
    if (!$FromGame) {return}
    try {
        Add-Type -AssemblyName System.Windows.Forms
        $icon=if($Failure){[Windows.Forms.MessageBoxIcon]::Warning}else{[Windows.Forms.MessageBoxIcon]::Information}
        [Windows.Forms.MessageBox]::Show($message,'FILAMENT Update',[Windows.Forms.MessageBoxButtons]::OK,$icon) | Out-Null
    } catch {Write-Host $message}
}
if ($SelfTest) { Run-Tests; exit 0 }
try {
    [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12
    $root=Join-Path (Join-Path $env:APPDATA '.minecraft') 'filament-test-26.4'
    Assert-Profile $root
    if (!$FromGame) {Assert-LauncherClosed}
    $mutex=New-Object Threading.Mutex($false,'Local\FILAMENT-Test-26.4-Update')
    if (!$mutex.WaitOne(0)) { throw 'An update is already running.' }
    $temp=Join-Path ([IO.Path]::GetTempPath()) ('filament-download-'+[Guid]::NewGuid())
    New-Item -ItemType Directory -Path $temp | Out-Null
    try {
        if ($FromGame) {Wait-ForGameExit} else {Assert-LauncherClosed}
        if (@(Get-Process -Name java,javaw -ErrorAction SilentlyContinue).Count -gt 0) { throw 'Close Minecraft and other Java processes before updating.' }
        $headers=@{'User-Agent'='FILAMENT-Test-Updater/2';'Accept'='application/vnd.github+json'}
        $release=$null
        if ($FromGame) {
            # Select only the exact verified tag the player saw and approved in-game.
            $r=Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases/tags/$ExpectedTag" -Headers $headers -TimeoutSec 30
            if ((Test-Release $r) -and $r.tag_name -ceq $ExpectedTag) {$release=$r}
        } else {
            for ($page=1;$page -le 10;$page++) {
                $entries=Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases?per_page=100&page=$page" -Headers $headers -TimeoutSec 30
                foreach ($r in $entries) {
                    if ((Test-Release $r) -and ($null -eq $release -or [DateTimeOffset]::Parse($r.published_at) -gt [DateTimeOffset]::Parse($release.published_at))) {$release=$r}
                }
                if (@($entries).Count -lt 100) {break}
            }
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
        Install-VoiceModel $root
        # Prepare the runtime before replacing the verified mods. A runtime
        # download/extraction failure must not leave a newer pack half set up.
        if (!$FromGame) {Install-Jbr $root}
        if (Test-Installed $root $m) {
            Write-Host 'FILAMENT is already up to date.'
            if (!$FromGame) {Install-FilamentAgent $root $m; Register-LauncherProfile (Split-Path -Parent $root) $root}
            Start-OfficialLauncher
            Notify-GameUpdate "FILAMENT is already up to date. Select FILAMENT 26.4 and press Play."
            exit 0
        }
        $archive=Join-Path $temp $m.archive.name
        Write-Host 'Downloading verified FILAMENT test pack...'
        Invoke-WebRequest -UseBasicParsing -Uri "$base/filament-test-26.4.zip" -OutFile $archive -Headers $headers -TimeoutSec 300
        $result=Install-Pack $root $archive $m
        Write-Host "FILAMENT: $result"
        if (!$FromGame) {Install-FilamentAgent $root $m; Register-LauncherProfile (Split-Path -Parent $root) $root}
        Write-Host "Open Fabric 26.4 FILAMENT in Minecraft Launcher. Game directory: $root"
        Start-OfficialLauncher
        Notify-GameUpdate "FILAMENT update complete. Select FILAMENT 26.4 and press Play."
    } finally {
        if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp -Recurse -Force }
        $mutex.ReleaseMutex(); $mutex.Dispose()
    }
} catch {
    Write-Host "Update stopped: $($_.Exception.Message)" -ForegroundColor Red
    Write-Host 'No unverified pack was installed. Keep using the previous verified pack, if present.'
    Notify-GameUpdate ("Update stopped: "+$_.Exception.Message+". Keep using the previous verified pack, or run FILAMENT-Update.cmd.") -Failure
    exit 1
}
