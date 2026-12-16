using System.Globalization;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace SensorFree;

/// <summary>Elige de dónde se leen los datos: LibreLinkUp, Dexcom Share o Nightscout.</summary>
public static class Sources
{
    public const string Libre = "libre", Dexcom = "dexcom", Nightscout = "nightscout", Tidepool = "tidepool", Phone = "phone";

    /// <summary>Null si falta algo para conectar (cuenta o contraseña).</summary>
    public static IGlucoseSource? Create(Settings s, string password, HttpMessageHandler? handler = null)
    {
        if (s.Demo) return new DemoSource();
        // Con el teléfono como fuente, la cuenta de antes queda de respaldo para cuando no responda.
        if (s.Source == Phone) return s.GetPhoneCode() is { Length: > 0 } code
            ? new PhoneSource(code, s.PhoneAddress, Account(s, s.PreviousSource, password, handler), s.StaleMinutes)
            : null;
        return Account(s, s.Source, password, handler);
    }

    static IGlucoseSource? Account(Settings s, string source, string password, HttpMessageHandler? handler)
    {
        if (s.Email.Length == 0) return null;
        return source switch
        {
            Nightscout => new NightscoutClient(s.Email, password, handler),
            Tidepool => password.Length == 0 ? null : new TidepoolClient(s.Email, password, handler),
            Dexcom => password.Length == 0 ? null : new DexcomShareClient(s.Email, password, s.DexcomOutsideUs, handler),
            _ => password.Length == 0 ? null : new LibreLinkUpClient(s.Email, password, s.ApiVersion, handler),
        };
    }

    /// <summary>Flechas de tendencia como las usa la app: 1 ↓ … 5 ↑, 0 si no se sabe.</summary>
    public static int TrendOf(string? name) => name switch
    {
        "DoubleUp" or "SingleUp" => 5,
        "FortyFiveUp" => 4,
        "Flat" => 3,
        "FortyFiveDown" => 2,
        "SingleDown" or "DoubleDown" => 1,
        _ => 0,
    };

    public static HttpClient NewClient(HttpMessageHandler? handler) =>
        new(handler ?? new HttpClientHandler { AutomaticDecompression = DecompressionMethods.All }) { Timeout = TimeSpan.FromSeconds(30) };
}

/// <summary>Un servidor Nightscout: abierto, y recibe datos de muchos sensores (Libre, Dexcom, Medtronic…).</summary>
public sealed class NightscoutClient(string address, string secret, HttpMessageHandler? handler = null) : IGlucoseSource
{
    readonly HttpClient _http = Sources.NewClient(handler);

    // Un token de acceso tiene la forma nombre-16hex; lo demás se trata como API secret.
    static readonly Regex Token = new("^[A-Za-z0-9_]+-[0-9a-f]{16}$", RegexOptions.Compiled);

    public static Uri? BaseOf(string address)
    {
        var text = address.Trim().TrimEnd('/');
        if (text.Length == 0) return null;
        if (!text.Contains("://")) text = "https://" + text;
        return Uri.TryCreate(text, UriKind.Absolute, out var uri) && uri.Scheme is "http" or "https" && uri.Host.Length > 0 ? uri : null;
    }

    public async Task<Snapshot> FetchAsync(CancellationToken ct = default)
    {
        var baseUri = BaseOf(address)
            ?? throw new LluException(L.t("La dirección de Nightscout no es válida.", "The Nightscout address is not valid."), TimeSpan.FromHours(1));
        var url = new UriBuilder(baseUri) { Path = baseUri.AbsolutePath.TrimEnd('/') + "/api/v1/entries/sgv.json", Query = "count=288" };
        using var req = new HttpRequestMessage(HttpMethod.Get, url.Uri);
        req.Headers.Accept.Add(new("application/json"));
        req.Headers.UserAgent.ParseAdd("SensorFree");
        if (secret.Length > 0)
        {
            if (Token.IsMatch(secret)) url.Query = "count=288&token=" + Uri.EscapeDataString(secret);
            else req.Headers.Add("api-secret", Convert.ToHexStringLower(SHA1.HashData(Encoding.UTF8.GetBytes(secret))));
            req.RequestUri = url.Uri;
        }
        using var res = await _http.SendAsync(req, ct);
        if (res.StatusCode is HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden)
            throw new LluException(L.t("Nightscout rechazó el acceso: revisa el secreto o el token.", "Nightscout refused access: check the secret or token."), TimeSpan.FromMinutes(15));
        if (!res.IsSuccessStatusCode)
            throw new LluException(L.t($"El servidor respondió {(int)res.StatusCode}.", $"The server answered {(int)res.StatusCode}."), TimeSpan.FromMinutes(5));
        return Parse(await res.Content.ReadAsStringAsync(ct));
    }

    public static Snapshot Parse(string json)
    {
        JsonElement root;
        try { root = JsonDocument.Parse(json).RootElement; }
        catch (JsonException) { throw new LluException(L.t("Nightscout no devolvió datos válidos.", "Nightscout did not return valid data.")); }
        var list = new List<Reading>();
        if (root.ValueKind == JsonValueKind.Array)
            foreach (var e in root.EnumerateArray())
            {
                if (e.ValueKind != JsonValueKind.Object || !e.TryGetProperty("sgv", out var v) || !v.TryGetDouble(out var mgdl) || mgdl <= 0) continue;
                DateTime? time = null;
                if (e.TryGetProperty("date", out var d) && d.ValueKind == JsonValueKind.Number && d.TryGetInt64(out var ms))
                    time = DateTimeOffset.FromUnixTimeMilliseconds(ms).UtcDateTime;
                else if (e.TryGetProperty("dateString", out var ds) && ds.ValueKind == JsonValueKind.String
                    && DateTimeOffset.TryParse(ds.GetString(), CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var parsed))
                    time = parsed.UtcDateTime;
                if (time is null) continue;
                list.Add(new Reading((int)Math.Round(mgdl), time.Value, Sources.TrendOf(e.TryGetProperty("direction", out var dir) ? dir.GetString() : null)));
            }
        if (list.Count == 0) throw new LluException(L.t("Nightscout todavía no tiene lecturas.", "Nightscout has no readings yet."));
        list.Sort((a, b) => a.TimeUtc.CompareTo(b.TimeUtc));
        return new Snapshot(list[^1], list, "Nightscout");
    }
}

/// <summary>Dexcom Share (interfaz no oficial que usan los seguidores de Dexcom).</summary>
public sealed class DexcomShareClient(string user, string password, bool outsideUs, HttpMessageHandler? handler = null) : IGlucoseSource
{
    // Identificador público de la app de Dexcom Follow que usan todos los clientes de terceros.
    const string AppId = "d89443d2-327c-4a6f-89e5-496bbb0317db";
    readonly HttpClient _http = Sources.NewClient(handler);
    string? _session;

    string Host => outsideUs ? "https://shareous1.dexcom.com" : "https://share2.dexcom.com";

    async Task<(HttpStatusCode Code, string Body)> PostAsync(string path, object? body, CancellationToken ct)
    {
        using var req = new HttpRequestMessage(HttpMethod.Post, Host + "/ShareWebServices/Services/" + path)
        {
            Content = new StringContent(body is null ? "" : JsonSerializer.Serialize(body), Encoding.UTF8, "application/json"),
        };
        req.Headers.UserAgent.ParseAdd("Dexcom Share/3.0.2.11 CFNetwork/672.0.2 Darwin/14.0.0");
        req.Headers.Accept.Add(new("application/json"));
        using var res = await _http.SendAsync(req, ct);
        return (res.StatusCode, await res.Content.ReadAsStringAsync(ct));
    }

    static string? StringOf(string json)
    {
        try { return JsonDocument.Parse(json).RootElement.GetString(); }
        catch (Exception e) when (e is JsonException or InvalidOperationException) { return null; }
    }

    static LluException Failure(HttpStatusCode code, string body)
    {
        if (body.Contains("InvalidPassword") || body.Contains("AccountPasswordInvalid") || body.Contains("AccountNotFound"))
            return new(L.t("Usuario o contraseña de Dexcom incorrectos.", "Wrong Dexcom username or password."), TimeSpan.FromHours(1));
        if (body.Contains("MaxAttempts"))
            return new(L.t("Dexcom bloqueó el acceso por demasiados intentos. Esperando.", "Dexcom blocked access after too many attempts. Waiting."), TimeSpan.FromHours(1));
        return new(L.t($"Dexcom respondió {(int)code}.", $"Dexcom answered {(int)code}."), TimeSpan.FromMinutes(5));
    }

    async Task LoginAsync(CancellationToken ct)
    {
        _session = null;
        var (code, body) = await PostAsync("General/AuthenticatePublisherAccount", new { accountName = user, applicationId = AppId, password }, ct);
        var account = code == HttpStatusCode.OK ? StringOf(body) : null;
        if (string.IsNullOrEmpty(account) || account.StartsWith("0000", StringComparison.Ordinal)) throw Failure(code, body);
        (code, body) = await PostAsync("General/LoginPublisherAccountById", new { accountId = account, applicationId = AppId, password }, ct);
        var session = code == HttpStatusCode.OK ? StringOf(body) : null;
        if (string.IsNullOrEmpty(session) || session.StartsWith("0000", StringComparison.Ordinal)) throw Failure(code, body);
        _session = session;
    }

    public async Task<Snapshot> FetchAsync(CancellationToken ct = default)
    {
        for (int attempt = 0; ; attempt++)
        {
            if (_session is null) await LoginAsync(ct);
            var (code, body) = await PostAsync($"Publisher/ReadPublisherLatestGlucoseValues?sessionId={Uri.EscapeDataString(_session!)}&minutes=1440&maxCount=288", null, ct);
            if (code == HttpStatusCode.OK) return Parse(body);
            // La sesión caduca: se inicia otra una vez antes de rendirse.
            if (attempt == 0 && (body.Contains("SessionNotValid") || body.Contains("SessionIdNotFound"))) { _session = null; continue; }
            throw Failure(code, body);
        }
    }

    static readonly Regex Stamp = new(@"Date\((-?\d+)", RegexOptions.Compiled);

    public static Snapshot Parse(string json)
    {
        JsonElement root;
        try { root = JsonDocument.Parse(json).RootElement; }
        catch (JsonException) { throw new LluException(L.t("Dexcom no devolvió datos válidos.", "Dexcom did not return valid data.")); }
        var list = new List<Reading>();
        if (root.ValueKind == JsonValueKind.Array)
            foreach (var e in root.EnumerateArray())
            {
                if (e.ValueKind != JsonValueKind.Object || !e.TryGetProperty("Value", out var v) || !v.TryGetDouble(out var mgdl) || mgdl <= 0) continue;
                // ST es la hora del sistema en UTC; WT es la hora local sin zona.
                var raw = e.TryGetProperty("ST", out var st) ? st.GetString() : e.TryGetProperty("WT", out var wt) ? wt.GetString() : null;
                if (raw is null || Stamp.Match(raw) is not { Success: true } m || !long.TryParse(m.Groups[1].Value, out var ms)) continue;
                int trend = 0;
                if (e.TryGetProperty("Trend", out var t))
                    trend = t.ValueKind == JsonValueKind.Number
                        ? t.GetInt32() switch { 1 or 2 => 5, 3 => 4, 4 => 3, 5 => 2, 6 or 7 => 1, _ => 0 }
                        : Sources.TrendOf(t.GetString());
                list.Add(new Reading((int)Math.Round(mgdl), DateTimeOffset.FromUnixTimeMilliseconds(ms).UtcDateTime, trend));
            }
        if (list.Count == 0) throw new LluException(L.t("Dexcom todavía no tiene lecturas recientes.", "Dexcom has no recent readings yet."));
        list.Sort((a, b) => a.TimeUtc.CompareTo(b.TimeUtc));
        return new Snapshot(list[^1], list, "Dexcom");
    }
}

/// <summary>Tidepool: reúne datos de bombas y sensores de varias marcas. Los datos llegan con retraso.</summary>
public sealed class TidepoolClient(string email, string password, HttpMessageHandler? handler = null) : IGlucoseSource
{
    readonly HttpClient _http = Sources.NewClient(handler);
    string? _token, _userId;

    async Task LoginAsync(CancellationToken ct)
    {
        _token = _userId = null;
        using var req = new HttpRequestMessage(HttpMethod.Post, "https://api.tidepool.org/auth/login");
        req.Headers.Authorization = new("Basic", Convert.ToBase64String(Encoding.UTF8.GetBytes($"{email}:{password}")));
        req.Content = new StringContent("");
        using var res = await _http.SendAsync(req, ct);
        if (res.StatusCode is HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden)
            throw new LluException(L.t("Correo o contraseña de Tidepool incorrectos.", "Wrong Tidepool email or password."), TimeSpan.FromHours(1));
        if (!res.IsSuccessStatusCode)
            throw new LluException(L.t($"Tidepool respondió {(int)res.StatusCode}.", $"Tidepool answered {(int)res.StatusCode}."), TimeSpan.FromMinutes(5));
        var token = res.Headers.TryGetValues("x-tidepool-session-token", out var v) ? v.FirstOrDefault() : null;
        string? id = null;
        try { id = JsonDocument.Parse(await res.Content.ReadAsStringAsync(ct)).RootElement.GetProperty("userid").GetString(); } catch { }
        if (string.IsNullOrEmpty(token) || string.IsNullOrEmpty(id))
            throw new LluException(L.t("Tidepool no devolvió una sesión válida.", "Tidepool did not return a valid session."), TimeSpan.FromMinutes(15));
        _token = token;
        _userId = id;
    }

    public async Task<Snapshot> FetchAsync(CancellationToken ct = default)
    {
        for (int attempt = 0; ; attempt++)
        {
            if (_token is null) await LoginAsync(ct);
            var now = DateTime.UtcNow;
            string Iso(DateTime t) => t.ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'", CultureInfo.InvariantCulture);
            using var req = new HttpRequestMessage(HttpMethod.Get, $"https://api.tidepool.org/data/{_userId}?type=cbg&startDate={Iso(now.AddDays(-1))}&endDate={Iso(now)}");
            req.Headers.Add("x-tidepool-session-token", _token);
            using var res = await _http.SendAsync(req, ct);
            if (res.StatusCode == HttpStatusCode.Unauthorized && attempt == 0) { _token = null; continue; }
            if (!res.IsSuccessStatusCode)
                throw new LluException(L.t($"Tidepool respondió {(int)res.StatusCode}.", $"Tidepool answered {(int)res.StatusCode}."), TimeSpan.FromMinutes(5));
            return Parse(await res.Content.ReadAsStringAsync(ct));
        }
    }

    public static Snapshot Parse(string json)
    {
        JsonElement root;
        try { root = JsonDocument.Parse(json).RootElement; }
        catch (JsonException) { throw new LluException(L.t("Tidepool no devolvió datos válidos.", "Tidepool did not return valid data.")); }
        var list = new List<Reading>();
        if (root.ValueKind == JsonValueKind.Array)
            foreach (var e in root.EnumerateArray())
            {
                if (e.ValueKind != JsonValueKind.Object || !e.TryGetProperty("value", out var v) || !v.TryGetDouble(out var value) || value <= 0) continue;
                // Tidepool guarda siempre mmol/L.
                var mgdl = e.TryGetProperty("units", out var u) && u.GetString() == "mg/dL" ? value : value * 18.01559;
                if (!e.TryGetProperty("time", out var t) || !DateTimeOffset.TryParse(t.GetString(), CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var time)) continue;
                list.Add(new Reading((int)Math.Round(mgdl), time.UtcDateTime));
            }
        if (list.Count == 0) throw new LluException(L.t("Tidepool no tiene lecturas del último día.", "Tidepool has no readings from the last day."));
        list.Sort((a, b) => a.TimeUtc.CompareTo(b.TimeUtc));
        // Sin flecha propia: se calcula con la variación de los últimos 15 min.
        var last = list[^1];
        var before = list.LastOrDefault(r => (last.TimeUtc - r.TimeUtc).TotalMinutes >= 10);
        int trend = 0;
        if (before is not null)
        {
            var d = (last.Mgdl - before.Mgdl) * 15.0 / (last.TimeUtc - before.TimeUtc).TotalMinutes;
            trend = d <= -45 ? 1 : d <= -15 ? 2 : d < 15 ? 3 : d < 45 ? 4 : 5;
        }
        list[^1] = last with { Trend = trend };
        return new Snapshot(list[^1], list, "Tidepool");
    }
}
