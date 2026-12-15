// Pruebas contra un servidor LibreLinkUp simulado. Ejecutar: dotnet run --project windows/Tests
using System.Net;
using System.Security.Cryptography;
using System.Text;
using SensorFree;

int failures = 0;
void Check(string name, bool ok)
{
    Console.WriteLine($"{(ok ? "OK  " : "FALLA")} {name}");
    if (!ok) failures++;
}

var fake = new FakeServer();
var client = new LibreLinkUpClient("a@b.c", "x", "4.17.0", fake);
var snap = await client.FetchAsync();
Check("sigue la redirección de región", fake.Hosts[1] == "api-eu.libreview.io");
Check("Account-Id es SHA-256 del id", fake.AccountId == Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes("user-1"))));
Check("lee valor y tendencia", snap.Current is { Mgdl: 105, Trend: 3 });
Check("FactoryTimestamp es UTC", snap.Current.TimeUtc == new DateTime(2026, 12, 14, 13, 5, 0, DateTimeKind.Utc));
Check("historial ordenado", snap.History.Count == 2 && snap.History[0].Mgdl == 98);
// Migración desde la app anterior (Glucofree): copia los datos una sola vez y no pisa los nuevos.
var tmp = Path.Combine(Path.GetTempPath(), "sf-migracion-" + Guid.NewGuid().ToString("N"));
var oldDir = Path.Combine(tmp, "viejo"); var newDir = Path.Combine(tmp, "nuevo");
Directory.CreateDirectory(oldDir);
File.WriteAllText(Path.Combine(oldDir, "settings.json"), "{\"Email\":\"a@b.c\"}");
File.WriteAllText(Path.Combine(oldDir, "history-x.csv"), "1,2");
Check("migra la configuración y el historial", Settings.MigrateFrom(oldDir, newDir)
    && File.ReadAllText(Path.Combine(newDir, "settings.json")).Contains("a@b.c") && File.Exists(Path.Combine(newDir, "history-x.csv")));
File.WriteAllText(Path.Combine(newDir, "settings.json"), "{\"Email\":\"nuevo@b.c\"}");
Check("no pisa los datos nuevos", !Settings.MigrateFrom(oldDir, newDir) && File.ReadAllText(Path.Combine(newDir, "settings.json")).Contains("nuevo@b.c"));
Check("sin datos viejos no hace nada", !Settings.MigrateFrom(Path.Combine(tmp, "no-existe"), Path.Combine(tmp, "otro")));
Directory.Delete(tmp, true);
await client.FetchAsync();
Check("reutiliza el token", fake.Logins == 2);

var s = new Settings();
var now = DateTime.UtcNow;
Check("niveles", s.LevelOf(new(55, now), now) == Level.UrgentLow && s.LevelOf(new(69, now), now) == Level.Low
    && s.LevelOf(new(70, now), now) == Level.InRange && s.LevelOf(new(181, now), now) == Level.High);
Check("lectura vieja no se trata como actual", s.LevelOf(new(105, now.AddMinutes(-20)), now) == Level.Stale);

var policy = new AlertPolicy();
Check("avisa al bajar", policy.ShouldAlert(Level.Low, s, now));
Check("no repite enseguida", !policy.ShouldAlert(Level.Low, s, now.AddMinutes(1)));
Check("repite tras el intervalo", policy.ShouldAlert(Level.Low, s, now.AddMinutes(16)));
policy.Snooze(now.AddMinutes(16), TimeSpan.FromMinutes(30));
Check("respeta el silencio", !policy.ShouldAlert(Level.Low, s, now.AddMinutes(32)));
Check("muy baja rompe el silencio", policy.ShouldAlert(Level.UrgentLow, s, now.AddMinutes(33)));

s.SetPassword("secreta");
Check("contraseña cifrada y recuperable", s.GetPassword() == "secreta" && !s.ProtectedPassword.Contains("secreta"));
s.Mmol = true;
Check("mmol/L", s.Format(180) == "10.0");

var file = Path.Combine(Path.GetTempPath(), "sensorfree-test.csv");
File.Delete(file);
var baseTime = DateTimeOffset.FromUnixTimeSeconds(DateTimeOffset.UtcNow.AddHours(-5).ToUnixTimeSeconds() / 900 * 900).UtcDateTime;
// Cuatro tramos en rango, dos bajos seguidos, uno muy alto.
int[] sample = [100, 100, 100, 100, 60, 60, 300];
var readings = sample.Select((v, i) => new Reading(v, baseTime.AddMinutes(15 * i))).ToList();
var store = new HistoryStore(file);
store.Add(readings);
store.Add(readings);
var reloaded = new HistoryStore(file).Between(DateTime.MinValue, DateTime.MaxValue);
Check("el historial persiste sin duplicados", reloaded.Count == 7 && File.ReadAllLines(file).Length == 7);
var st = Stats.Compute(reloaded, 1)!;
Check("promedio y extremos", Math.Abs(st.Mean - 820 / 7.0) < 0.01 && st.Min == 60 && st.Max == 300);
Check("tiempo en rango", Math.Abs(st.InRange - 4 / 7.0) < 0.001 && Math.Abs(st.Low - 2 / 7.0) < 0.001 && Math.Abs(st.VeryHigh - 1 / 7.0) < 0.001);
Check("episodios", st.Lows is { Count: 1, LongestMinutes: 30 } && st.Highs is { Count: 1, LongestMinutes: 15 });
Check("sin datos no hay estadísticas", Stats.Compute([], 7) is null);
File.Delete(file);

var risk = Analysis.Risk([112.5]);
Check("riesgo nulo en 112.5 mg/dL", risk.Lbgi < 0.01 && risk.Hbgi < 0.01);
Check("GRI", Math.Abs(Analysis.Gri(0.01, 0.02, 0.05, 0.10) - 23.8) < 0.001);
var analysis = Analysis.Compute(readings, [], 1, new Settings())!;
Check("análisis con observaciones", analysis.Metrics.Count >= 9 && analysis.Insights.Count >= 4);

string Release(string tag, string url, string digest) =>
    $$"""{"draft":false,"tag_name":"{{tag}}","assets":[{"name":"SensorFree.exe","browser_download_url":"{{url}}","digest":"{{digest}}"}]}""";
const string good = "https://github.com/Izak1904/sensorfree/releases/download/x/SensorFree.exe";
var list = "[" + string.Join(",", Release("v1.0.2-beta", good, "sha256:aa"), Release("v1.2.0", good, "sha256:bb"),
    Release("v9.0.0", "https://evil.example/SensorFree.exe", "sha256:cc"), Release("v8.0.0", good, "")) + "]";
var update = Updater.Pick(list, "SensorFree.exe", new Version(1, 1, 0));
Check("elige la versión nueva y segura", update is { Sha256: "bb" } && update.Version == new Version(1, 2, 0));
Check("sin novedades no ofrece nada", Updater.Pick(list, "SensorFree.exe", new Version(1, 2, 0)) is null);

var changes = new ChangeNotifier();
Check("avisa por cambios hacia arriba y abajo", changes.Change(100, 15) == 0 && changes.Change(115, 15) is null
    && changes.Change(116, 15) == 16 && changes.Change(132, 15) == 16 && changes.Change(125, 15) is null && changes.Change(115, 15) == -17);

// Ninguna estadística se queda sin explicación, en ninguno de los dos idiomas.
var month = (await new DemoSource().FetchAsync()).History;
var split = DateTime.UtcNow.AddDays(-14);
foreach (var language in new[] { "es", "en" })
{
    L.Set(language);
    var report = Analysis.Compute(month.Where(r => r.TimeUtc >= split).ToList(), month.Where(r => r.TimeUtc < split).ToList(), 14, new Settings())!;
    var missing = report.Metrics.Select(m => m.Name).Where(n => Glossary.Explain(n) is null).ToList();
    Check($"explicaciones ({language}): {report.Metrics.Count} índices {string.Join(", ", missing)}", report.Metrics.Count >= 18 && missing.Count == 0);
}
L.Set("es");
Check("la explicación más específica gana", Glossary.Explain("Bajadas rápidas") != Glossary.Explain("Baja 54–69")
    && Glossary.Explain("Episodios bajos vs. anterior") != Glossary.Explain("Episodios bajos"));

return failures;

sealed class FakeServer : HttpMessageHandler
{
    public List<string> Hosts = [];
    public int Logins;
    public string AccountId = "";

    protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage req, CancellationToken ct)
    {
        Hosts.Add(req.RequestUri!.Host);
        var path = req.RequestUri.AbsolutePath;
        if (req.Headers.TryGetValues("Account-Id", out var id)) AccountId = id.First();
        string json;
        if (path.EndsWith("/login"))
        {
            Logins++;
            json = Logins == 1
                ? """{"status":0,"data":{"redirect":true,"region":"eu"}}"""
                : """{"status":0,"data":{"user":{"id":"user-1"},"authTicket":{"token":"t","expires":4102444800}}}""";
        }
        else if (path.EndsWith("/connections")) json = """{"status":0,"data":[{"patientId":"p1"}]}""";
        else json = """
            {"status":0,"data":{"connection":{"firstName":"Ana","glucoseMeasurement":{"FactoryTimestamp":"12/14/2026 1:05:00 PM","ValueInMgPerDl":105,"TrendArrow":3}},
             "graphData":[{"FactoryTimestamp":"12/14/2026 12:50:00 PM","ValueInMgPerDl":98}]}}
            """;
        return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(json) });
    }
}
