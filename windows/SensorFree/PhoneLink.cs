using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace SensorFree;

public sealed record PhoneSample(DateTime TimeUtc, double A, double B);
public sealed record PhoneSeries(string Id, IReadOnlyList<PhoneSample> Samples);
public sealed record PhoneData(IReadOnlyList<Reading> Glucose, IReadOnlyList<PhoneSeries> Health, bool Demo);

/// <summary>
/// Pide los datos al teléfono de la misma red. Todo va cifrado con AES-GCM y una clave derivada
/// del código de emparejamiento (mismo protocolo que LanShare.kt en Android).
/// </summary>
public static class PhoneLink
{
    public const int Port = 47615;
    public const string Hello = "SENSORFREE?1", Here = "SENSORFREE!1";
    public const string Alphabet = "ABCDEFGHJKMNPQRSTVWXYZ23456789";
    public static readonly byte[] Request = Encoding.ASCII.GetBytes("SF1 req");

    public static string Clean(string code) => new(code.ToUpperInvariant().Where(Alphabet.Contains).ToArray());

    public static byte[] Key(string code) => Rfc2898DeriveBytes.Pbkdf2(
        Encoding.ASCII.GetBytes(Clean(code)), Encoding.ASCII.GetBytes("SensorFree-LAN-v1"), 120_000, HashAlgorithmName.SHA256, 32);

    /// <summary>12 bytes de vector + texto cifrado + etiqueta de 16.</summary>
    public static byte[] Seal(byte[] key, byte[] plain, byte[] aad)
    {
        var sealedData = new byte[12 + plain.Length + 16];
        RandomNumberGenerator.Fill(sealedData.AsSpan(0, 12));
        using var aes = new AesGcm(key, 16);
        aes.Encrypt(sealedData.AsSpan(0, 12), plain, sealedData.AsSpan(12, plain.Length), sealedData.AsSpan(12 + plain.Length), aad);
        return sealedData;
    }

    public static byte[] Open(byte[] key, byte[] sealedData, byte[] aad)
    {
        var plain = new byte[sealedData.Length - 28];
        using var aes = new AesGcm(key, 16);
        aes.Decrypt(sealedData.AsSpan(0, 12), sealedData.AsSpan(12, plain.Length), sealedData.AsSpan(12 + plain.Length), plain, aad);
        return plain;
    }

    public static byte[] ResponseAad(byte[] request) => [.. Encoding.ASCII.GetBytes("SF1 res"), .. request.AsSpan(0, 12)];

    static async Task WriteFrameAsync(Stream s, byte[] body, CancellationToken ct)
    {
        var size = BitConverter.GetBytes(IPAddress.HostToNetworkOrder(body.Length));
        await s.WriteAsync(size, ct);
        await s.WriteAsync(body, ct);
    }

    public static async Task<byte[]> ReadFrameAsync(Stream s, int max, CancellationToken ct)
    {
        var size = new byte[4];
        await s.ReadExactlyAsync(size, ct);
        var length = IPAddress.NetworkToHostOrder(BitConverter.ToInt32(size));
        if (length < 29 || length > max) throw new IOException("bad frame");
        var body = new byte[length];
        await s.ReadExactlyAsync(body, ct);
        return body;
    }

    public static async Task<string> FetchJsonAsync(string host, string code, int port = Port, CancellationToken ct = default)
    {
        // Conectar falla pronto (para pasar al respaldo); preparar 30 días de datos puede tardar más.
        using var limit = CancellationTokenSource.CreateLinkedTokenSource(ct);
        limit.CancelAfter(TimeSpan.FromSeconds(5));
        using var client = new TcpClient();
        await client.ConnectAsync(host, port, limit.Token);
        limit.CancelAfter(TimeSpan.FromSeconds(40));
        await using var stream = client.GetStream();
        var key = Key(code);
        var request = Seal(key, Encoding.ASCII.GetBytes("get"), Request);
        await WriteFrameAsync(stream, request, limit.Token);
        try
        {
            var answer = await ReadFrameAsync(stream, 4_000_000, limit.Token);
            return Encoding.UTF8.GetString(Open(key, answer, ResponseAad(request)));
        }
        catch (Exception e) when (e is EndOfStreamException or AuthenticationTagMismatchException)
        {
            // El teléfono cierra sin contestar cuando el código no es el suyo.
            throw new LluException(L.t("El teléfono rechazó el código. Revisa que sea el que muestra ahora.", "The phone refused the code. Check it is the one it shows now."), TimeSpan.FromMinutes(1));
        }
    }

    public static (byte[] Key, string Number) PairKeys(byte[] secret, byte[] pcPublic, byte[] phonePublic, byte[] nonce)
    {
        var transcript = SHA256.HashData([.. pcPublic, .. phonePublic, .. nonce]);
        byte[] Derive(string label) => HMACSHA256.HashData(secret, (byte[])[.. Encoding.ASCII.GetBytes(label), .. transcript]);
        var number = System.Buffers.Binary.BinaryPrimitives.ReadUInt32BigEndian(Derive("SF pair sas")) % 1_000_000;
        return (Derive("SF pair key"), number.ToString("D6"));
    }

    /// <summary>
    /// Pide el código al teléfono sin que nadie lo escriba: se muestra un número aquí y en el teléfono,
    /// y la persona acepta allí. Null si el teléfono no está esperando (su pantalla de compartir cerrada).
    /// </summary>
    public static async Task<string?> PairAsync(string host, string name, Action<string> showNumber, int port = Port, CancellationToken ct = default)
    {
        using var limit = CancellationTokenSource.CreateLinkedTokenSource(ct);
        limit.CancelAfter(TimeSpan.FromSeconds(8));
        using var client = new TcpClient();
        await client.ConnectAsync(host, port, limit.Token);
        await using var stream = client.GetStream();
        using var mine = ECDiffieHellman.Create(ECCurve.NamedCurves.nistP256);
        var pcPublic = mine.PublicKey.ExportSubjectPublicKeyInfo();
        var nonce = RandomNumberGenerator.GetBytes(16);
        var who = Encoding.UTF8.GetBytes(name.Length > 32 ? name[..32] : name);
        // Primero solo la huella de la clave: quien esté en medio no puede elegir la suya para igualar el número.
        await WriteFrameAsync(stream, [.. Encoding.ASCII.GetBytes("SFP1"), .. SHA256.HashData([.. pcPublic, .. nonce, .. who]), .. who], limit.Token);
        byte[] phonePublic;
        try { phonePublic = await ReadFrameAsync(stream, 200, limit.Token); }
        catch (IOException) { return null; }
        await WriteFrameAsync(stream, [.. pcPublic, .. nonce], limit.Token);
        using var theirs = ECDiffieHellman.Create();
        theirs.ImportSubjectPublicKeyInfo(phonePublic, out _);
        var (key, number) = PairKeys(mine.DeriveKeyFromHash(theirs.PublicKey, HashAlgorithmName.SHA256), pcPublic, phonePublic, nonce);
        showNumber(number);
        limit.CancelAfter(TimeSpan.FromSeconds(70));
        try
        {
            var sealedCode = await ReadFrameAsync(stream, 200, limit.Token);
            return Encoding.ASCII.GetString(Open(key, sealedCode, Encoding.ASCII.GetBytes("SF pair")));
        }
        catch (Exception e) when (e is IOException or AuthenticationTagMismatchException || (e is OperationCanceledException && !ct.IsCancellationRequested))
        {
            throw new LluException(L.t("No se aceptó en el teléfono.", "It was not accepted on the phone."), TimeSpan.FromSeconds(5));
        }
    }

    /// <summary>Busca el teléfono preguntando a toda la red local. Null si no contesta.</summary>
    public static async Task<string?> DiscoverAsync(int port = Port, CancellationToken ct = default)
    {
        using var udp = new UdpClient(AddressFamily.InterNetwork) { EnableBroadcast = true };
        udp.Client.Bind(new IPEndPoint(IPAddress.Any, 0));
        var targets = new HashSet<IPAddress> { IPAddress.Broadcast };
        foreach (var nic in NetworkInterface.GetAllNetworkInterfaces().Where(n => n.OperationalStatus == OperationalStatus.Up))
            foreach (var a in nic.GetIPProperties().UnicastAddresses.Where(a => a.Address.AddressFamily == AddressFamily.InterNetwork))
            {
                var ip = a.Address.GetAddressBytes();
                var mask = a.IPv4Mask.GetAddressBytes();
                targets.Add(new IPAddress(ip.Select((b, i) => (byte)(b | ~mask[i])).ToArray()));
            }
        var hello = Encoding.ASCII.GetBytes(Hello);
        using var limit = CancellationTokenSource.CreateLinkedTokenSource(ct);
        limit.CancelAfter(TimeSpan.FromSeconds(3));
        try
        {
            foreach (var target in targets)
                try { await udp.SendAsync(hello, new IPEndPoint(target, port), limit.Token); }
                catch (SocketException) { } // una tarjeta sin red no impide probar las demás
            while (true)
            {
                var reply = await udp.ReceiveAsync(limit.Token);
                if (Encoding.ASCII.GetString(reply.Buffer) == Here) return reply.RemoteEndPoint.Address.ToString();
            }
        }
        catch (Exception e) when (e is OperationCanceledException or SocketException) { return null; }
    }

    public static PhoneData Parse(string json)
    {
        var root = JsonDocument.Parse(json).RootElement;
        static DateTime At(JsonElement e) => DateTimeOffset.FromUnixTimeMilliseconds(e.GetInt64()).UtcDateTime;
        var glucose = root.GetProperty("glucose").EnumerateArray()
            .Select(g => new Reading(g[1].GetInt32(), At(g[0]), g[2].GetInt32())).OrderBy(r => r.TimeUtc).ToList();
        var health = root.GetProperty("health").EnumerateArray().Select(h => new PhoneSeries(
            h.GetProperty("id").GetString() ?? "",
            h.GetProperty("samples").EnumerateArray().Select(s => new PhoneSample(At(s[0]), s[1].GetDouble(), s[2].GetDouble())).ToList())).ToList();
        return new PhoneData(glucose, health, root.TryGetProperty("demo", out var d) && d.GetBoolean());
    }

    /// <summary>Usa la dirección dada o la última que funcionó; si no contesta, busca de nuevo.</summary>
    public static async Task<(PhoneData Data, string Host)> GetAsync(string code, string address, CancellationToken ct = default)
    {
        if (address.Length > 0)
        {
            try { return (Parse(await FetchJsonAsync(address, code, ct: ct)), address); }
            catch (Exception e) when (e is SocketException or IOException or OperationCanceledException) { ct.ThrowIfCancellationRequested(); }
        }
        var found = await DiscoverAsync(ct: ct) ?? throw new LluException(L.t(
            "No encuentro el teléfono. Revisa que esté en la misma red Wi-Fi y con «Compartir con mi PC» activado.",
            "Cannot find the phone. Check it is on the same Wi-Fi network with \"Share with my PC\" turned on."), TimeSpan.FromSeconds(30));
        return (Parse(await FetchJsonAsync(found, code, ct: ct)), found);
    }

    public static (string Name, string Unit, int Decimals) Describe(string id) => id switch
    {
        "hr" => (L.t("Pulso", "Heart rate"), "bpm", 0),
        "bp" => (L.t("Presión arterial", "Blood pressure"), "mmHg", 0),
        "spo2" => (L.t("Oxígeno en sangre", "Blood oxygen"), "%", 0),
        "temp" => (L.t("Temperatura", "Temperature"), "°C", 1),
        "weight" => (L.t("Peso", "Weight"), "kg", 1),
        "rhr" => (L.t("Pulso en reposo", "Resting heart rate"), "bpm", 0),
        "stress" => (L.t("Estrés", "Stress"), "/100", 0),
        "hrv" => (L.t("Variabilidad cardíaca", "Heart rate variability"), "ms", 0),
        "steps" => (L.t("Pasos", "Steps"), L.t("pasos", "steps"), 0),
        "sleep" => (L.t("Sueño", "Sleep"), "h", 1),
        _ => (id, "", 0),
    };

    public static string Format(string id, double value)
    {
        if (id != "sleep") return value.ToString("F" + Describe(id).Decimals);
        var minutes = (int)Math.Round(value * 60);
        return $"{minutes / 60}:{minutes % 60:00}";
    }
}

/// <summary>
/// La glucosa que reenvía el teléfono. Si no contesta, o lo que manda es viejo, se lee de la cuenta
/// de siempre (<paramref name="fallback"/>).
/// </summary>
public sealed class PhoneSource(string code, string address, IGlucoseSource? fallback = null, int staleMinutes = 15, int port = PhoneLink.Port) : IGlucoseSource
{
    string _host = address;
    // Si la nube pidió esperar, no se la vuelve a llamar antes aunque el teléfono falle cada minuto.
    DateTime _cloudNotBefore;
    LluException? _cloudError;

    public async Task<Snapshot> FetchAsync(CancellationToken ct = default)
    {
        Snapshot? fromPhone = null;
        Exception? phoneError = null;
        try
        {
            var (data, host) = port == PhoneLink.Port
                ? await PhoneLink.GetAsync(code, _host, ct)
                : (PhoneLink.Parse(await PhoneLink.FetchJsonAsync(_host, code, port, ct)), _host);
            _host = host;
            // Los datos inventados del modo demostración nunca se mezclan con los de verdad.
            if (data.Glucose.Count > 0 && !(data.Demo && fallback is not null))
                fromPhone = new Snapshot(data.Glucose[^1], data.Demo ? [] : data.Glucose, L.t("Mi teléfono", "My phone") + (data.Demo ? " · DEMO" : ""));
        }
        catch (Exception e) when (fallback is not null && !ct.IsCancellationRequested) { phoneError = e; }

        if (fromPhone is not null && (fallback is null || fromPhone.Current.AgeMinutes(DateTime.UtcNow) < staleMinutes)) return fromPhone;
        if (fallback is null)
            throw new LluException(L.t("El teléfono todavía no tiene lecturas de glucosa.", "The phone has no glucose readings yet."), TimeSpan.FromSeconds(60));
        try
        {
            if (DateTime.UtcNow < _cloudNotBefore) throw _cloudError!;
            var cloud = await fallback.FetchAsync(ct);
            return fromPhone is null || cloud.Current.TimeUtc >= fromPhone.Current.TimeUtc ? cloud : fromPhone;
        }
        catch (Exception e) when (!ct.IsCancellationRequested)
        {
            if (e is LluException { RetryAfter: { } wait } limit && !ReferenceEquals(e, _cloudError))
                (_cloudNotBefore, _cloudError) = (DateTime.UtcNow + wait, limit);
            if (fromPhone is not null) return fromPhone;
            // Si la cuenta tampoco responde, se cuenta su error, que es el que se puede arreglar.
            if (phoneError is null || e is LluException) throw;
            throw new LluException(L.t("No responden ni el teléfono ni la nube.", "Neither the phone nor the cloud is answering."), TimeSpan.FromSeconds(60));
        }
    }
}
