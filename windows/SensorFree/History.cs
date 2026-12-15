using System.Globalization;
using System.Security.Cryptography;
using System.Text;

namespace SensorFree;

/// <summary>Historial local (90 días). La nube solo entrega unas 12 h, así que se va acumulando aquí.</summary>
public sealed class HistoryStore
{
    public const int KeepDays = 90;
    readonly string? _file;
    readonly SortedDictionary<long, Reading> _byMinute = new();

    /// <summary>Con file = null solo se guarda en memoria (modo demostración).</summary>
    public HistoryStore(string? file)
    {
        _file = file;
        if (file is null || !File.Exists(file)) return;
        var limit = DateTimeOffset.UtcNow.AddDays(-KeepDays).ToUnixTimeSeconds();
        bool expired = false;
        foreach (var line in File.ReadLines(file))
        {
            var p = line.Split(',');
            if (p.Length != 3 || !long.TryParse(p[0], out var t) || !int.TryParse(p[1], out var v) || !int.TryParse(p[2], out var trend)) continue;
            if (t < limit) { expired = true; continue; }
            _byMinute[t / 60] = new Reading(v, DateTimeOffset.FromUnixTimeSeconds(t).UtcDateTime, trend);
        }
        if (expired) File.WriteAllLines(file, _byMinute.Values.Select(Line));
    }

    /// <summary>Un archivo por cuenta, para no mezclar personas.</summary>
    public static string FileFor(string email) => Path.Combine(Settings.Folder, "history-" +
        Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(email.ToLowerInvariant())))[..12] + ".csv");

    static string Line(Reading r) => $"{new DateTimeOffset(r.TimeUtc).ToUnixTimeSeconds()},{r.Mgdl},{r.Trend}";

    public void Add(IEnumerable<Reading> readings)
    {
        var fresh = new List<string>();
        foreach (var r in readings)
        {
            var minute = new DateTimeOffset(r.TimeUtc).ToUnixTimeSeconds() / 60;
            if (_byMinute.TryAdd(minute, r)) fresh.Add(Line(r));
        }
        if (_file is null || fresh.Count == 0) return;
        Directory.CreateDirectory(Path.GetDirectoryName(_file)!);
        File.AppendAllLines(_file, fresh);
    }

    public IReadOnlyList<Reading> Between(DateTime fromUtc, DateTime toUtc) =>
        _byMinute.Values.Where(r => r.TimeUtc >= fromUtc && r.TimeUtc <= toUtc).ToList();

    public void ExportCsv(string path, DateTime fromUtc)
    {
        var lines = Between(fromUtc, DateTime.MaxValue).Select(r => string.Join(",",
            r.TimeUtc.ToLocalTime().ToString("yyyy-MM-dd HH:mm", CultureInfo.InvariantCulture),
            r.TimeUtc.ToString("yyyy-MM-ddTHH:mm:ssZ", CultureInfo.InvariantCulture),
            r.Mgdl.ToString(CultureInfo.InvariantCulture),
            (r.Mgdl / 18.0182).ToString("0.0", CultureInfo.InvariantCulture),
            r.Arrow));
        File.WriteAllLines(path, lines.Prepend("local_time,utc_time,mg_dl,mmol_l,trend"), new UTF8Encoding(true));
    }
}

public sealed record Episodes(int Count, int TotalMinutes, int LongestMinutes);
public sealed record Hour(int Of, double P10, double P25, double Median, double P75, double P90);
public sealed record Day(DateTime Date, double Average, int Min, int Max, double InRange, int Lows, int Highs, double Coverage);

/// <summary>Estadísticas sobre tramos de 15 minutos, para que las horas con más lecturas no pesen más.</summary>
public sealed class Stats
{
    public const int SlotSeconds = 900;

    public int Min, Max, DaysWithData;
    public double Mean, Sd, Cv, Gmi, Median, Coverage, VeryLow, Low, InRange, High, VeryHigh, Night, Daytime;
    public Episodes Lows = new(0, 0, 0), Highs = new(0, 0, 0);
    public List<Hour> Hours = [];
    public List<Day> Days = [];

    static List<(long Slot, double Value)> ToSlots(IEnumerable<Reading> readings) => readings
        .GroupBy(r => new DateTimeOffset(r.TimeUtc).ToUnixTimeSeconds() / SlotSeconds)
        .OrderBy(g => g.Key).Select(g => (g.Key, g.Average(r => r.Mgdl))).ToList();

    static double Percentile(List<double> sorted, double p)
    {
        if (sorted.Count == 0) return 0;
        double i = (sorted.Count - 1) * p;
        int a = (int)Math.Floor(i), b = (int)Math.Ceiling(i);
        return sorted[a] + (sorted[b] - sorted[a]) * (i - a);
    }

    static Episodes Runs(List<(long Slot, double Value)> slots, Func<double, bool> outside)
    {
        int count = 0, total = 0, longest = 0;
        long first = 0, last = long.MinValue / 2;
        void Close()
        {
            if (count == 0) return;
            int minutes = (int)(last - first + 1) * 15;
            total += minutes;
            longest = Math.Max(longest, minutes);
        }
        foreach (var (slot, value) in slots)
        {
            if (!outside(value)) continue;
            // Un tramo que falte no parte el episodio en dos.
            if (slot - last > 2) { Close(); count++; first = slot; }
            last = slot;
        }
        Close();
        return new(count, total, longest);
    }

    static DateTime LocalOf(long slot) => DateTimeOffset.FromUnixTimeSeconds(slot * SlotSeconds).LocalDateTime;

    public static Stats? Compute(IReadOnlyList<Reading> readings, int days)
    {
        if (readings.Count == 0) return null;
        var slots = ToSlots(readings);
        var values = slots.Select(s => s.Value).Order().ToList();
        double n = values.Count, mean = values.Average();
        double sd = Math.Sqrt(values.Sum(v => (v - mean) * (v - mean)) / n);
        double Share(Func<double, bool> f) => values.Count(f) / n;

        var s = new Stats
        {
            Min = readings.Min(r => r.Mgdl),
            Max = readings.Max(r => r.Mgdl),
            Mean = mean,
            Sd = sd,
            Cv = sd / mean * 100,
            Gmi = 3.31 + 0.02392 * mean,
            Median = Percentile(values, 0.5),
            Coverage = Math.Min(1, n / (days * 96.0)),
            // Rangos clínicos estándar (consenso internacional), no los umbrales de alerta.
            VeryLow = Share(v => v < 54),
            Low = Share(v => v >= 54 && v < 70),
            InRange = Share(v => v >= 70 && v <= 180),
            High = Share(v => v > 180 && v <= 250),
            VeryHigh = Share(v => v > 250),
            Lows = Runs(slots, v => v < 70),
            Highs = Runs(slots, v => v > 180),
        };
        var night = slots.Where(x => LocalOf(x.Slot).Hour < 6).Select(x => x.Value).ToList();
        var day = slots.Where(x => LocalOf(x.Slot).Hour >= 6).Select(x => x.Value).ToList();
        s.Night = night.Count == 0 ? 0 : night.Average();
        s.Daytime = day.Count == 0 ? 0 : day.Average();
        s.Hours = slots.GroupBy(x => LocalOf(x.Slot).Hour).OrderBy(g => g.Key).Select(g =>
        {
            var v = g.Select(x => x.Value).Order().ToList();
            return new Hour(g.Key, Percentile(v, .1), Percentile(v, .25), Percentile(v, .5), Percentile(v, .75), Percentile(v, .9));
        }).ToList();
        s.Days = slots.GroupBy(x => LocalOf(x.Slot).Date).OrderByDescending(g => g.Key).Select(g =>
        {
            var list = g.ToList();
            return new Day(g.Key, list.Average(x => x.Value), (int)Math.Round(list.Min(x => x.Value)), (int)Math.Round(list.Max(x => x.Value)),
                list.Count(x => x.Value >= 70 && x.Value <= 180) / (double)list.Count,
                Runs(list, v => v < 70).Count, Runs(list, v => v > 180).Count, Math.Min(1, list.Count / 96.0));
        }).ToList();
        s.DaysWithData = s.Days.Count;
        return s;
    }
}
