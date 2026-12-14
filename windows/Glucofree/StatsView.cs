using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Globalization;

namespace Glucofree;

/// <summary>Dibuja la página de estadísticas en coordenadas lógicas de 720 px de ancho.</summary>
static class StatsPainter
{
    public const int Width = 720;
    static readonly Color VeryLow = Color.FromArgb(235, 64, 72), Low = Color.FromArgb(255, 112, 67),
        Good = Color.FromArgb(46, 196, 122), High = Color.FromArgb(246, 173, 37), VeryHigh = Color.FromArgb(214, 118, 20),
        Line = Color.FromArgb(96, 165, 250), Card = Color.FromArgb(27, 34, 51);
    public static readonly RectangleF HourChart = new(56, 480, 640, 170);

    static int ExtraHeight(Analysis? a) => a is null ? 0 : 90 + 22 * a.Insights.Count + 24 * a.Metrics.Count;

    public static int Height(Stats? s, Analysis? a) => s is null ? 200 : 740 + ExtraHeight(a) + 26 * s.Days.Count + 20;

    static void Text(Graphics g, string text, float px, Color color, float x, float y, FontStyle style = FontStyle.Regular)
    {
        using var font = new Font("Segoe UI", px, style, GraphicsUnit.Pixel);
        using var brush = new SolidBrush(color);
        g.DrawString(text, font, brush, x, y, StringFormat.GenericTypographic);
    }

    static string Duration(int minutes) => minutes < 60 ? $"{minutes} min" : $"{minutes / 60} h {minutes % 60:00} min";

    public static void Paint(Graphics g, Settings set, Stats? s, Analysis? analysis, string sensor, int? hover, List<(RectangleF Area, string Name)>? hits = null)
    {
        // Zonas que al pulsarlas muestran su explicación.
        hits?.Clear();
        void Hit(float x, float y, float width, float height, string name) => hits?.Add((new RectangleF(x, y, width, height), name));
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.AntiAliasGridFit;
        var muted = Draw.Muted;
        if (s is null)
        {
            Text(g, L.t("Todavía no hay lecturas guardadas en este periodo.", "No readings stored for this period yet."), 16, muted, 24, 30);
            return;
        }
        string F(double mgdl) => mgdl <= 0 ? "--" : set.Format((int)Math.Round(mgdl));

        (string, string, string)[] tiles =
        [
            (L.t("Promedio", "Average"), F(s.Mean), set.Unit),
            ("GMI (≈ A1c)", $"{s.Gmi:0.0} %", s.DaysWithData < 14 ? L.t("orientativo: menos de 14 días", "rough: under 14 days") : L.t("estimación", "estimate")),
            (L.t("Variabilidad (CV)", "Variability (CV)"), $"{s.Cv:0} %", L.t("estable si ≤ 36 %", "stable if ≤ 36 %")),
            (L.t("Desviación", "Std. deviation"), F(s.Sd), set.Unit),
            (L.t("Mediana", "Median"), F(s.Median), set.Unit),
            (L.t("Mínima", "Lowest"), set.Format(s.Min), set.Unit),
            (L.t("Máxima", "Highest"), set.Format(s.Max), set.Unit),
            (L.t("Datos disponibles", "Data coverage"), $"{s.Coverage * 100:0} %", L.t($"{s.DaysWithData} días con datos", $"{s.DaysWithData} days with data")),
        ];
        for (int i = 0; i < tiles.Length; i++)
        {
            var r = new RectangleF(16 + i % 4 * 174, 12 + i / 4 * 90, 166, 82);
            Hit(r.X, r.Y, r.Width, r.Height, tiles[i].Item1);
            using (var brush = new SolidBrush(Card))
            using (var path = Draw.Rounded(r, 8)) g.FillPath(brush, path);
            Text(g, tiles[i].Item1, 12, muted, r.X + 10, r.Y + 8);
            Text(g, tiles[i].Item2, 28, Color.White, r.X + 10, r.Y + 26, FontStyle.Bold);
            Text(g, tiles[i].Item3, 11, muted, r.X + 10, r.Y + 62);
        }

        Text(g, L.t("Tiempo en rango", "Time in range"), 17, Color.White, 16, 200, FontStyle.Bold);
        Hit(16, 198, 688, 50, L.t("Tiempo en rango", "Time in range"));
        (string, double, Color)[] ranges =
        [
            (L.t("Muy alta", "Very high") + $" > {set.Format(250)}", s.VeryHigh, VeryHigh),
            (L.t("Alta", "High") + $" {set.Format(181)}–{set.Format(250)}", s.High, High),
            (L.t("En rango", "In range") + $" {set.Format(70)}–{set.Format(180)}", s.InRange, Good),
            (L.t("Baja", "Low") + $" {set.Format(54)}–{set.Format(69)}", s.Low, Low),
            (L.t("Muy baja", "Very low") + $" < {set.Format(54)}", s.VeryLow, VeryLow),
        ];
        float x = 16;
        foreach (var (_, share, color) in Enumerable.Reverse(ranges))
        {
            float w = (float)share * 688;
            if (w <= 0) continue;
            using var brush = new SolidBrush(color);
            g.FillRectangle(brush, x, 228, Math.Max(1, w - 2), 18);
            x += w;
        }
        for (int i = 0; i < ranges.Length; i++)
        {
            var (name, share, color) = ranges[i];
            float y = 256 + i * 22;
            Hit(16, y, 440, 22, name);
            using (var brush = new SolidBrush(color)) g.FillEllipse(brush, 18, y + 4, 9, 9);
            Text(g, name, 13, Color.White, 36, y);
            Text(g, $"{share * 100:0.0} %", 13, Color.White, 210, y, FontStyle.Bold);
            Text(g, Duration((int)Math.Round(share * 1440)) + L.t(" al día", " a day"), 13, muted, 280, y);
        }

        Hit(476, 254, 228, 58, L.t("Bajas", "Lows"));
        Hit(476, 314, 228, 58, L.t("Altas", "Highs"));
        Hit(16, 380, 460, 20, L.t("Noche", "Night"));
        if (sensor.Length > 0) Hit(16, 401, 460, 20, "Sensor");
        Hit(16, 426, 688, 26, L.t("Patrón por hora del día", "Pattern by hour of day"));
        Text(g, L.t("Bajas (< ", "Lows (< ") + set.Format(70) + ")", 13, muted, 480, 256);
        Text(g, L.t($"{s.Lows.Count} episodios", $"{s.Lows.Count} episodes"), 17, Color.White, 480, 272, FontStyle.Bold);
        Text(g, L.t("el más largo ", "longest ") + Duration(s.Lows.LongestMinutes), 12, muted, 480, 294);
        Text(g, L.t("Altas (> ", "Highs (> ") + set.Format(180) + ")", 13, muted, 480, 316);
        Text(g, L.t($"{s.Highs.Count} episodios", $"{s.Highs.Count} episodes"), 17, Color.White, 480, 332, FontStyle.Bold);
        Text(g, L.t("el más largo ", "longest ") + Duration(s.Highs.LongestMinutes), 12, muted, 480, 354);

        Text(g, L.t($"Noche (0–6 h): {F(s.Night)}     Día (6–24 h): {F(s.Daytime)}", $"Night (0–6 h): {F(s.Night)}     Day (6–24 h): {F(s.Daytime)}") + " " + set.Unit,
            13, Color.White, 16, 382);
        Text(g, sensor, 13, muted, 16, 402);

        Text(g, L.t("Patrón por hora del día", "Pattern by hour of day"), 17, Color.White, 16, 428, FontStyle.Bold);
        Text(g, L.t("línea: mediana · banda oscura: 50 % · clara: 80 %", "line: median · dark band: 50 % · light: 80 %"), 12, muted, 320, 433);
        var a = HourChart;
        float max = (float)Math.Max(250, s.Hours.Max(h => h.P90) + 20), min = 40;
        float X(int hour) => a.X + hour / 23f * a.Width;
        float Y(double v) => a.Bottom - ((float)Math.Clamp(v, min, max) - min) / (max - min) * a.Height;
        using (var guide = new Pen(Color.FromArgb(70, muted)))
            foreach (var v in new[] { 70, 180 })
            {
                g.DrawLine(guide, a.X, Y(v), a.Right, Y(v));
                Text(g, set.Format(v), 11, muted, 20, Y(v) - 7);
            }
        // Las horas sin datos cortan la banda y la línea.
        var runs = new List<List<Hour>>();
        foreach (var h in s.Hours)
        {
            if (runs.Count == 0 || h.Of != runs[^1][^1].Of + 1) runs.Add([]);
            runs[^1].Add(h);
        }
        void Band(List<Hour> run, Func<Hour, double> top, Func<Hour, double> bottom, int alpha)
        {
            var points = run.Select(h => new PointF(X(h.Of), Y(top(h))))
                .Concat(run.AsEnumerable().Reverse().Select(h => new PointF(X(h.Of), Y(bottom(h))))).ToArray();
            using var brush = new SolidBrush(Color.FromArgb(alpha, Line));
            g.FillPolygon(brush, points);
        }
        foreach (var run in runs)
        {
            if (run.Count == 1)
            {
                using var dot = new SolidBrush(Line);
                g.FillEllipse(dot, X(run[0].Of) - 3, Y(run[0].Median) - 3, 6, 6);
                continue;
            }
            Band(run, h => h.P90, h => h.P10, 40);
            Band(run, h => h.P75, h => h.P25, 80);
            using var pen = new Pen(Line, 2);
            g.DrawLines(pen, run.Select(h => new PointF(X(h.Of), Y(h.Median))).ToArray());
        }
        for (int h = 0; h < 24; h += 3) Text(g, $"{h}h", 11, muted, X(h) - 6, a.Bottom + 6);
        if (hover is { } over && s.Hours.FirstOrDefault(h => h.Of == over) is { } at)
        {
            using var pen = new Pen(Color.White);
            g.DrawLine(pen, X(at.Of), a.Y, X(at.Of), a.Bottom);
            Text(g, L.t($"{at.Of}:00 · mediana {F(at.Median)} · el 50 % entre {F(at.P25)} y {F(at.P75)}", $"{at.Of}:00 · median {F(at.Median)} · 50 % between {F(at.P25)} and {F(at.P75)}"),
                13, Color.White, 56, 456);
        }

        float top = 690;
        if (analysis is not null)
        {
            Text(g, L.t("Observaciones", "Observations"), 17, Color.White, 16, top, FontStyle.Bold);
            Hit(16, top, 300, 26, L.t("Observaciones", "Observations"));
            top += 30;
            foreach (var line in analysis.Insights)
            {
                Text(g, "• " + line, 13, Color.White, 16, top);
                top += 22;
            }
            top += 16;
            Text(g, L.t("Análisis avanzado", "Advanced analysis"), 17, Color.White, 16, top, FontStyle.Bold);
            Hit(16, top, 300, 26, L.t("Análisis avanzado", "Advanced analysis"));
            top += 30;
            foreach (var m in analysis.Metrics)
            {
                Hit(16, top, 688, 24, m.Name);
                Text(g, m.Name, 13, muted, 16, top);
                Text(g, m.Value, 13, Color.White, 280, top, FontStyle.Bold);
                Text(g, m.Note, 13, muted, 420, top);
                top += 24;
            }
            top += 14;
        }

        Text(g, L.t("Día a día", "Day by day"), 17, Color.White, 16, top, FontStyle.Bold);
        Hit(16, top, 688, 46, L.t("Día a día", "Day by day"));
        float[] cols = [16, 160, 250, 330, 410, 510, 570, 640];
        string[] head = [L.t("Fecha", "Date"), L.t("Promedio", "Average"), L.t("Mín", "Min"), L.t("Máx", "Max"),
            L.t("En rango", "In range"), L.t("Bajas", "Lows"), L.t("Altas", "Highs"), L.t("Datos", "Data")];
        for (int i = 0; i < head.Length; i++) Text(g, head[i], 12, muted, cols[i], top + 28);
        float row = top + 50;
        var culture = CultureInfo.GetCultureInfo(L.English ? "en-US" : "es-ES");
        foreach (var d in s.Days)
        {
            string[] cells = [d.Date.ToString("ddd d MMM", culture), F(d.Average), set.Format(d.Min), set.Format(d.Max),
                $"{d.InRange * 100:0} %", d.Lows.ToString(), d.Highs.ToString(), $"{d.Coverage * 100:0} %"];
            for (int i = 0; i < cells.Length; i++) Text(g, cells[i], 13, Color.White, cols[i], row);
            row += 26;
        }
    }
}

/// <summary>La ventana principal: lectura y gráfica arriba, estadísticas y análisis debajo.</summary>
sealed class MainForm : Form
{
    static readonly int[] Periods = [1, 7, 14, 30, 90];
    readonly Settings _settings;
    readonly Func<HistoryStore> _history;
    readonly Func<(Snapshot? Snapshot, string? Error)> _state;
    readonly Func<string> _sensor;
    readonly GraphWindow _view = new();
    readonly ComboBox _period = new() { DropDownStyle = ComboBoxStyle.DropDownList, Width = 140 };
    readonly Panel _scroll = new() { Dock = DockStyle.Fill, AutoScroll = true, BackColor = Draw.Background };
    readonly Surface _live = new() { Dock = DockStyle.Top, BackColor = Draw.Background };
    readonly Surface _surface = new();
    Stats? _stats;
    Analysis? _analysis;
    int? _hover;
    readonly List<(RectangleF Area, string Name)> _hits = [];
    (HistoryStore?, DateTime?) _shown;

    sealed class Surface : Control
    {
        public Surface()
        {
            DoubleBuffered = true;
            SetStyle(ControlStyles.Selectable, true); // para recibir la rueda del ratón
        }
    }

    float Factor => DeviceDpi / 96f;
    int Days => Periods[_period.SelectedIndex];

    public MainForm(Settings settings, Func<HistoryStore> history, Func<(Snapshot?, string?)> state, Func<string> sensor, Action configure)
    {
        (_settings, _history, _state, _sensor) = (settings, history, state, sensor);
        Text = "Glucofree";
        Font = new Font("Segoe UI", 9.5f);
        Icon = Draw.TrayIcon("G", Level.InRange, 32);
        StartPosition = FormStartPosition.CenterScreen;
        var screen = Screen.FromPoint(Cursor.Position).WorkingArea;
        ClientSize = new Size((StatsPainter.Width + 24) * DeviceDpi / 96, Math.Min(960 * DeviceDpi / 96, screen.Height - 60));

        _period.Items.AddRange([L.t("Últimas 24 h", "Last 24 h"), L.t("7 días", "7 days"), L.t("14 días", "14 days"),
            L.t("30 días", "30 days"), L.t("90 días", "90 days")]);
        _period.SelectedIndex = 1;
        _period.SelectedIndexChanged += (_, _) => Reload();
        var export = new Button { Text = L.t("Exportar CSV…", "Export CSV…"), AutoSize = true };
        export.Click += (_, _) => Export();
        var setup = new Button { Text = L.t("Configuración…", "Settings…"), AutoSize = true };
        // Al guardar, la ventana puede cerrarse y abrirse de nuevo: se llama fuera del clic.
        setup.Click += (_, _) => BeginInvoke(configure);
        var bar = new FlowLayoutPanel { Dock = DockStyle.Top, AutoSize = true, Padding = new Padding(8) };
        var hint = new Label { Text = L.t("Clic en una estadística: qué significa", "Click a statistic: what it means"), AutoSize = true, Margin = new Padding(12, 8, 0, 0) };
        bar.Controls.AddRange([_period, export, setup, hint]);

        _scroll.Controls.Add(_surface);
        Controls.Add(_scroll);
        Controls.Add(bar);
        Controls.Add(_live);

        _live.Height = (int)(Draw.PanelSize.Height * Factor);
        _live.Paint += (_, e) =>
        {
            var now = DateTime.UtcNow;
            var to = now - _view.Back;
            var (snapshot, error) = _state();
            Draw.Panel(e.Graphics, Factor, _settings, snapshot, _history().Between(to.AddHours(-_view.Hours), to), _view, error, now);
        };
        SetupGraphMouse();

        _surface.Paint += (_, e) =>
        {
            e.Graphics.ScaleTransform(Factor, Factor);
            StatsPainter.Paint(e.Graphics, _settings, _stats, _analysis, _sensor(), _hover, _hits);
        };
        _surface.MouseMove += (_, e) =>
        {
            float x = e.X / Factor, y = e.Y / Factor;
            var a = StatsPainter.HourChart;
            int? hour = a.Contains(x, y) ? (int)Math.Round((x - a.X) / a.Width * 23) : null;
            if (hour != _hover) { _hover = hour; _surface.Invalidate(); }
            _surface.Cursor = HitAt(x, y) is null ? Cursors.Default : Cursors.Hand;
        };
        _surface.MouseClick += (_, e) =>
        {
            if (e.Button == MouseButtons.Left && HitAt(e.X / Factor, e.Y / Factor) is { } name && Glossary.Explain(name) is { } text)
                MessageBox.Show(this, text, name);
        };
        _surface.MouseEnter += (_, _) => _scroll.Focus();
        Load += (_, _) => Reload();
    }

    string? HitAt(float x, float y) => _hits.FirstOrDefault(h => h.Area.Contains(x, y)).Name;

    void SetupGraphMouse()
    {
        _live.MouseEnter += (_, _) => _live.Focus();
        _live.MouseLeave += (_, _) => { _view.CursorUtc = null; _live.Invalidate(); };
        _live.MouseMove += (_, e) =>
        {
            float x = e.X / Factor, y = e.Y / Factor;
            var a = Draw.GraphArea;
            _view.CursorUtc = a.Contains(x, y)
                ? (DateTime.UtcNow - _view.Back).AddHours(-_view.Hours * (1 - (x - a.X) / a.Width)) : null;
            _live.Invalidate();
        };
        _live.MouseWheel += (_, e) =>
        {
            int step = Math.Sign(e.Delta);
            if (ModifierKeys.HasFlag(Keys.Control)) _view.Zoom(-step);
            else _view.Scroll(step);
            _live.Invalidate();
        };
        _live.MouseClick += (_, e) =>
        {
            if (e.Button != MouseButtons.Right) return;
            _view.Back = TimeSpan.Zero;
            _live.Invalidate();
        };
    }

    /// <summary>Repinta la lectura y recalcula las estadísticas solo cuando llega una nueva.</summary>
    public void UpdateData()
    {
        _live.Invalidate();
        if (IsHandleCreated && _shown != (_history(), _state().Snapshot?.Current.TimeUtc)) Reload(keepPosition: true);
    }

    void Reload(bool keepPosition = false)
    {
        var now = DateTime.UtcNow;
        _shown = (_history(), _state().Snapshot?.Current.TimeUtc);
        var current = _history().Between(now.AddDays(-Days), now);
        _stats = Stats.Compute(current, Days);
        _analysis = Analysis.Compute(current, _history().Between(now.AddDays(-2 * Days), now.AddDays(-Days)), Days, _settings);
        if (!keepPosition) _scroll.AutoScrollPosition = Point.Empty;
        _surface.Size = new Size((int)(StatsPainter.Width * Factor), (int)(StatsPainter.Height(_stats, _analysis) * Factor));
        _surface.Invalidate();
    }

    void Export()
    {
        using var dialog = new SaveFileDialog { Filter = "CSV|*.csv", FileName = $"glucofree-{DateTime.Now:yyyy-MM-dd}.csv" };
        if (dialog.ShowDialog(this) != DialogResult.OK) return;
        try { _history().ExportCsv(dialog.FileName, DateTime.UtcNow.AddDays(-Days)); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { MessageBox.Show(this, e.Message, Text); }
    }
}
