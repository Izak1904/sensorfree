using System.Drawing.Drawing2D;

namespace SensorFree;

/// <summary>La pestaña «Salud» del panel: las mediciones que reenvía el teléfono emparejado.</summary>
sealed partial class MainForm
{
    PhoneData? _health;
    string _healthCode = "", _healthError = "";
    DateTime _healthAt = DateTime.MinValue;
    bool _healthBusy;

    async Task LoadHealthAsync(string code)
    {
        _healthBusy = true;
        try
        {
            var (data, host) = await PhoneLink.GetAsync(code, _settings.PhoneAddress);
            if (IsDisposed) return;
            if (host != _settings.PhoneAddress) { _settings.PhoneAddress = host; _settings.Save(); }
            (_health, _healthError) = (data, "");
        }
        catch (Exception e)
        {
            if (IsDisposed) return;
            _healthError = e is LluException ? e.Message : L.t("No se pudo conectar con el teléfono.", "Could not connect to the phone.");
        }
        finally
        {
            _healthBusy = false;
            _healthAt = DateTime.UtcNow;
        }
        Invalidate();
    }

    void Health(Graphics g)
    {
        var code = _settings.GetPhoneCode();
        if (code != _healthCode) (_health, _healthCode, _healthError, _healthAt) = (null, code, "", DateTime.MinValue);
        var all = new RectangleF(16, ContentTop, 1068, 352);
        if (code.Length == 0)
        {
            Fill(g, all, Card);
            Wrap(g, L.t("Aquí se ven el pulso, el oxígeno, los pasos y demás mediciones de tu teléfono. Primero emparéjalo.",
                "Heart rate, oxygen, steps and the other measurements from your phone show here. Pair it first."), 15, Muted, new(216, 480, 668, 50), true);
            Button(g, new(480, 548, 140, 30), L.t("Emparejar", "Pair"), true, () => { Hide(); BeginInvoke(_pair); });
            return;
        }
        if (!_healthBusy && DateTime.UtcNow - _healthAt > TimeSpan.FromMinutes(1)) _ = LoadHealthAsync(code);

        var series = _health?.Health.Where(h => h.Samples.Count > 0).ToList() ?? [];
        if (series.Count == 0)
        {
            Fill(g, all, Card);
            var text = _healthError.Length > 0 ? _healthError
                : _health is null ? L.t("Conectando con el teléfono…", "Connecting to the phone…")
                : L.t("El teléfono todavía no tiene mediciones que enviar.", "The phone has no measurements to send yet.");
            Wrap(g, text, 15, Muted, new(216, 520, 668, 60), true);
            return;
        }

        // Dos filas; con hasta diez mediciones entran todas sin desplazarse.
        int columns = Math.Max(4, (series.Count + 1) / 2);
        float width = (1068 - (columns - 1) * 8f) / columns;
        for (int i = 0; i < series.Count && i < columns * 2; i++)
            Measure(g, new(16 + i % columns * (width + 8), ContentTop + i / columns * 180, width, 172), series[i]);
        // Si el teléfono deja de contestar, se avisa sin borrar lo último recibido.
        if (_healthError.Length > 0) Write(g, "⚠ " + L.t("el teléfono no responde", "the phone is not answering"), 11, High, 488, 336);
    }

    void Measure(Graphics g, RectangleF r, PhoneSeries series)
    {
        Fill(g, r, Card);
        var (name, unit, _) = PhoneLink.Describe(series.Id);
        bool daily = series.Id is "steps" or "sleep", pair = series.Id == "bp";
        string F(double v) => PhoneLink.Format(series.Id, v);
        string Value(PhoneSample s) => pair ? $"{F(s.A)}/{F(s.B)}" : F(s.A);

        // El teléfono envía 30 días como mucho; los totales diarios necesitan al menos una semana.
        int days = Math.Clamp(Periods[_period], daily ? 7 : 1, 30);
        var to = DateTime.UtcNow;
        var from = to.AddDays(-days);
        var samples = series.Samples.Where(s => s.TimeUtc >= from).ToList();
        // Con pocas horas de datos la línea quedaría aplastada en un borde: la gráfica empieza en la primera medición.
        bool since = !daily && samples.Count > 0 && samples[0].TimeUtc - from > (to - from) / 4;
        if (since) from = samples[0].TimeUtc - (to - samples[0].TimeUtc) / 20;
        var plot = new RectangleF(r.X + 10, r.Y + 92, r.Width - 20, 58);
        float bar = Math.Clamp(plot.Width / (days + 1) - 2, 2, 14);
        float pad = daily ? bar / 2 : 0;
        float X(DateTime t) => plot.X + pad + (float)((t - from) / (to - from)) * (plot.Width - 2 * pad);

        PhoneSample? at = null;
        if (_help is null && r.Contains(_mouse) && samples.Count > 0) at = samples.MinBy(s => Math.Abs(X(s.TimeUtc) - _mouse.X));

        Write(g, name, 12, Muted, r.X + 10, r.Y + 8);
        var shown = at ?? series.Samples[^1];
        float w = Write(g, Value(shown), 26, Ink, r.X + 10, r.Y + 26, FontStyle.Bold);
        if (series.Id != "steps") Write(g, unit, 11, Muted, r.X + 14 + w, r.Y + 40);
        var age = (int)Math.Max(0, (to - shown.TimeUtc).TotalMinutes);
        var when = at is not null ? at.TimeUtc.ToLocalTime().ToString(daily ? "d MMM" : "d MMM HH:mm")
            : age < 90 ? L.t($"hace {age} min", $"{age} min ago")
            : age < 48 * 60 ? L.t($"hace {age / 60} h", $"{age / 60} h ago")
            : L.t($"hace {age / 1440} días", $"{age / 1440} days ago");
        Write(g, when, 11, Muted, r.X + 10, r.Y + 62);

        var range = days == 1 ? "24 h" : L.t($"{days} días", $"{days} days");
        if (since) range = L.t("desde ", "since ") + samples[0].TimeUtc.ToLocalTime().ToString(to - samples[0].TimeUtc < TimeSpan.FromHours(20) ? "HH:mm" : "d MMM");
        if (samples.Count == 0)
        {
            Write(g, L.t("Nada en ", "Nothing in ") + range, 11, Muted, plot.X, plot.Y + 20);
            return;
        }
        var high = samples.Max(s => s.A);
        var low = pair ? samples.Min(s => s.B) : samples.Min(s => s.A);
        var bottom = daily ? 0 : low - Math.Max((high - low) * 0.1, 0.5);
        var top = daily ? Math.Max(high, 1) : high + Math.Max((high - low) * 0.1, 0.5);
        float Y(double v) => plot.Bottom - (float)((v - bottom) / (top - bottom)) * plot.Height;

        var first = Color.FromArgb(57, 135, 229);
        var second = Color.FromArgb(25, 158, 112);
        if (daily)
        {
            using var fill = new SolidBrush(first);
            foreach (var s in samples) g.FillRectangle(fill, X(s.TimeUtc) - bar / 2, Y(s.A), bar, Math.Max(1, plot.Bottom - Y(s.A)));
        }
        else
        {
            // Un hueco largo sin datos corta la línea; los puntos sueltos se ven como puntos.
            var gap = TimeSpan.FromHours(Math.Max(2, days * 2));
            void Line(Func<PhoneSample, double> value, Color color)
            {
                using var pen = new Pen(color, 1.6f) { LineJoin = LineJoin.Round };
                var run = new List<PointF>();
                void Flush()
                {
                    if (run.Count > 1) g.DrawLines(pen, run.ToArray());
                    else if (run.Count == 1) Fill(g, new(run[0].X - 2, run[0].Y - 2, 4, 4), color, 2);
                    run.Clear();
                }
                for (int i = 0; i < samples.Count; i++)
                {
                    if (i > 0 && samples[i].TimeUtc - samples[i - 1].TimeUtc > gap) Flush();
                    run.Add(new(X(samples[i].TimeUtc), Y(value(samples[i]))));
                }
                Flush();
                if (samples.Count <= 12) foreach (var s in samples) Fill(g, new(X(s.TimeUtc) - 2.5f, Y(value(s)) - 2.5f, 5, 5), color, 3);
            }
            Line(s => s.A, first);
            if (pair) Line(s => s.B, second);
        }
        if (at is not null)
        {
            using var cross = new Pen(Muted) { DashStyle = DashStyle.Dot };
            g.DrawLine(cross, X(at.TimeUtc), plot.Y, X(at.TimeUtc), plot.Bottom);
            Fill(g, new(X(at.TimeUtc) - 3, Y(at.A) - 3, 6, 6), Ink, 3);
        }
        Write(g, L.t($"mín {F(low)} · máx {F(high)}", $"min {F(low)} · max {F(high)}"), 10, Muted, r.X + 10, r.Y + 154);
        TextRight(g, range, 10, Muted, r.Right - 10, r.Y + 154);
    }
}
