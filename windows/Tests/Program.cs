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
// Enlace con el teléfono: misma clave que Android, cifrado y un teléfono simulado.
Check("clave igual que en Android", Convert.ToHexStringLower(PhoneLink.Key("abcd-efgh-2345")) == "5a78aca73b3a63f7f9128ff55f75ab31ec6a199a229a4777ac65789ac7417707");
var phoneListener = new System.Net.Sockets.TcpListener(IPAddress.Loopback, 0);
phoneListener.Start();
var phonePort = ((IPEndPoint)phoneListener.LocalEndpoint).Port;
var phoneKey = PhoneLink.Key("ABCDEFGH2345");
var phone = Task.Run(async () =>
{
    for (int i = 0; i < 2; i++)
    {
        using var c = await phoneListener.AcceptTcpClientAsync();
        var st = c.GetStream();
        var request = await PhoneLink.ReadFrameAsync(st, 256, default);
        try { PhoneLink.Open(phoneKey, request, PhoneLink.Request); }
        catch (CryptographicException) { continue; } // código malo: cierra sin contestar
        var answer = PhoneLink.Seal(phoneKey, Encoding.UTF8.GetBytes("""{"v":1,"demo":false,"glucose":[[1700000060000,110,3],[1700000000000,100,3]],"health":[{"id":"hr","samples":[[1700000000000,72,0]]},{"id":"sleep","samples":[[1700000000000,7.5,0]]}]}"""), PhoneLink.ResponseAad(request));
        await st.WriteAsync(BitConverter.GetBytes(IPAddress.HostToNetworkOrder(answer.Length)));
        await st.WriteAsync(answer);
    }
});
var relayed = PhoneLink.Parse(await PhoneLink.FetchJsonAsync("127.0.0.1", "ABCD-EFGH-2345", phonePort));
Check("teléfono: glucosa ordenada y salud", relayed.Glucose.Count == 2 && relayed.Glucose[^1].Mgdl == 110 && relayed.Health[0].Samples[0].A == 72);
Check("teléfono: sueño en horas y minutos", PhoneLink.Format("sleep", relayed.Health[1].Samples[0].A) == "7:30");
bool refused = false;
try { await PhoneLink.FetchJsonAsync("127.0.0.1", "ZZZZ-ZZZZ-ZZZZ", phonePort); }
catch (LluException) { refused = true; }
Check("teléfono: un código equivocado no obtiene nada", refused);
phoneListener.Stop();
// Respaldo: sin teléfono (nadie escucha ya en ese puerto) o con datos viejos, se lee de la nube.
var cloudReading = new Reading(123, DateTime.UtcNow);
var cloud = new FakeCloud(new Snapshot(cloudReading, [cloudReading], "cuenta"));
var offlinePhone = new PhoneSource("ABCDEFGH2345", "127.0.0.1", cloud, 15, phonePort);
Check("respaldo: sin teléfono se usa la cuenta", (await offlinePhone.FetchAsync()).Patient == "cuenta");
var limited = new FakeCloud(null);
var both = new PhoneSource("ABCDEFGH2345", "127.0.0.1", limited, 15, phonePort);
for (int i = 0; i < 2; i++)
    try { await both.FetchAsync(); } catch (LluException) { }
Check("respaldo: si la nube pide esperar, se respeta", limited.Calls == 1);
var phoneAccount = new Settings { Source = Sources.Phone, Email = "a@b.c", PreviousSource = Sources.Libre };
Check("respaldo: mismo historial que la cuenta", phoneAccount.HistoryKey == "a@b.c" && new Settings { Source = Sources.Phone }.HistoryKey == "phone");
// Emparejamiento automático: el mismo resultado que en Android, y un teléfono simulado que acepta o no.
var (pairKey, pairNumber) = PhoneLink.PairKeys(Enumerable.Repeat((byte)1, 32).ToArray(), Enumerable.Repeat((byte)2, 91).ToArray(), Enumerable.Repeat((byte)3, 91).ToArray(), Enumerable.Repeat((byte)4, 16).ToArray());
Check("emparejar: igual que en Android", Convert.ToHexStringLower(pairKey) == "aa61ef6a84ed31d6c84cd4de1c6757ccaa035e62046e9f11837a17fb87948d23" && pairNumber == "226624");
var pairListener = new System.Net.Sockets.TcpListener(IPAddress.Loopback, 0);
pairListener.Start();
var pairPort = ((IPEndPoint)pairListener.LocalEndpoint).Port;
var shownOnPhone = "";
var pairPhone = Task.Run(async () =>
{
    static async Task Send(Stream s, byte[] body)
    {
        await s.WriteAsync(BitConverter.GetBytes(IPAddress.HostToNetworkOrder(body.Length)));
        await s.WriteAsync(body);
    }
    for (int i = 0; i < 3; i++) // acepta, rechaza, pantalla cerrada
    {
        using var c = await pairListener.AcceptTcpClientAsync();
        var st = c.GetStream();
        var hello = await PhoneLink.ReadFrameAsync(st, 256, default);
        if (i == 2) continue;
        using var mine = ECDiffieHellman.Create(ECCurve.NamedCurves.nistP256);
        var phonePublic = mine.PublicKey.ExportSubjectPublicKeyInfo();
        await Send(st, phonePublic);
        var reveal = await PhoneLink.ReadFrameAsync(st, 256, default);
        var pcPublic = reveal[..91];
        Check("emparejar: el PC cumple lo comprometido", SHA256.HashData([.. pcPublic, .. reveal[91..], .. hello[36..]]).SequenceEqual(hello[4..36]));
        using var theirs = ECDiffieHellman.Create();
        theirs.ImportSubjectPublicKeyInfo(pcPublic, out _);
        var (key, number) = PhoneLink.PairKeys(mine.DeriveKeyFromHash(theirs.PublicKey, HashAlgorithmName.SHA256), pcPublic, phonePublic, reveal[91..]);
        shownOnPhone = number;
        if (i == 0) await Send(st, PhoneLink.Seal(key, Encoding.ASCII.GetBytes("ABCDEFGH2345"), Encoding.ASCII.GetBytes("SF pair")));
    }
});
var shownOnPc = "";
var paired = await PhoneLink.PairAsync("127.0.0.1", "MI-PC", n => shownOnPc = n, pairPort);
Check("emparejar: llega el código y el número coincide", paired == "ABCDEFGH2345" && shownOnPc.Length == 6 && shownOnPc == shownOnPhone);
var rejected = false;
try { await PhoneLink.PairAsync("127.0.0.1", "MI-PC", _ => { }, pairPort); }
catch (LluException) { rejected = true; }
Check("emparejar: sin aceptar no hay código", rejected);
Check("emparejar: con la pantalla cerrada se reintenta", await PhoneLink.PairAsync("127.0.0.1", "MI-PC", _ => { }, pairPort) is null);
await pairPhone;
pairListener.Stop();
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

// Nightscout: lee entradas, manda el secreto cifrado (SHA-1) o el token, y entiende direcciones sin esquema.
const long T0 = 1797000000000;
string entries = $$"""[{"sgv":100,"date":{{T0 - 300000}},"direction":"Flat"},{"sgv":110,"date":{{T0}},"direction":"FortyFiveUp"},{"type":"cal","date":{{T0}}}]""";
var seen = new List<HttpRequestMessage>();
var ns = new NightscoutClient("ns.example.com/", "mysecretpassword", new Route((req, _) => { seen.Add(req); return (HttpStatusCode.OK, entries); }));
var nsSnap = await ns.FetchAsync();
Check("nightscout: lectura actual y tendencia", nsSnap.Current is { Mgdl: 110, Trend: 4 } && nsSnap.History.Count == 2 && nsSnap.History[0].Mgdl == 100);
Check("nightscout: hora en UTC", nsSnap.Current.TimeUtc == DateTimeOffset.FromUnixTimeMilliseconds(T0).UtcDateTime);
Check("nightscout: dirección sin esquema usa https", seen[0].RequestUri!.Scheme == "https" && seen[0].RequestUri!.Host == "ns.example.com" && seen[0].RequestUri!.AbsolutePath == "/api/v1/entries/sgv.json");
Check("nightscout: secreto como SHA-1", seen[0].Headers.GetValues("api-secret").Single() == Convert.ToHexStringLower(SHA1.HashData(Encoding.UTF8.GetBytes("mysecretpassword"))));
seen.Clear();
await new NightscoutClient("https://ns.example.com", "app-0123456789abcdef", new Route((req, _) => { seen.Add(req); return (HttpStatusCode.OK, entries); })).FetchAsync();
Check("nightscout: token en la consulta", seen[0].RequestUri!.Query.Contains("token=app-0123456789abcdef") && !seen[0].Headers.Contains("api-secret"));
async Task<bool> Fails(IGlucoseSource source) { try { await source.FetchAsync(); return false; } catch (LluException) { return true; } }
Check("nightscout: acceso rechazado", await Fails(new NightscoutClient("https://ns.example.com", "x", new Route((_, _) => (HttpStatusCode.Unauthorized, "")))));
Check("nightscout: dirección inválida", await Fails(new NightscoutClient("ftp://??", "", new Route((_, _) => (HttpStatusCode.OK, entries)))));
Check("nightscout: sin lecturas", await Fails(new NightscoutClient("https://ns.example.com", "", new Route((_, _) => (HttpStatusCode.OK, "[]")))));

// Dexcom Share: inicia sesión en dos pasos, usa el servidor de su región y renueva la sesión caducada.
string dexJson = $$"""[{"ST":"Date({{T0}})","WT":"Date(1)","Value":120,"Trend":"Flat"},{"ST":"Date({{T0 - 300000}})","Value":90,"Trend":4}]""";
int dexLogins = 0, dexReads = 0;
var dexHosts = new List<string>();
var dex = new DexcomShareClient("user", "pw", true, new Route((req, _) =>
{
    dexHosts.Add(req.RequestUri!.Host);
    var path = req.RequestUri.AbsolutePath;
    if (path.EndsWith("AuthenticatePublisherAccount")) return (HttpStatusCode.OK, "\"account-1\"");
    if (path.EndsWith("LoginPublisherAccountById")) { dexLogins++; return (HttpStatusCode.OK, "\"session-" + dexLogins + "\""); }
    // La primera lectura falla por sesión caducada.
    return ++dexReads == 1 ? (HttpStatusCode.InternalServerError, """{"Code":"SessionNotValid"}""") : (HttpStatusCode.OK, dexJson);
}));
var dexSnap = await dex.FetchAsync();
Check("dexcom: lectura y tendencia (texto y número)", dexSnap.Current is { Mgdl: 120, Trend: 3 } && dexSnap.History[0] is { Mgdl: 90, Trend: 3 });
Check("dexcom: usa ST como hora UTC", dexSnap.Current.TimeUtc == DateTimeOffset.FromUnixTimeMilliseconds(T0).UtcDateTime);
Check("dexcom: renueva la sesión caducada", dexLogins == 2 && dexReads == 2);
Check("dexcom: servidor fuera de EE. UU.", dexHosts.All(h => h == "shareous1.dexcom.com"));
var dexUs = new List<string>();
await new DexcomShareClient("u", "p", false, new Route((req, _) =>
{
    dexUs.Add(req.RequestUri!.Host);
    return req.RequestUri.AbsolutePath.EndsWith("ById") ? (HttpStatusCode.OK, "\"s\"") : req.RequestUri.AbsolutePath.EndsWith("Account") ? (HttpStatusCode.OK, "\"a\"") : (HttpStatusCode.OK, dexJson);
})).FetchAsync();
Check("dexcom: servidor de EE. UU.", dexUs.All(h => h == "share2.dexcom.com"));
Check("dexcom: contraseña incorrecta", await Fails(new DexcomShareClient("u", "bad", false, new Route((_, _) => (HttpStatusCode.InternalServerError, """{"Code":"AccountPasswordInvalid"}""")))));
Check("dexcom: sesión vacía es error", await Fails(new DexcomShareClient("u", "p", false, new Route((req, _) => (HttpStatusCode.OK, req.RequestUri!.AbsolutePath.EndsWith("ById") ? "\"00000000-0000-0000-0000-000000000000\"" : "\"a\"")))));

// Nightscout por HTTP de verdad: un servidor local de mentira, con el cliente real y sin simulacros.
var port = new Random().Next(20000, 40000);
using var listener = new HttpListener();
listener.Prefixes.Add($"http://localhost:{port}/");
listener.Start();
string? lastSecret = null, lastPath = null;
var serve = Task.Run(async () =>
{
    var ctx = await listener.GetContextAsync();
    lastSecret = ctx.Request.Headers["api-secret"];
    lastPath = ctx.Request.Url!.PathAndQuery;
    var bytes = Encoding.UTF8.GetBytes(entries);
    ctx.Response.ContentType = "application/json";
    await ctx.Response.OutputStream.WriteAsync(bytes);
    ctx.Response.Close();
});
var live = await new NightscoutClient($"http://localhost:{port}", "mysecretpassword").FetchAsync();
await serve;
Check("nightscout por HTTP real", live.Current.Mgdl == 110 && lastPath == "/api/v1/entries/sgv.json?count=288" && lastSecret?.Length == 40);

// El selector de fuente.
Check("fuente: Libre por defecto", Sources.Create(new Settings { Email = "a@b.c" }, "pw") is LibreLinkUpClient && Sources.Create(new Settings { Email = "a@b.c" }, "") is null);
Check("fuente: Nightscout sin secreto vale", Sources.Create(new Settings { Source = Sources.Nightscout, Email = "ns.example.com" }, "") is NightscoutClient);
Check("fuente: Dexcom pide contraseña", Sources.Create(new Settings { Source = Sources.Dexcom, Email = "u" }, "") is null && Sources.Create(new Settings { Source = Sources.Dexcom, Email = "u" }, "p") is DexcomShareClient);
Check("historial separado por fuente", new Settings { Email = "x" }.HistoryKey == "x" && new Settings { Source = Sources.Dexcom, Email = "x" }.HistoryKey == "dexcom:x");

// Tidepool: inicia sesión con Basic, guarda el token, lee cbg en mmol/L y calcula la flecha.
var tpSeen = new List<string>();
int tpLogins = 0;
var tpTime = DateTime.UtcNow;
string tpJson = $$"""[{"value":5.5,"units":"mmol/L","time":"{{tpTime.AddMinutes(-15):O}}"},{"value":7.2,"units":"mmol/L","time":"{{tpTime:O}}"}]""";
var tp = new TidepoolClient("a@b.c", "pw", new TidepoolFake(tpSeen, () => tpLogins++, tpJson, false));
var tpSnap = await tp.FetchAsync();
Check("tidepool: convierte mmol/L a mg/dL", tpSnap.Current.Mgdl == 130 && tpSnap.History[0].Mgdl == 99);
Check("tidepool: flecha sube 45° (+31 en 15 min)", tpSnap.Current.Trend == 4);
Check("tidepool: login Basic y token en la consulta", tpSeen[0].StartsWith("Basic ") && tpSeen[1] == "tok-1" && tpLogins == 1);
Check("tidepool: usa el userid en la ruta", tpSeen[2].Contains("/data/uid-1?type=cbg"));
await tp.FetchAsync();
Check("tidepool: reutiliza la sesión", tpLogins == 1);
Check("tidepool: contraseña incorrecta", await Fails(new TidepoolClient("a@b.c", "bad", new TidepoolFake(new(), () => 0, tpJson, true))));
Check("tidepool: sin lecturas", await Fails(new TidepoolClient("a@b.c", "pw", new TidepoolFake(new(), () => 0, "[]", false))));
Check("fuente: Tidepool pide contraseña", Sources.Create(new Settings { Source = Sources.Tidepool, Email = "u" }, "") is null && Sources.Create(new Settings { Source = Sources.Tidepool, Email = "u" }, "p") is TidepoolClient);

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

sealed class Route(Func<HttpRequestMessage, string, (HttpStatusCode Code, string Body)> answer) : HttpMessageHandler
{
    protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
    {
        var (code, body) = answer(request, "");
        return Task.FromResult(new HttpResponseMessage(code) { Content = new StringContent(body) });
    }
}

sealed class TidepoolFake(List<string> seen, Func<int> onLogin, string data, bool reject) : HttpMessageHandler
{
    protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
    {
        if (request.RequestUri!.AbsolutePath == "/auth/login")
        {
            seen.Add(request.Headers.Authorization!.ToString());
            if (reject) return Task.FromResult(new HttpResponseMessage(HttpStatusCode.Unauthorized));
            var n = onLogin() + 1;
            var res = new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent("{\"userid\":\"uid-1\"}") };
            res.Headers.Add("x-tidepool-session-token", $"tok-{n}");
            return Task.FromResult(res);
        }
        seen.Add(request.Headers.GetValues("x-tidepool-session-token").First());
        seen.Add(request.RequestUri.AbsolutePath + request.RequestUri.Query);
        return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(data) });
    }
}

sealed class FakeCloud(Snapshot? answer) : IGlucoseSource
{
    public int Calls;
    public Task<Snapshot> FetchAsync(CancellationToken ct = default)
    {
        Calls++;
        return answer is null ? throw new LluException("espera", TimeSpan.FromMinutes(5)) : Task.FromResult(answer);
    }
}
