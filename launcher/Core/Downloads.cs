using System.Net;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace SayIt.Core;

public static class NetworkPolicy
{
    public static Uri Validate(string address, bool redirect = false)
    {
        if (!Uri.TryCreate(address, UriKind.Absolute, out var u) || u.Scheme != "https" || !u.IsDefaultPort ||
            u.UserInfo.Length != 0 || u.Fragment.Length != 0 ||
            !(u.Host is "github.com" or "api.github.com" or "maven.fabricmc.net" or "alphacephei.com" ||
              (redirect && u.Host is "release-assets.githubusercontent.com" or "objects.githubusercontent.com")))
            throw new InvalidDataException("허용되지 않은 다운로드 주소입니다.");
        if (!redirect && u.Query.Length > 0 && u.Host != "api.github.com") throw new InvalidDataException("잘못된 다운로드 주소입니다.");
        return u;
    }
}

public sealed class Downloads : IDisposable
{
    private readonly HttpClient http;
    public Downloads(HttpMessageHandler? handler = null)
    {
        http = new HttpClient(handler ?? new HttpClientHandler { AllowAutoRedirect = false });
        http.Timeout = TimeSpan.FromMinutes(5);
        http.DefaultRequestHeaders.UserAgent.ParseAdd("SayIt-Launcher/1.0.0");
    }
    private async Task<HttpResponseMessage> Get(string url, CancellationToken ct)
    {
        var uri = NetworkPolicy.Validate(url);
        for (var i = 0; i < 6; i++)
        {
            using var request = new HttpRequestMessage(HttpMethod.Get, uri);
            var response = await http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, ct);
            if ((int)response.StatusCode is >= 300 and < 400 && response.Headers.Location is not null)
            {
                var next = response.Headers.Location.IsAbsoluteUri ? response.Headers.Location : new Uri(uri, response.Headers.Location);
                response.Dispose();
                uri = NetworkPolicy.Validate(next.AbsoluteUri, true);
                continue;
            }
            if (!response.IsSuccessStatusCode)
            {
                var code = response.StatusCode;
                var reset = response.Headers.TryGetValues("X-RateLimit-Reset", out var values) ? values.FirstOrDefault() : null;
                response.Dispose();
                if (code is HttpStatusCode.Forbidden or HttpStatusCode.TooManyRequests)
                    throw new HttpRequestException($"GitHub 요청 제한 또는 접근 거부입니다. 잠시 후 다시 조회해 주세요. (HTTP {(int)code}, reset: {reset ?? "미제공"})");
                throw new HttpRequestException($"다운로드 실패 (HTTP {(int)code}). 인터넷 연결과 배포 상태를 확인해 주세요.");
            }
            return response;
        }
        throw new HttpRequestException("다운로드 리디렉션 횟수를 초과했습니다.");
    }
    public async Task<string> Text(string url, CancellationToken ct = default)
    {
        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(ct);
        deadline.CancelAfter(TimeSpan.FromSeconds(60));
        ct = deadline.Token;
        using var response = await Get(url, ct);
        if (response.Content.Headers.ContentLength > 2 * 1024 * 1024) throw new InvalidDataException("배포 정보가 너무 큽니다.");
        await using var input = await response.Content.ReadAsStreamAsync(ct);
        using var memory = new MemoryStream();
        var buffer = new byte[16384];
        int n;
        while ((n = await input.ReadAsync(buffer, ct)) > 0)
        {
            if (memory.Length + n > 2 * 1024 * 1024) throw new InvalidDataException("배포 정보 크기 초과");
            memory.Write(buffer, 0, n);
        }
        return Encoding.UTF8.GetString(memory.ToArray());
    }
    public async Task Download(Payload file, string destination, IProgress<double>? progress = null, CancellationToken ct = default)
    {
        // The Korean model and mod are sizeable. A fixed three-minute wall-clock
        // limit rejects healthy connections under ordinary low download speeds.
        // Keep a generous total budget but separately bound a stalled read.
        var caller = ct;
        using var deadline = CancellationTokenSource.CreateLinkedTokenSource(ct);
        deadline.CancelAfter(TimeSpan.FromMinutes(20));
        ct = deadline.Token;
        SafePaths.NoLinks(destination);
        using var response = await Get(file.Url, ct);
        if (response.Content.Headers.ContentLength is long length && length != file.Size)
            throw new InvalidDataException("다운로드 크기가 배포 정보와 다릅니다.");
        try
        {
            await using (var output = new FileStream(destination, FileMode.CreateNew, FileAccess.Write, FileShare.None))
            await using (var input = await response.Content.ReadAsStreamAsync(ct))
            {
                var buffer = new byte[65536];
                long total = 0;
                int n;
                using var idle = CancellationTokenSource.CreateLinkedTokenSource(ct);
                while (true)
                {
                    idle.CancelAfter(TimeSpan.FromMinutes(2));
                    n = await input.ReadAsync(buffer, idle.Token);
                    idle.CancelAfter(Timeout.InfiniteTimeSpan);
                    if (n == 0) break;
                    total += n;
                    if (total > file.Size) throw new InvalidDataException("다운로드 파일 크기 초과");
                    await output.WriteAsync(buffer.AsMemory(0, n), ct);
                    progress?.Report((double)total / file.Size);
                }
                await output.FlushAsync(ct);
                output.Flush(true);
            }
            Verify(destination, file.Size, file.Sha256);
        }
        catch (OperationCanceledException e) when (!caller.IsCancellationRequested)
        {
            if (File.Exists(destination)) File.Delete(destination);
            throw new IOException($"다운로드 시간 제한 초과: {file.Name}. 연결을 확인한 뒤 다시 시도해 주세요.", e);
        }
        catch { if (File.Exists(destination)) File.Delete(destination); throw; }
    }
    public static string Hash(string path)
    {
        using var input = File.OpenRead(path);
        return Convert.ToHexString(SHA256.HashData(input)).ToLowerInvariant();
    }
    public static void Verify(string path, long size, string hash)
    {
        if (!File.Exists(path) || new FileInfo(path).Length != size || !string.Equals(Hash(path), hash, StringComparison.OrdinalIgnoreCase))
            throw new InvalidDataException("파일 크기 또는 SHA-256 검증 실패: " + Path.GetFileName(path));
    }
    public void Dispose() => http.Dispose();
}

public sealed class ReleaseClient(Downloads downloads)
{
    public sealed record Candidate(string Version,long Build,string Tag,string Url,string Digest)
    {
        public override string ToString() => "Minecraft Java " + Version + "     ·     빌드 " + Build;
    }
    public async Task<List<Candidate>> ListAsync(CancellationToken ct=default)
    {
        var found = new Dictionary<string,Candidate>();
        for(int page=1;page<=10;page++)
        {
            string url=$"https://api.github.com/repos/{ReleaseManifest.Repository}/releases?per_page=30&page={page}";
            using var doc=JsonDocument.Parse(await downloads.Text(url,ct));
            var items=doc.RootElement;
            foreach(var item in items.EnumerateArray())
            {
                if (item.GetProperty("draft").GetBoolean() || item.GetProperty("prerelease").GetBoolean()) continue;
                var tag=item.GetProperty("tag_name").GetString()!;
                var match=Regex.Match(tag,@"^stable-mc([0-9.]+)-([0-9]+)-[a-f0-9]{12}$");
                string mc=match.Groups[1].Value;
                if (!match.Success || !ReleaseManifest.Stable(mc) || !long.TryParse(match.Groups[2].Value,out var build)) continue;
                var assets=item.GetProperty("assets").EnumerateArray().Where(a=>a.GetProperty("state").GetString()=="uploaded").ToArray();
                var names=assets.Select(a=>a.GetProperty("name").GetString()).ToHashSet();
                if(!names.Contains("manifest.json") || !names.Contains($"sayit-{mc}.jar") || !names.Contains("fabric-profile.json") || !names.Contains("SHA256SUMS.txt")) continue;
                foreach (var a in assets)
                {
                    if (a.GetProperty("name").GetString()!="manifest.json" || a.GetProperty("state").GetString()!="uploaded") continue;
                    string address=a.GetProperty("browser_download_url").GetString()!;
                    ReleaseManifest.RequireReleaseUrl(NetworkPolicy.Validate(address),tag,"manifest.json");
                    var digest=a.TryGetProperty("digest",out var d)?d.GetString():null;
                    if (digest==null || !Regex.IsMatch(digest,"^sha256:[a-f0-9]{64}$")) continue;
                    if (!found.TryGetValue(mc,out var old) || build>old.Build)
                        found[mc]=new(mc,build,tag,address,digest[7..]);
                }
            }
            if(items.GetArrayLength()<30) break;
        }
        if (found.Count==0) throw new IOException("검증을 마친 호환 버전을 찾지 못했습니다.");
        return found.Values.OrderByDescending(x=>Version.Parse(x.Version)).ToList();
    }
    public async Task<ReleaseManifest> Fetch(Candidate entry,CancellationToken ct=default)
    {
        string raw=await downloads.Text(entry.Url,ct);
        if (!Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(raw))).Equals(entry.Digest))
            throw new IOException("배포 목록 검증에 실패했습니다.");
        var m=ReleaseManifest.Parse(raw);
        if (m.Channel!="stable" || m.Tag!=entry.Tag || m.BuildNumber!=entry.Build || m.MinecraftVersion!=entry.Version)
            throw new IOException("배포 정보가 선택한 게임 버전과 다릅니다.");
        return m;
    }
}
