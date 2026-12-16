using System.Globalization;
using System.Net;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace SensorFree;

/// <summary>Español / English.</summary>
public static class L
{
    public static bool English;

    public static void Set(string language) => English = language == "en" ||
        (language != "es" && CultureInfo.CurrentUICulture.TwoLetterISOLanguageName != "es");

    public static string t(string es, string en) => English ? en : es;

    public static string Version => Application.ProductVersion.Split('+')[0];

    public const int TermsVersion = 5;
    public const string DonateUrl = "https://ko-fi.com/M3U52CHAYW";
    public static string Legal => t(
        "1. SensorFree NO es un producto sanitario ni una aplicación médica. Ninguna autoridad sanitaria la ha evaluado ni aprobado.\n\n2. No la uses para diagnosticar ni para decidir insulina, comida o medicamentos. Confirma con la app oficial o un glucómetro y consulta a tu médico.\n\n3. Los datos pueden ser erróneos, llegar tarde o no llegar, y las alertas pueden fallar. No dependas de ella para tu seguridad y mantén las alarmas oficiales. En una emergencia llama a los servicios de emergencia.\n\n4. La usas bajo tu propia responsabilidad y riesgo.\n\n5. Se entrega TAL CUAL, sin garantías. En la máxima medida permitida por la ley, los autores y colaboradores no responden de lesiones, muerte, daños, pérdida de datos ni bloqueo de cuentas derivados de usarla o de no poder usarla.\n\n6. No está afiliada ni respaldada por Abbott ni por Dexcom. FreeStyle, Libre, LibreLink y LibreLinkUp son marcas de Abbott; Dexcom es marca de Dexcom, Inc.; Nightscout, Tidepool, xDrip+, Juggluco y Gadgetbridge son proyectos o marcas de terceros independientes, Huawei es marca de Huawei Technologies (SensorFree no está afiliada a Huawei) y Health Connect es de Google. Gadgetbridge es una app aparte que instalas tú; SensorFree solo lee el archivo que ella exporta. Las mediciones de Health Connect (pulso, presión, oxígeno, temperatura, peso) solo se muestran: la app no las interpreta ni da alertas médicas. Usa interfaces no oficiales que pueden ir contra los términos de esas empresas.\n\n7. Cada empresa (Abbott, Dexcom, Tidepool, Google y otras) decide por su cuenta cómo y cuándo permite el acceso a sus datos, y puede cambiarlo o cerrarlo en cualquier momento y sin avisar. SensorFree usa esos accesos tal como existen hoy, no controla a esas empresas y por eso NO garantiza que la conexión funcione, ni que siga funcionando. Si una empresa cambia su método de acceso, la app puede mostrar datos con retraso, dejar de mostrarlos o dejar de funcionar hasta que se publique una actualización, y esa actualización puede no llegar. No dependas solo de SensorFree: usa siempre la app oficial de tu sensor.\n\n8. Usa solo tu cuenta, o datos que su titular te haya autorizado a ver.\n\nSi no estás de acuerdo, no uses la app.",
        "1. SensorFree is NOT a medical device or a medical application. No health authority has reviewed or approved it.\n\n2. Do not use it to diagnose or to decide on insulin, food or medication. Confirm with the official app or a glucose meter and talk to your doctor.\n\n3. Readings can be wrong, late or missing, and alerts can fail. Do not rely on it for your safety and keep the official alarms on. In an emergency call emergency services.\n\n4. You use it at your own risk and responsibility.\n\n5. It is provided AS IS, without warranty. To the fullest extent permitted by law, the authors and contributors are not liable for injury, death, damages, data loss or account suspension arising from using it or being unable to use it.\n\n6. It is not affiliated with or endorsed by Abbott or Dexcom. FreeStyle, Libre, LibreLink and LibreLinkUp are Abbott trademarks; Dexcom is a trademark of Dexcom, Inc.; Nightscout, Tidepool, xDrip+, Juggluco and Gadgetbridge are independent third-party projects or trademarks, Huawei is a trademark of Huawei Technologies (SensorFree is not affiliated with Huawei) and Health Connect belongs to Google. Gadgetbridge is a separate app that you install yourself; SensorFree only reads the file it exports. Health Connect measurements (heart rate, blood pressure, oxygen, temperature, weight) are only displayed: the app does not interpret them or raise medical alerts. It uses unofficial interfaces that may breach those companies' terms.\n\n7. Each company (Abbott, Dexcom, Tidepool, Google and others) decides on its own how and when it allows access to its data, and may change or shut it down at any time without notice. SensorFree uses those accesses as they exist today, does not control those companies, and therefore does NOT guarantee that the connection works or that it will keep working. If a company changes its access method, the app may show data late, stop showing it or stop working until an update is released, and that update may never come. Do not rely on SensorFree alone: always use the official app of your sensor.\n\n8. Use only your own account, or data its owner has authorised you to see.\n\nIf you do not agree, do not use the app.");
}

/// <summary>Una lectura. El valor siempre se guarda en mg/dL.</summary>
public sealed record Reading(int Mgdl, DateTime TimeUtc, int Trend = 0)
{
    public string Arrow => Trend switch { 1 => "↓", 2 => "↘", 3 => "→", 4 => "↗", 5 => "↑", _ => "" };
    public int AgeMinutes(DateTime nowUtc) => (int)Math.Max(0, (nowUtc - TimeUtc).TotalMinutes);
}

public sealed record Snapshot(Reading Current, IReadOnlyList<Reading> History, string Patient, DateTime? SensorStartUtc = null);

public enum Level { Stale, UrgentLow, Low, InRange, High }

public sealed class Settings
{
    /// <summary>libre, dexcom o nightscout. En "Email" va el correo, el usuario de Dexcom o la dirección de Nightscout.</summary>
    public string Source { get; set; } = Sources.Libre;
    public bool DexcomOutsideUs { get; set; }
    public string Email { get; set; } = "";
    public string ProtectedPassword { get; set; } = "";
    public bool Mmol { get; set; }
    public string Language { get; set; } = "auto";
    public int AcceptedTerms { get; set; }
    public int UrgentLow { get; set; } = 55;
    public int Low { get; set; } = 70;
    public int High { get; set; } = 180;
    public int StaleMinutes { get; set; } = 15;
    public int RepeatMinutes { get; set; } = 15;
    public bool Alerts { get; set; } = true;
    public bool Sound { get; set; } = true;
    public bool Widget { get; set; } = true;
    public int WidgetX { get; set; } = int.MinValue;
    public int WidgetY { get; set; } = int.MinValue;
    public bool Demo { get; set; }
    public bool CheckUpdates { get; set; } = true;
    public bool ChangeAlerts { get; set; } = true;
    public int ChangeDelta { get; set; } = 15;
    public string ApiVersion { get; set; } = "4.17.0";

    /// <summary>Teléfono emparejado: código cifrado, última dirección y la fuente de glucosa que había antes.</summary>
    public string ProtectedPhoneCode { get; set; } = "";
    public string PhoneAddress { get; set; } = "";
    public string PreviousSource { get; set; } = Sources.Libre;

    /// <summary>Clave del historial: no mezcla fuentes distintas con el mismo nombre de cuenta.</summary>
    // El teléfono con cuenta de respaldo comparte el historial de esa cuenta.
    public string HistoryKey => KeyFor(Source != Sources.Phone ? Source : Email.Length == 0 ? Sources.Phone : PreviousSource);
    string KeyFor(string source) => source == Sources.Libre ? Email : source == Sources.Phone ? Sources.Phone : source + ":" + Email;

    public static string Folder => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "SensorFree");
    static string FilePath => Path.Combine(Folder, "settings.json");

    /// <summary>Copia los datos de la app anterior (se llamaba Glucofree) si todavía no hay datos nuevos.</summary>
    public static bool MigrateFrom(string oldFolder, string newFolder)
    {
        if (!Directory.Exists(oldFolder) || Directory.Exists(newFolder)) return false;
        try
        {
            Directory.CreateDirectory(newFolder);
            foreach (var file in Directory.GetFiles(oldFolder))
                File.Copy(file, Path.Combine(newFolder, Path.GetFileName(file)));
            return true;
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            try { Directory.Delete(newFolder, true); } catch (Exception) { }
            return false;
        }
    }

    public static void MigrateOldData()
    {
        var old = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Glucofree");
        if (MigrateFrom(old, Folder))
            try { Directory.Delete(old, true); } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
    }

    public static Settings Load()
    {
        try { return JsonSerializer.Deserialize<Settings>(File.ReadAllText(FilePath)) ?? new(); }
        catch (Exception e) when (e is IOException or JsonException or UnauthorizedAccessException) { return new(); }
    }

    public void Save()
    {
        Directory.CreateDirectory(Folder);
        File.WriteAllText(FilePath, JsonSerializer.Serialize(this, new JsonSerializerOptions { WriteIndented = true }));
    }

    // La contraseña se cifra con DPAPI: solo tu usuario de Windows puede leerla.
    public void SetPassword(string plain) => ProtectedPassword = Protect(plain);
    public string GetPassword() => Unprotect(ProtectedPassword);
    public void SetPhoneCode(string plain) => ProtectedPhoneCode = Protect(plain);
    public string GetPhoneCode() => Unprotect(ProtectedPhoneCode);

    static string Protect(string plain) => plain.Length == 0 ? "" :
        Convert.ToBase64String(ProtectedData.Protect(Encoding.UTF8.GetBytes(plain), null, DataProtectionScope.CurrentUser));

    static string Unprotect(string stored)
    {
        try
        {
            return stored.Length == 0 ? "" : Encoding.UTF8.GetString(ProtectedData.Unprotect(
                Convert.FromBase64String(stored), null, DataProtectionScope.CurrentUser));
        }
        catch (Exception e) when (e is CryptographicException or FormatException) { return ""; }
    }

    public Level LevelOf(Reading r, DateTime nowUtc) =>
        r.AgeMinutes(nowUtc) >= StaleMinutes ? Level.Stale :
        r.Mgdl <= UrgentLow ? Level.UrgentLow :
        r.Mgdl < Low ? Level.Low :
        r.Mgdl > High ? Level.High : Level.InRange;

    public string Format(int mgdl) => Mmol
        ? (mgdl / 18.0182).ToString("0.0", CultureInfo.InvariantCulture)
        : mgdl.ToString(CultureInfo.InvariantCulture);

    public string Unit => Mmol ? "mmol/L" : "mg/dL";
}

/// <summary>Decide cuándo avisar: al entrar en una zona mala y luego cada RepeatMinutes.</summary>
public sealed class AlertPolicy
{
    Level _last = Level.InRange;
    DateTime _lastAlert = DateTime.MinValue;
    DateTime _snoozedUntil = DateTime.MinValue;

    public void Snooze(DateTime nowUtc, TimeSpan span) => _snoozedUntil = nowUtc + span;
    public bool IsSnoozed(DateTime nowUtc) => nowUtc < _snoozedUntil;

    public bool ShouldAlert(Level level, Settings s, DateTime nowUtc)
    {
        if (level == Level.InRange) { _last = level; return false; }
        // Una bajada urgente rompe el silencio si antes no lo era.
        bool worse = level == Level.UrgentLow && _last != Level.UrgentLow;
        if (!s.Alerts || (nowUtc < _snoozedUntil && !worse)) { _last = level; return false; }
        bool due = level != _last || nowUtc - _lastAlert >= TimeSpan.FromMinutes(s.RepeatMinutes);
        _last = level;
        if (due) _lastAlert = nowUtc;
        return due;
    }
}

/// <summary>Avisa cuando el valor cambia más de delta mg/dL desde el último aviso, hacia arriba o abajo.</summary>
public sealed class ChangeNotifier
{
    int? _sent;

    /// <summary>Devuelve el cambio (0 la primera vez) o null si no toca avisar.</summary>
    public int? Change(int mgdl, int delta)
    {
        if (_sent is { } previous && Math.Abs(mgdl - previous) <= delta) return null;
        int change = _sent is { } last ? mgdl - last : 0;
        _sent = mgdl;
        return change;
    }
}

public interface IGlucoseSource
{
    Task<Snapshot> FetchAsync(CancellationToken ct = default);
}

public sealed class LluException(string message, TimeSpan? retryAfter = null) : Exception(message)
{
    public TimeSpan? RetryAfter { get; } = retryAfter;
}

/// <summary>Cliente de la API (no oficial) de LibreLinkUp.</summary>
public sealed class LibreLinkUpClient(string email, string password, string apiVersion, HttpMessageHandler? handler = null)
    : IGlucoseSource
{
    readonly HttpClient _http = new(handler ?? new HttpClientHandler { AutomaticDecompression = DecompressionMethods.All })
    { Timeout = TimeSpan.FromSeconds(30) };
    string _host = "https://api.libreview.io";
    string? _token, _accountId;
    DateTime _expires;
    DateTime _nextLogbook;
    List<Reading> _logbook = [];

    async Task<JsonElement> SendAsync(HttpMethod method, string path, object? body, CancellationToken ct)
    {
        using var req = new HttpRequestMessage(method, _host + path);
        req.Headers.Add("product", "llu.android");
        req.Headers.Add("version", apiVersion);
        req.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("application/json"));
        req.Headers.UserAgent.ParseAdd("okhttp/4.9.0");
        if (_token is not null)
        {
            req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", _token);
            req.Headers.Add("Account-Id", _accountId);
        }
        if (body is not null) req.Content = JsonContent.Create(body);

        using var res = await _http.SendAsync(req, ct);
        if (res.StatusCode == HttpStatusCode.Unauthorized) { _token = null; throw new LluException(L.t("La sesión caducó; reintentando.", "Session expired; retrying.")); }
        if (res.StatusCode == HttpStatusCode.TooManyRequests || (int)res.StatusCode == 430)
            throw new LluException(L.t("Abbott limitó las peticiones. Esperando.", "Abbott is rate limiting requests. Waiting."), res.Headers.RetryAfter?.Delta ?? TimeSpan.FromMinutes(10));
        if (!res.IsSuccessStatusCode)
            throw new LluException(L.t($"El servidor respondió {(int)res.StatusCode}.", $"The server answered {(int)res.StatusCode}."), TimeSpan.FromMinutes(5));

        using var doc = JsonDocument.Parse(await res.Content.ReadAsStringAsync(ct));
        return doc.RootElement.Clone();
    }

    async Task LoginAsync(CancellationToken ct)
    {
        _token = null;
        for (int attempt = 0; attempt < 2; attempt++)
        {
            var root = await SendAsync(HttpMethod.Post, "/llu/auth/login", new { email, password }, ct);
            int status = root.TryGetProperty("status", out var st) ? st.GetInt32() : -1;
            root.TryGetProperty("data", out var data);
            bool isObject = data.ValueKind == JsonValueKind.Object;

            if (status == 2) throw new LluException(L.t("Correo o contraseña incorrectos.", "Wrong email or password."), TimeSpan.FromHours(1));
            if (status == 4) throw new LluException(L.t("Abre la app LibreLinkUp y acepta los términos pendientes.", "Open the LibreLinkUp app and accept the pending terms."), TimeSpan.FromMinutes(5));
            if (isObject && data.TryGetProperty("redirect", out var rd) && rd.ValueKind == JsonValueKind.True)
            {
                var region = data.GetProperty("region").GetString() ?? "";
                if (region.Length is 0 or > 4 || !region.All(char.IsAsciiLetterOrDigit))
                    throw new LluException(L.t("Región desconocida.", "Unknown region."));
                _host = $"https://api-{region.ToLowerInvariant()}.libreview.io";
                continue;
            }
            if (status != 0 || !isObject || !data.TryGetProperty("authTicket", out var ticket))
                throw new LluException(L.t($"No se pudo iniciar sesión (estado {status}).", $"Could not sign in (status {status})."), TimeSpan.FromMinutes(15));

            var userId = data.GetProperty("user").GetProperty("id").GetString()!;
            _accountId = Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(userId)));
            _token = ticket.GetProperty("token").GetString();
            _expires = DateTimeOffset.FromUnixTimeSeconds(ticket.GetProperty("expires").GetInt64()).UtcDateTime;
            return;
        }
        throw new LluException(L.t("Demasiadas redirecciones de región.", "Too many region redirects."));
    }

    public async Task<Snapshot> FetchAsync(CancellationToken ct = default)
    {
        if (_token is null || DateTime.UtcNow > _expires.AddMinutes(-5)) await LoginAsync(ct);

        var list = (await SendAsync(HttpMethod.Get, "/llu/connections", null, ct)).GetProperty("data");
        if (list.ValueKind != JsonValueKind.Array || list.GetArrayLength() == 0)
            throw new LluException(L.t("Nadie comparte datos con esta cuenta. Invítala desde LibreLink.", "Nobody is sharing data with this account. Invite it from LibreLink."), TimeSpan.FromMinutes(5));

        var id = list[0].GetProperty("patientId").GetString()!;
        var data = (await SendAsync(HttpMethod.Get, $"/llu/connections/{Uri.EscapeDataString(id)}/graph", null, ct)).GetProperty("data");
        var snapshot = ParseGraph(data);
        await RefreshLogbookAsync(id, ct);
        return _logbook.Count == 0 ? snapshot : snapshot with { History = [.. snapshot.History.Concat(_logbook).OrderBy(r => r.TimeUtc)] };
    }

    /// <summary>El registro trae escaneos y alarmas de días anteriores. Es un extra: si falla, se ignora.</summary>
    async Task RefreshLogbookAsync(string id, CancellationToken ct)
    {
        if (DateTime.UtcNow < _nextLogbook) return;
        _nextLogbook = DateTime.UtcNow.AddHours(1);
        try
        {
            var data = (await SendAsync(HttpMethod.Get, $"/llu/connections/{Uri.EscapeDataString(id)}/logbook", null, ct)).GetProperty("data");
            if (data.ValueKind != JsonValueKind.Array) return;
            var list = new List<Reading>();
            foreach (var item in data.EnumerateArray())
                if (ParseReading(item) is { } r) list.Add(r);
            _logbook = list;
        }
        catch (Exception e) when (e is LluException or JsonException or KeyNotFoundException or InvalidOperationException or FormatException) { }
    }

    static DateTime? SensorStart(JsonElement data, JsonElement connection)
    {
        static DateTime? From(JsonElement owner) =>
            owner.ValueKind == JsonValueKind.Object && owner.TryGetProperty("sensor", out var s) && s.ValueKind == JsonValueKind.Object
            && s.TryGetProperty("a", out var a) && a.ValueKind == JsonValueKind.Number && a.TryGetInt64(out var t) && t > 0
                ? DateTimeOffset.FromUnixTimeSeconds(t).UtcDateTime : null;
        if (From(connection) is { } start) return start;
        if (data.TryGetProperty("activeSensors", out var list) && list.ValueKind == JsonValueKind.Array)
            foreach (var item in list.EnumerateArray())
                if (From(item) is { } other) return other;
        return null;
    }

    public static Snapshot ParseGraph(JsonElement data)
    {
        var con = data.GetProperty("connection");
        if (!con.TryGetProperty("glucoseMeasurement", out var m) || m.ValueKind != JsonValueKind.Object)
            throw new LluException(L.t("Todavía no hay ninguna lectura del sensor.", "There is no sensor reading yet."));
        var current = ParseReading(m) ?? throw new LluException(L.t("La lectura llegó incompleta.", "The reading arrived incomplete."));

        var history = new List<Reading>();
        if (data.TryGetProperty("graphData", out var graph) && graph.ValueKind == JsonValueKind.Array)
            foreach (var item in graph.EnumerateArray())
                if (ParseReading(item) is { } r) history.Add(r);
        history.Add(current);
        history.Sort((a, b) => a.TimeUtc.CompareTo(b.TimeUtc));

        string name = con.TryGetProperty("firstName", out var f) ? f.GetString() ?? "" : "";
        return new Snapshot(current, history, name, SensorStart(data, con));
    }

    static Reading? ParseReading(JsonElement e)
    {
        if (!e.TryGetProperty("ValueInMgPerDl", out var v) || !e.TryGetProperty("FactoryTimestamp", out var t)) return null;
        // FactoryTimestamp viene en UTC, formato estadounidense.
        if (!DateTime.TryParse(t.GetString(), CultureInfo.GetCultureInfo("en-US"),
                DateTimeStyles.AssumeUniversal | DateTimeStyles.AdjustToUniversal, out var time)) return null;
        int trend = e.TryGetProperty("TrendArrow", out var a) && a.ValueKind == JsonValueKind.Number ? a.GetInt32() : 0;
        return new Reading((int)Math.Round(v.GetDouble()), time, trend);
    }
}

/// <summary>Datos inventados para probar la app sin cuenta.</summary>
public sealed class DemoSource : IGlucoseSource
{
    static int Value(DateTime t)
    {
        double h = t.Ticks / (double)TimeSpan.TicksPerHour;
        return (int)(132 + 52 * Math.Sin(h * 2.1) + 18 * Math.Sin(h * 0.27) + 12 * Math.Sin(h * 0.031));
    }

    public Task<Snapshot> FetchAsync(CancellationToken ct = default)
    {
        var now = DateTime.UtcNow;
        var history = Enumerable.Range(0, 2881).Select(i => now.AddMinutes(-15 * (2880 - i)))
            .Select(t => new Reading(Value(t), t)).ToList();
        int diff = Value(now) - Value(now.AddMinutes(-15));
        int trend = diff > 20 ? 5 : diff > 8 ? 4 : diff < -20 ? 1 : diff < -8 ? 2 : 3;
        var current = new Reading(Value(now), now, trend);
        history[^1] = current;
        return Task.FromResult(new Snapshot(current, history, "Demo", now.AddDays(-5)));
    }
}
