using System.Diagnostics;
using System.Security.Cryptography;
using System.Text.Json;

namespace SensorFree;

public sealed record Update(Version Version, string Url, string Sha256);

/// <summary>Busca versiones nuevas en las publicaciones de GitHub. Solo instala si el usuario lo acepta.</summary>
public static class Updater
{
    const string Releases = "https://api.github.com/repos/Izak1904/sensorfree/releases?per_page=10";
    const string DownloadPrefix = "https://github.com/Izak1904/sensorfree/releases/download/";
    static readonly HttpClient Http = Create();

    static HttpClient Create()
    {
        var http = new HttpClient { Timeout = TimeSpan.FromMinutes(10) };
        http.DefaultRequestHeaders.UserAgent.ParseAdd("SensorFree");
        return http;
    }

    public static Version? ParseTag(string tag) =>
        Version.TryParse(tag.TrimStart('v').Split('-')[0], out var v) ? v : null;

    /// <summary>La versión más nueva que la actual que traiga el archivo pedido y su huella.</summary>
    public static Update? Pick(string json, string asset, Version current)
    {
        using var doc = JsonDocument.Parse(json);
        Update? best = null;
        foreach (var release in doc.RootElement.EnumerateArray())
        {
            if (release.GetProperty("draft").GetBoolean()) continue;
            if (ParseTag(release.GetProperty("tag_name").GetString() ?? "") is not { } version || version <= (best?.Version ?? current)) continue;
            foreach (var file in release.GetProperty("assets").EnumerateArray())
            {
                if (file.GetProperty("name").GetString() != asset) continue;
                var url = file.GetProperty("browser_download_url").GetString() ?? "";
                var digest = file.TryGetProperty("digest", out var d) && d.ValueKind == JsonValueKind.String ? d.GetString()! : "";
                if (url.StartsWith(DownloadPrefix, StringComparison.Ordinal) && digest.StartsWith("sha256:", StringComparison.Ordinal))
                    best = new Update(version, url, digest[7..]);
            }
        }
        return best;
    }

    public static async Task<Update?> CheckAsync() =>
        Pick(await Http.GetStringAsync(Releases), "SensorFree.exe", Version.Parse(L.Version));

    /// <summary>Descarga, comprueba la huella y abre el instalador, que cierra y sustituye esta copia.</summary>
    public static async Task InstallAsync(Update update, IProgress<int>? progress = null)
    {
        using var response = await Http.GetAsync(update.Url, HttpCompletionOption.ResponseHeadersRead);
        response.EnsureSuccessStatusCode();
        var total = response.Content.Headers.ContentLength ?? 0;
        using var memory = new MemoryStream();
        await using (var input = await response.Content.ReadAsStreamAsync())
        {
            var buffer = new byte[81920];
            int read, last = 0;
            while ((read = await input.ReadAsync(buffer)) > 0)
            {
                memory.Write(buffer, 0, read);
                if (total <= 0) continue;
                int percent = (int)(memory.Length * 100 / total);
                if (percent != last) progress?.Report(last = percent);
            }
        }
        var bytes = memory.ToArray();
        if (!Convert.ToHexString(SHA256.HashData(bytes)).Equals(update.Sha256, StringComparison.OrdinalIgnoreCase))
            throw new InvalidDataException(L.t("El archivo descargado no coincide con el publicado.", "The downloaded file does not match the published one."));
        var folder = Directory.CreateTempSubdirectory("sensorfree-update-").FullName;
        var file = Path.Combine(folder, "SensorFree.exe");
        await File.WriteAllBytesAsync(file, bytes);
        Process.Start(new ProcessStartInfo(file) { UseShellExecute = true });
    }
}
