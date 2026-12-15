using System.Globalization;

namespace SensorFree;

public sealed record Metric(string Name, string Value, string Note);

/// <summary>Índices avanzados y observaciones descriptivas. No son un diagnóstico.</summary>
public sealed class Analysis
{
    public List<Metric> Metrics = [];
    public List<string> Insights = [];

    /// <summary>Índices de riesgo de Kovatchev (hipoglucemia, hiperglucemia).</summary>
    public static (double Lbgi, double Hbgi) Risk(IEnumerable<double> values)
    {
        double low = 0, high = 0;
        int n = 0;
        foreach (var v in values)
        {
            double f = 1.509 * (Math.Pow(Math.Log(Math.Max(v, 20)), 1.084) - 5.381);
            if (f < 0) low += 10 * f * f; else high += 10 * f * f;
            n++;
        }
        return n == 0 ? (0, 0) : (low / n, high / n);
    }

    /// <summary>Glycemia Risk Index, de 0 (mejor) a 100. Las fracciones van de 0 a 1.</summary>
    public static double Gri(double veryLow, double low, double veryHigh, double high) =>
        Math.Min(100, 100 * (3.0 * veryLow + 2.4 * low + 1.6 * veryHigh + 0.8 * high));

    /// <summary>Amplitud media de las oscilaciones mayores que una desviación estándar (MAGE).</summary>
    static double Mage(List<double> v, double sd)
    {
        if (v.Count < 3) return 0;
        var swings = new List<double>();
        double anchor = v[0], extreme = v[0];
        int direction = 0;
        foreach (var x in v)
        {
            if (direction == 0)
            {
                if (Math.Abs(x - anchor) > sd) { direction = Math.Sign(x - anchor); extreme = x; }
                continue;
            }
            if ((x - extreme) * direction > 0) extreme = x;
            else if ((extreme - x) * direction > sd)
            {
                swings.Add(Math.Abs(extreme - anchor));
                (anchor, extreme, direction) = (extreme, x, -direction);
            }
        }
        if (direction != 0) swings.Add(Math.Abs(extreme - anchor));
        return swings.Count == 0 ? 0 : swings.Average();
    }

    public static Analysis? Compute(IReadOnlyList<Reading> readings, IReadOnlyList<Reading> previous, int days, Settings set)
    {
        var stats = Stats.Compute(readings, days);
        if (stats is null) return null;
        var slots = readings
            .GroupBy(r => new DateTimeOffset(r.TimeUtc).ToUnixTimeSeconds() / Stats.SlotSeconds)
            .OrderBy(g => g.Key)
            .Select(g => (Slot: g.Key, Value: g.Average(r => r.Mgdl),
                Time: DateTimeOffset.FromUnixTimeSeconds(g.Key * Stats.SlotSeconds).LocalDateTime))
            .ToList();
        var values = slots.Select(s => s.Value).ToList();
        var bySlot = slots.ToDictionary(s => s.Slot, s => s.Value);
        var culture = CultureInfo.GetCultureInfo(L.English ? "en-US" : "es-ES");
        string F(double mgdl) => set.Format((int)Math.Round(mgdl));
        string Signed(double v) => (v > 0 ? "+" : v < 0 ? "-" : "") + F(Math.Abs(v));

        var a = new Analysis();
        void Add(string es, string en, string value, string noteEs, string noteEn) =>
            a.Metrics.Add(new(L.t(es, en), value, L.t(noteEs, noteEn)));

        var (lbgi, hbgi) = Risk(values);
        double tight = values.Count(v => v >= 70 && v <= 140) / (double)values.Count;
        Add("Rango estrecho 70–140", "Tight range 70–140", $"{tight * 100:0} %", "referencia: más de 50 %", "reference: above 50 %");
        Add("Índice de riesgo GRI", "Glycemia Risk Index (GRI)", $"{Gri(stats.VeryLow, stats.Low, stats.VeryHigh, stats.High):0}",
            "0 es lo mejor, 100 lo peor", "0 is best, 100 worst");
        Add("Riesgo de hipoglucemia (LBGI)", "Low glucose risk (LBGI)", $"{lbgi:0.0}",
            lbgi < 1.1 ? "mínimo" : lbgi < 2.5 ? "bajo" : lbgi < 5 ? "moderado" : "alto",
            lbgi < 1.1 ? "minimal" : lbgi < 2.5 ? "low" : lbgi < 5 ? "moderate" : "high");
        Add("Riesgo de hiperglucemia (HBGI)", "High glucose risk (HBGI)", $"{hbgi:0.0}",
            hbgi < 4.5 ? "bajo" : hbgi < 9 ? "moderado" : "alto", hbgi < 4.5 ? "low" : hbgi < 9 ? "moderate" : "high");
        Add("A1c estimada (ADAG)", "Estimated A1c (ADAG)", $"{(stats.Mean + 46.7) / 28.7:0.0} %", "cálculo, no es un análisis", "calculated, not a lab test");
        Add("Índice J", "J-index", $"{0.001 * Math.Pow(stats.Mean + stats.Sd, 2):0}", "combina nivel y variabilidad", "combines level and variability");
        Add("Amplitud de oscilaciones (MAGE)", "Swing amplitude (MAGE)", F(Mage(values, stats.Sd)), set.Unit, set.Unit);

        var daily = slots.Where(s => bySlot.ContainsKey(s.Slot - 96)).Select(s => Math.Abs(s.Value - bySlot[s.Slot - 96])).ToList();
        if (daily.Count > 0)
            Add("Diferencia entre días (MODD)", "Day-to-day difference (MODD)", F(daily.Average()), "misma hora, día anterior", "same time, previous day");

        // 2 mg/dL por minuto equivale a 30 mg/dL en 15 minutos.
        var steps = slots.Where(s => bySlot.ContainsKey(s.Slot - 1)).Select(s => s.Value - bySlot[s.Slot - 1]).ToList();
        Add("Subidas rápidas", "Fast rises", steps.Count(d => d >= 30).ToString(), "30 mg/dL o más en 15 min", "30 mg/dL or more in 15 min");
        Add("Bajadas rápidas", "Fast falls", steps.Count(d => d <= -30).ToString(), "30 mg/dL o más en 15 min", "30 mg/dL or more in 15 min");

        var dawn = slots.GroupBy(s => s.Time.Date)
            .Select(g => (Early: g.Where(s => s.Time.Hour == 3).Select(s => s.Value).ToList(),
                Wake: g.Where(s => s.Time.Hour == 7).Select(s => s.Value).ToList()))
            .Where(g => g.Early.Count > 0 && g.Wake.Count > 0).Select(g => g.Wake.Average() - g.Early.Average()).ToList();
        if (dawn.Count > 0)
            Add("Cambio al amanecer (3 h → 7 h)", "Dawn change (3 h → 7 h)", Signed(dawn.Average()), "fenómeno del alba", "dawn phenomenon");

        var weekdays = slots.GroupBy(s => s.Time.DayOfWeek).Where(g => g.Count() >= 24)
            .Select(g => (Day: g.Key, Mean: g.Average(s => s.Value))).OrderBy(g => g.Mean).ToList();
        if (weekdays.Count > 1)
        {
            string Name(DayOfWeek d) => culture.DateTimeFormat.GetDayName(d);
            Add("Día de la semana más alto", "Highest weekday", Name(weekdays[^1].Day), $"promedio {F(weekdays[^1].Mean)}", $"average {F(weekdays[^1].Mean)}");
            Add("Día de la semana más bajo", "Lowest weekday", Name(weekdays[0].Day), $"promedio {F(weekdays[0].Mean)}", $"average {F(weekdays[0].Mean)}");
        }

        var full = stats.Days.Where(d => d.Coverage >= 0.5).OrderBy(d => d.InRange).ToList();
        if (full.Count > 1)
        {
            Add("Mejor día", "Best day", full[^1].Date.ToString("ddd d MMM", culture), $"{full[^1].InRange * 100:0} % en rango", $"{full[^1].InRange * 100:0} % in range");
            Add("Día más difícil", "Hardest day", full[0].Date.ToString("ddd d MMM", culture), $"{full[0].InRange * 100:0} % en rango", $"{full[0].InRange * 100:0} % in range");
        }

        // Comparación con el periodo anterior, solo si tiene datos suficientes.
        var before = Stats.Compute(previous, days);
        if (before is { Coverage: >= 0.3 })
        {
            Add("Promedio vs. periodo anterior", "Average vs. previous period", Signed(stats.Mean - before.Mean), $"antes {F(before.Mean)}", $"before {F(before.Mean)}");
            Add("En rango vs. periodo anterior", "In range vs. previous period", $"{(stats.InRange - before.InRange) * 100:+0;-0;0} pts",
                $"antes {before.InRange * 100:0} %", $"before {before.InRange * 100:0} %");
            Add("Episodios bajos vs. anterior", "Low episodes vs. previous", $"{stats.Lows.Count - before.Lows.Count:+0;-0;0}",
                $"antes {before.Lows.Count}", $"before {before.Lows.Count}");
        }

        void Say(string es, string en) => a.Insights.Add(L.t(es, en));
        if (stats.Coverage < 0.7)
            Say($"Solo hay {stats.Coverage * 100:0} % de datos en este periodo: toma las cifras como orientativas.",
                $"Only {stats.Coverage * 100:0} % of the period has data: treat the figures as rough.");
        Say($"Tiempo en rango {stats.InRange * 100:0} % (la referencia habitual es más de 70 %).",
            $"Time in range {stats.InRange * 100:0} % (the usual reference is above 70 %).");
        Say($"Por debajo de 70: {(stats.Low + stats.VeryLow) * 100:0.0} % (referencia: menos de 4 %).",
            $"Below 70: {(stats.Low + stats.VeryLow) * 100:0.0} % (reference: under 4 %).");
        Say(stats.Cv <= 36 ? $"Glucosa estable: variabilidad {stats.Cv:0} %." : $"Glucosa variable: {stats.Cv:0} % (se considera estable hasta 36 %).",
            stats.Cv <= 36 ? $"Stable glucose: variability {stats.Cv:0} %." : $"Variable glucose: {stats.Cv:0} % (stable means up to 36 %).");
        void Block(Func<double, bool> outside, string es, string en)
        {
            var worst = slots.Where(s => outside(s.Value)).GroupBy(s => s.Time.Hour / 4)
                .OrderByDescending(g => g.Count()).FirstOrDefault();
            if (worst is null) return;
            int from = worst.Key * 4;
            Say($"{es} se concentran entre las {from} y las {from + 4} h.", $"{en} cluster between {from}:00 and {from + 4}:00.");
        }
        Block(v => v < 70, "Las bajas", "Lows");
        Block(v => v > 180, "Las altas", "Highs");
        if (dawn.Count >= 3 && dawn.Average() > 20)
            Say($"Sueles subir unos {F(dawn.Average())} {set.Unit} entre las 3 y las 7 h.",
                $"You tend to rise about {F(dawn.Average())} {set.Unit} between 3:00 and 7:00.");
        Say("Observaciones automáticas, no un diagnóstico: coméntalas con tu médico.",
            "Automatic observations, not a diagnosis: discuss them with your doctor.");
        return a;
    }
}
