using System.Net;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using SayIt.Core;

static void Check(bool ok,string why) { if (!ok) throw new Exception(why); }
static void Reject(Action work) {
    try { work(); }
    catch (InvalidDataException) { return; }
    catch (IOException) { return; }
    throw new Exception("Invalid input accepted");
}

if (args.Length > 0 && args[0] == "--appearance") {
    string scratch = Directory.CreateTempSubdirectory("SayIt-theme-").FullName;
    try {
        var path = Path.Combine(scratch, "preferences", "theme.txt");
        var preference = new LauncherAppearance(path);
        Check(preference.Read() is null, "defaults to the Windows setting");
        foreach (var mode in new[] { LauncherTheme.Light, LauncherTheme.Dark }) {
            Check(preference.Save(mode), "save preference");
            Check(new LauncherAppearance(path).Read() == mode, "theme persists across launcher sessions");
        }
        File.WriteAllText(path, "not a theme");
        Check(preference.Read() is null, "invalid setting falls back");
        Check(!new LauncherAppearance(Path.Combine(path, "theme.txt")).Save(LauncherTheme.Dark), "unwritable setting is non-fatal");
        Console.WriteLine("PASS launcher theme defaults, light/dark persistence, and invalid preference fallback");
    } finally { Directory.Delete(scratch, true); }
    return;
}

if (args.Length>0 && args[0]=="--online") {
    using var d=new Downloads();
    var client=new ReleaseClient(d);
    var list=await client.ListAsync();
    var current=await client.Fetch(list.First(e=>e.Version==args[1]));
    Console.WriteLine(current.DisplayVersion);
    if(args.Length>3) Check(current.ModVersion==args[3]+"+"+args[1],"expected public release version");
    if (args.Length>2 && args[2]=="--install") {
        string scratch=Directory.CreateTempSubdirectory("SayIt-Online-").FullName;
        try {
            var inst=Prepare(scratch,current);
            string? previousStage=null;
            await new Installer(d,()=>{}).Install(inst,current,new InlineProgress<InstallProgress>(progress=>{
                if(progress.Stage!=previousStage){Console.WriteLine(progress.Stage);previousStage=progress.Stage;}
            }));
            Check(inst.Healthy(current),"online install");
            Console.WriteLine("Online release verified including all real downloads");
        } finally { Directory.Delete(scratch,true); }
    }
    return;
}

if (args.Length>1 && args[0]=="--catalog-install") {
    var bundles=args.Skip(1).Select(x=>Path.GetFullPath(x)).Select(folderPath=>(folderPath,m:ReleaseManifest.Parse(File.ReadAllText(Path.Combine(folderPath,"manifest.json"))))).ToArray();
    Check(bundles.All(b=>b.m.Channel=="stable"),"stable catalog only");
    Check(bundles.Select(b=>b.m.MinecraftVersion).Distinct().Count()==bundles.Length,"distinct versions");
    var paths=new Dictionary<string,string>();
    var releases=new List<object>();
    foreach(var (folder,manifest) in bundles) {
        var manifestPath=Path.Combine(folder,"manifest.json");
        var url=$"https://github.com/{ReleaseManifest.Repository}/releases/download/{manifest.Tag}/manifest.json";
        paths[url]=manifestPath;
        for(int i=0;i<manifest.Files.Length;i++) {
            var f=manifest.Files[i];
            var payload=Path.Combine(folder,"validation-cache",$"payload-{i}.bin");
            Installation.ValidatePayload(payload,f,manifest);
            if(paths.TryGetValue(f.Url,out var existing)) Check(Downloads.Hash(existing)==Downloads.Hash(payload),"shared dependency identical");
            paths[f.Url]=payload;
        }
        var assets=new[]{
            new {name="manifest.json",state="uploaded",browser_download_url=url,digest="sha256:"+Downloads.Hash(manifestPath)},
            new {name=$"sayit-{manifest.MinecraftVersion}.jar",state="uploaded",browser_download_url="",digest=""},
            new {name="fabric-profile.json",state="uploaded",browser_download_url="",digest=""},
            new {name="SHA256SUMS.txt",state="uploaded",browser_download_url="",digest=""}
        };
        releases.Add(new {draft=false,prerelease=false,tag_name=manifest.Tag,assets});
        releases.Add(new {draft=true,prerelease=false,tag_name=$"stable-mc{manifest.MinecraftVersion}-{manifest.BuildNumber+100}-{manifest.Commit[..12]}",assets});
        releases.Add(new {draft=false,prerelease=true,tag_name=$"stable-mc{manifest.MinecraftVersion}-{manifest.BuildNumber+200}-{manifest.Commit[..12]}",assets});
        releases.Add(new {draft=false,prerelease=false,tag_name=$"dev-mc{manifest.MinecraftVersion}-{manifest.BuildNumber+300}-{manifest.Commit[..12]}",assets});
        releases.Add(new {draft=false,prerelease=false,tag_name=$"stable-mc{manifest.MinecraftVersion}-{manifest.BuildNumber+400}-{manifest.Commit[..12]}",assets=assets.Take(1).ToArray()});
    }
    string catalogRoot=Directory.CreateTempSubdirectory("SayIt-catalog-").FullName;
    try {
        string catalog=Path.Combine(catalogRoot,"catalog.json");
        File.WriteAllText(catalog,JsonSerializer.Serialize(releases));
        paths[$"https://api.github.com/repos/{ReleaseManifest.Repository}/releases?per_page=30&page=1"]=catalog;
        using var downloads=new Downloads(new PayloadSource(paths));
        var client=new ReleaseClient(downloads);
        var list=await client.ListAsync();
        Check(list.Count==bundles.Length,"one complete stable choice per target");
        foreach(var b in bundles) Prepare(catalogRoot,b.m);
        var p=Path.Combine(catalogRoot,"launcher_profiles.json");
        var store=Path.Combine(catalogRoot,"launcher_profiles_microsoft_store.json");
        File.Copy(p,store);
        var installs=new List<(Installation inst,ReleaseManifest manifest,string world)>();
        foreach(var b in bundles) {
            var entry=list.Single(x=>x.Version==b.m.MinecraftVersion);
            Check(entry.Tag==b.m.Tag,"ignore draft, prerelease, legacy, incomplete releases");
            var manifest=await client.Fetch(entry);
            var inst=new Installation(catalogRoot,manifest.MinecraftVersion);
            await new Installer(downloads,()=>{}).Install(inst,manifest);
            Check(inst.Healthy(manifest),"fresh selected version installed");
            var world=Path.Combine(inst.Instance,"saves","keep.dat");
            File.WriteAllText(world,manifest.MinecraftVersion);
            installs.Add((inst,manifest,world));
        }
        foreach(var (inst,manifest,world) in installs) {
            // An installed dev record is still readable by the stable launcher.
            var legacyTag=$"dev-mc{manifest.MinecraftVersion}-{manifest.BuildNumber-1}-{manifest.Commit[..12]}";
            var legacy=manifest with {Channel="dev",BuildNumber=manifest.BuildNumber-1,Tag=legacyTag,
                Files=manifest.Files.Select(f=>f with {Url=f.Url.Replace(manifest.Tag,legacyTag,StringComparison.Ordinal)}).ToArray()};
            File.WriteAllText(inst.StatePath,inst.StateJson(legacy));
            Check(inst.Installed()!.Channel=="dev","legacy state accepted");
            await new Installer(downloads,()=>{}).Install(inst,manifest);
            Check(inst.Healthy(manifest)&&File.ReadAllText(world)==manifest.MinecraftVersion,"upgrade preserves world");
        }
        foreach(var profile in new[]{p,store}){
            var profiles=JsonNode.Parse(File.ReadAllText(profile))!["profiles"]!;
            Check(profiles["other"]!["name"]!.ToString()=="기존 월드","other profile preserved");
            foreach(var (inst,manifest,world) in installs)
                Check(profiles[inst.ProfileKey]!["gameDir"]!.ToString()==inst.Instance && profiles[inst.ProfileKey]!["lastVersionId"]!.ToString()==manifest.VersionId,"version profile points to correct instance");
        }
        Check(installs.All(x=>x.inst.Healthy(x.manifest)),"both remain healthy");
        Console.WriteLine("PASS single stable catalog, fresh installs, legacy migration, independent versions, and both launcher profiles: "+string.Join(", ",list.Select(x=>x.Version)));
    } finally { Directory.Delete(catalogRoot,true); }
    return;
}

string dir=Path.GetFullPath(args.Length==0?"release":args[0]);
string json=File.ReadAllText(Path.Combine(dir,"manifest.json"));
var m=ReleaseManifest.Parse(json);
var mc=m.MinecraftVersion;
var files=m.Files.Select((f,i)=>(f.Url,path:Path.Combine(dir,"validation-cache",$"payload-{i}.bin"))).ToDictionary(x=>x.Url,x=>x.path);
foreach (var f in m.Files) Installation.ValidatePayload(files[f.Url],f,m);
Reject(()=>SafePaths.Relative("a/../b"));
Reject(()=>NetworkPolicy.Validate("https://github.com.example.net/mod.jar"));
Reject(()=>NetworkPolicy.Validate("http://github.com/"));
Reject(()=>(m with { MinecraftVersion=mc+".77" }).Validate());
Reject(()=>(m with { Files=m.Files.Where(f=>f.Role!="model").ToArray() }).Validate());
Reject(()=>(m with { Files=m.Files.Select(f=>f.Role=="model"?f with {Sha256=new string('a',64)}:f).ToArray() }).Validate());
Reject(()=>(m with { MinecraftVersion="26.4.1-rc-1" }).Validate());
Check(ReleaseManifest.Stable("26.4.1") && ReleaseManifest.Stable("27.1"),"future versions");

string tmp=Directory.CreateTempSubdirectory("SayIt-tests-").FullName;
try {
    var inst=Prepare(tmp,m);
    var p=inst.ProfilePaths().First();
    var store = Path.Combine(tmp, "launcher_profiles_microsoft_store.json");
    File.WriteAllText(store, File.ReadAllText(p));
    var fake=new PayloadSource(files);
    using var dl=new Downloads(fake);
    var install=new Installer(dl,()=>{});
    await install.Install(inst,m);
    Check(inst.Healthy(m),"installed");
    Check(JsonNode.Parse(File.ReadAllText(p))!["profiles"]!["other"]!["name"]!.ToString()=="기존 월드","profiles retained");
    Check(fake.Hits==files.Count,"real bundle checked");
    var icon = ReadIcon(p, inst.ProfileKey);
    Check(icon.StartsWith("data:image/png;base64,", StringComparison.Ordinal), "custom profile icon URI");
    var png = Convert.FromBase64String(icon["data:image/png;base64,".Length..]);
    Check(png.AsSpan(0,8).SequenceEqual(new byte[] { 137,80,78,71,13,10,26,10 }) &&
        System.Buffers.Binary.BinaryPrimitives.ReadInt32BigEndian(png.AsSpan(16,4)) == 64 &&
        System.Buffers.Binary.BinaryPrimitives.ReadInt32BigEndian(png.AsSpan(20,4)) == 64, "64×64 PNG");
    Check(ReadIcon(store, inst.ProfileKey) == icon, "Microsoft Store profile icon");
    SetIcon(p, inst.ProfileKey, "Grass"); // Legacy default must migrate on an otherwise identical repair.
    SetIcon(store, inst.ProfileKey, "Red_Bed"); // A user's custom icon should be retained.
    var save=Path.Combine(inst.Instance,"saves","keep.dat");
    File.WriteAllText(save,"world");
    await install.Install(inst,m);
    Check(fake.Hits==files.Count && File.ReadAllText(save)=="world","idempotent, saves untouched");
    Check(ReadIcon(p, inst.ProfileKey) == icon, "legacy Grass migrates");
    Check(ReadIcon(store, inst.ProfileKey) == "Red_Bed", "user-selected icon retained");
    Check(ReadIcon(p, "other") == "" && ReadIcon(store, "other") == "", "other profiles unchanged");
    var other=new Installation(tmp,"27.7.9");
    Check(inst.Instance!=other.Instance && inst.ProfileKey!=other.ProfileKey,"version isolation");
    Reject(()=>other.CheckVersion(m));
    var state=Downloads.Hash(inst.StatePath);
    var profile=Downloads.Hash(p);
    var staged=Path.Combine(tmp,"update");
    File.WriteAllText(staged,"simulated update");
    Reject(()=>new FileTransaction(inst).Apply(m,[new(p,staged,profile),new(inst.StatePath,staged,state)],
        afterWrite:i=>{if(i==0)throw new IOException("simulated fault");}));
    Check(Downloads.Hash(p)==profile && Downloads.Hash(inst.StatePath)==state && inst.Healthy(m),"rollback");
    Reject(()=>new FileTransaction(inst).Apply(m,[new(save,staged)]));
    var mod=inst.Target(m.Files.Single(f=>f.Role=="sayit"),m);
    File.Delete(mod);
    await install.Install(inst,m);
    Check(inst.Healthy(m) && fake.Hits==files.Count+1,"missing file repaired");
    File.WriteAllText(mod,"manual change");
    bool rejected=false;
    try { await install.Install(inst,m); } catch(IOException) { rejected=true; }
    Check(rejected && File.ReadAllText(mod)=="manual change","foreign file preserved");
    Console.WriteLine("PASS bundle, install, update, profile retention, rollback, version isolation, repair, tamper checks");
} finally { Directory.Delete(tmp,true); }

static string ReadIcon(string path, string key) =>
    JsonNode.Parse(File.ReadAllText(path))?["profiles"]?[key]?["icon"]?.GetValue<string>() ?? "";
static void SetIcon(string path, string key, string icon) {
    var doc = JsonNode.Parse(File.ReadAllText(path))!;
    doc["profiles"]![key]!["icon"] = icon;
    File.WriteAllText(path, doc.ToJsonString());
}

static Installation Prepare(string dir,ReleaseManifest m) {
    var inst=new Installation(dir,m.MinecraftVersion);
    var ver=Path.Combine(dir,"versions",m.MinecraftVersion,m.MinecraftVersion);
    Directory.CreateDirectory(Path.GetDirectoryName(ver)!);
    File.WriteAllText(ver+".json",JsonSerializer.Serialize(new { id=m.MinecraftVersion,javaVersion=new {majorVersion=m.JavaVersion}}));
    File.WriteAllText(ver+".jar","test fixture");
    File.WriteAllText(Path.Combine(dir,"launcher_profiles.json"),"""{"profiles":{"other":{"name":"기존 월드"}}}""");
    return inst;
}
sealed class PayloadSource(Dictionary<string,string> files) : HttpMessageHandler {
    public int Hits;
    protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage req,CancellationToken ct) {
        Hits++;
        string path=files[req.RequestUri!.AbsoluteUri];
        return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK){ Content=new StreamContent(File.OpenRead(path)) });
    }
}
