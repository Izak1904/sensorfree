// Pruebas contra un servidor LibreLinkUp simulado. Ejecutar: dotnet run --project windows/Tests
using System.Net;
using System.Security.Cryptography;
using System.Text;
using Glucofree;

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
