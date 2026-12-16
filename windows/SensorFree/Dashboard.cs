using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Globalization;
using System.Runtime.InteropServices;

namespace SensorFree;

/// <summary>
/// La ventana principal: un panel oscuro sin marco junto a la bandeja. Arriba la lectura y la gráfica;
/// abajo, resumen, análisis y día a día. Todo se pinta en coordenadas lógicas y se escala a la pantalla.
/// </summary>
sealed partial class MainForm : Form
{
    public static readonly Size Logical = new(1100, 736);
    static readonly int[] Periods = [1, 7, 14, 30, 90];

    static readonly Color Card = Color.FromArgb(26, 33, 50), Chip = Color.FromArgb(37, 46, 68), Ink = Color.White,
        Muted = Draw.Muted, Accent = Color.FromArgb(96, 165, 250), Good = Color.FromArgb(46, 196, 122),
        VeryLow = Color.FromArgb(235, 64, 72), Low = Color.FromArgb(255, 112, 67),
        High = Color.FromArgb(246, 173, 37), VeryHigh = Color.FromArgb(214, 118, 20);

    const float ContentTop = 368;
    const int DayRows = 13;

    readonly Settings _settings;
    readonly Func<HistoryStore> _history;
    readonly Func<(Snapshot? Snapshot, string? Error)> _state;
    readonly Func<string> _sensor;
    readonly Action _configure, _pair;
    readonly GraphWindow _view = new();
    readonly List<(RectangleF Area, Action Click)> _hits = [];

    Stats? _stats;
    Analysis? _analysis;
    (HistoryStore?, DateTime?) _shown;
    int _period = 1, _dayOffset;
    public int Tab;
    (string Title, string Text)? _help;
    PointF _mouse = new(-1, -1);
    float _scale = 1;
    bool _dialog;

    /// <summary>Cuándo se ocultó, para que el clic que la cierra no la vuelva a abrir.</summary>
    public DateTime HiddenAt { get; private set; } = DateTime.MinValue;

    public MainForm(Settings settings, Func<HistoryStore> history, Func<(Snapshot?, string?)> state, Func<string> sensor, Action configure, Action pair)
    {
        (_settings, _history, _state, _sensor, _configure, _pair) = (settings, history, state, sensor, configure, pair);
        Text = "SensorFree";
        Icon = Draw.TrayIcon("G", Level.InRange, 32);
        FormBorderStyle = FormBorderStyle.None;
        AutoScaleMode = AutoScaleMode.None;
        StartPosition = FormStartPosition.Manual;
        ShowInTaskbar = false;
        TopMost = true;
        DoubleBuffered = true;
        KeyPreview = true;
        BackColor = Draw.Background;
        Reload();
    }

    protected override CreateParams CreateParams
    {
        get
        {
            var p = base.CreateParams;
            p.ClassStyle |= 0x20000; // sombra
            return p;
        }
    }

    [DllImport("dwmapi.dll")] static extern int DwmSetWindowAttribute(IntPtr window, int attribute, ref int value, int size);

    protected override void OnHandleCreated(EventArgs e)
    {
        base.OnHandleCreated(e);
        int round = 2; // esquinas redondeadas en Windows 11; Windows 10 lo ignora
        DwmSetWindowAttribute(Handle, 33, ref round, sizeof(int));
    }

    /// <summary>La coloca abajo a la derecha del monitor indicado, encogida si hace falta para que quepa.</summary>
    public void Place(Screen screen)
    {
        var area = screen.WorkingArea;
        Location = area.Location; // primero al monitor, para leer su escala
        _scale = Math.Min(DeviceDpi / 96f, Math.Min((area.Width - 16f) / Logical.Width, (area.Height - 16f) / Logical.Height));
        ClientSize = new Size((int)(Logical.Width * _scale), (int)(Logical.Height * _scale));
        Location = new Point(area.Right - Width - 8, area.Bottom - Height - 8);
        _view.Back = TimeSpan.Zero;
        _view.CursorUtc = null;
        _help = null;
        Invalidate();
    }

    /// <summary>Repinta la lectura y recalcula las estadísticas solo cuando llega una nueva.</summary>
    public void UpdateData()
    {
        if (_shown != (_history(), _state().Snapshot?.Current.TimeUtc)) Reload();
        Invalidate();
    }

    void Reload()
    {
        var now = DateTime.UtcNow;
        int days = Periods[_period];
        _shown = (_history(), _state().Snapshot?.Current.TimeUtc);
        var current = _history().Between(now.AddDays(-days), now);
        _stats = Stats.Compute(current, days);
        _analysis = Analysis.Compute(current, _history().Between(now.AddDays(-2 * days), now.AddDays(-days)), days, _settings);
        _dayOffset = Math.Clamp(_dayOffset, 0, Math.Max(0, (_stats?.Days.Count ?? 0) - DayRows));
        Invalidate();
    }

    // ---------- Interacción ----------

    PointF ToLogical(Point p) => new(p.X / _scale, p.Y / _scale);

    int HitAt(PointF p) => _hits.FindLastIndex(h => h.Area.Contains(p));

    protected override void OnDeactivate(EventArgs e)
    {
        base.OnDeactivate(e);
        if (_dialog || !Visible) return;
        HiddenAt = DateTime.UtcNow;
        Hide();
    }

    protected override void OnKeyDown(KeyEventArgs e)
    {
        base.OnKeyDown(e);
        if (e.KeyCode != Keys.Escape) return;
        if (_help is null) Hide();
        else { _help = null; Invalidate(); }
    }

    [DllImport("user32.dll")] static extern bool ReleaseCapture();
    [DllImport("user32.dll")] static extern IntPtr SendMessage(IntPtr window, int message, IntPtr w, IntPtr l);

    protected override void OnMouseDown(MouseEventArgs e)
    {
        base.OnMouseDown(e);
        var p = ToLogical(e.Location);
        if (e.Button == MouseButtons.Right) { _view.Back = TimeSpan.Zero; Invalidate(); return; }
        if (e.Button != MouseButtons.Left) return;
        if (_help is not null) { _help = null; Invalidate(); return; }
        if (HitAt(p) is var i and >= 0) { _hits[i].Click(); Invalidate(); return; }
        if (p.Y > 52) return;
        ReleaseCapture();
        SendMessage(Handle, 0xA1, 2, 0); // arrastrar por la cabecera
    }

    protected override void OnMouseMove(MouseEventArgs e)
    {
        base.OnMouseMove(e);
        _mouse = ToLogical(e.Location);
        var a = GraphArea;
        _view.CursorUtc = _help is null && a.Contains(_mouse)
            ? (DateTime.UtcNow - _view.Back).AddHours(-_view.Hours * (1 - (_mouse.X - a.X) / a.Width)) : null;
        Cursor = _help is not null || HitAt(_mouse) >= 0 ? Cursors.Hand : Cursors.Default;
        Invalidate();
    }

    protected override void OnMouseLeave(EventArgs e)
    {
        base.OnMouseLeave(e);
        _mouse = new(-1, -1);
        _view.CursorUtc = null;
        Invalidate();
    }

    protected override void OnMouseWheel(MouseEventArgs e)
    {
        base.OnMouseWheel(e);
        if (_help is not null) return;
        int step = Math.Sign(e.Delta);
        var p = ToLogical(e.Location);
        if (p.Y >= ContentTop - 40)
        {
            if (Tab == 2) _dayOffset = Math.Clamp(_dayOffset - step * 3, 0, Math.Max(0, (_stats?.Days.Count ?? 0) - DayRows));
        }
        else if (ModifierKeys.HasFlag(Keys.Control)) _view.Zoom(-step);
        else _view.Scroll(step);
        Invalidate();
    }

    void Export()
    {
        _dialog = true;
        using var dialog = new SaveFileDialog { Filter = "CSV|*.csv", FileName = $"sensorfree-{DateTime.Now:yyyy-MM-dd}.csv" };
        if (dialog.ShowDialog(this) == DialogResult.OK)
        {
            try { _history().ExportCsv(dialog.FileName, DateTime.UtcNow.AddDays(-Periods[_period])); }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException) { MessageBox.Show(this, e.Message, Text); }
        }
        _dialog = false;
    }

    // ---------- Dibujo ----------

    static readonly RectangleF GraphArea = new(306, 118, 760, 178);

    protected override void OnPaint(PaintEventArgs e) => Render(e.Graphics, _scale);

    static Font FontOf(float px, FontStyle style) => new("Segoe UI", px, style, GraphicsUnit.Pixel);

    static float Write(Graphics g, string text, float px, Color color, float x, float y, FontStyle style = FontStyle.Regular)
    {
        using var font = FontOf(px, style);
        using var brush = new SolidBrush(color);
        g.DrawString(text, font, brush, x, y, StringFormat.GenericTypographic);
        return g.MeasureString(text, font, PointF.Empty, StringFormat.GenericTypographic).Width;
    }

    static void TextRight(Graphics g, string text, float px, Color color, float right, float y, FontStyle style = FontStyle.Regular)
    {
        using var font = FontOf(px, style);
        Write(g, text, px, color, right - g.MeasureString(text, font, PointF.Empty, StringFormat.GenericTypographic).Width, y, style);
    }

    static void Wrap(Graphics g, string text, float px, Color color, RectangleF box, bool centered = false)
    {
        using var font = FontOf(px, FontStyle.Regular);
        using var brush = new SolidBrush(color);
        using var format = new StringFormat { Alignment = centered ? StringAlignment.Center : StringAlignment.Near, Trimming = StringTrimming.EllipsisWord };
        g.DrawString(text, font, brush, box, format);
    }

    static void Fill(Graphics g, RectangleF r, Color color, float radius = 10)
    {
        using var brush = new SolidBrush(color);
        using var path = Draw.Rounded(r, Math.Min(radius, r.Height / 2));
        g.FillPath(brush, path);
    }

    /// <summary>Tarjeta o fila que, si tiene explicación, se ilumina al pasar y la muestra al pulsar.</summary>
    void Explain(Graphics g, RectangleF r, string name, bool card = true)
    {
        var text = Glossary.Explain(name);
        bool over = text is not null && _help is null && r.Contains(_mouse);
        if (card) Fill(g, r, over ? Chip : Card);
        else if (over) Fill(g, r, Chip, 6);
        if (text is not null) _hits.Add((r, () => _help = (name, text)));
    }

    void Button(Graphics g, RectangleF r, string label, bool active, Action click)
    {
        bool over = _help is null && r.Contains(_mouse);
        Fill(g, r, active ? Accent : over ? Color.FromArgb(55, 68, 98) : Chip, r.Height / 2);
        using var font = FontOf(12, FontStyle.Bold);
        using var brush = new SolidBrush(active ? Color.FromArgb(12, 18, 28) : Ink);
        using var format = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString(label, font, brush, r, format);
        _hits.Add((r, click));
    }

    public void Render(Graphics g, float scale)
    {
        g.ScaleTransform(scale, scale);
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.AntiAliasGridFit;
        g.Clear(Draw.Background);
        _hits.Clear();

        Header(g);
        Reading(g);
        Graph(g);

        string[] tabs = [L.t("Resumen", "Summary"), L.t("Análisis", "Analysis"), L.t("Día a día", "Day by day"), L.t("Salud", "Health")];
        for (int i = 0; i < tabs.Length; i++)
        {
            int tab = i;
            Button(g, new(16 + i * 116, 328, 108, 28), tabs[i], Tab == i, () => Tab = tab);
        }
        TextRight(g, L.t("Pulsa cualquier dato para ver qué significa · No es una app médica", "Click any figure to see what it means · Not a medical app"), 11, Muted, 1084, 336);

        // Las mediciones del teléfono no dependen de que haya glucosa guardada.
        if (Tab == 3) Health(g);
        else if (_stats is not { } s || _analysis is not { } a)
        {
            Fill(g, new(16, ContentTop, 1068, 352), Card);
            Wrap(g, L.t("Todavía no hay lecturas guardadas en este periodo.", "No readings stored for this period yet."), 15, Muted, new(16, 520, 1068, 40), true);
        }
        else if (Tab == 0) Summary(g, s, a);
        else if (Tab == 1) Metrics(g, a);
        else Days(g, s);

        Help(g);
        using var border = new Pen(Color.FromArgb(55, 68, 98));
        g.DrawRectangle(border, 0, 0, Logical.Width - 1, Logical.Height - 1);
    }

    void Header(Graphics g)
    {
        Fill(g, new(16, 18, 16, 16), Good, 8);
        float w = Write(g, "SensorFree", 18, Ink, 40, 15, FontStyle.Bold);
        Write(g, L.Version + (_settings.Demo ? " · DEMO" : ""), 11, Muted, 48 + w, 22);

        string[] periods = ["24 h", L.t("7 días", "7 days"), L.t("14 días", "14 days"), L.t("30 días", "30 days"), L.t("90 días", "90 days")];
        for (int i = 0; i < periods.Length; i++)
        {
            int period = i;
            Button(g, new(390 + i * 74, 12, 68, 28), periods[i], _period == i, () => { _period = period; _dayOffset = 0; Reload(); });
        }
        Button(g, new(272, 12, 108, 28), L.t("☕ Donar", "☕ Donate"), false, () => System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(L.DonateUrl) { UseShellExecute = true }));
        Button(g, new(782, 12, 108, 28), L.t("Exportar CSV", "Export CSV"), false, () => BeginInvoke(Export));
        // Al guardar, la ventana se vuelve a crear: se llama fuera del clic.
        Button(g, new(898, 12, 140, 28), L.t("Configuración", "Settings"), false, () => { Hide(); BeginInvoke(_configure); });
        Button(g, new(1052, 12, 32, 28), "✕", false, Hide);
    }

    void Reading(Graphics g)
    {
        Fill(g, new(16, 56, 262, 260), Card);
        var (snap, error) = _state();
        if (snap is null)
        {
            Wrap(g, error ?? L.t("Conectando…", "Connecting…"), 13, Muted, new(30, 90, 234, 180));
            return;
        }
        var now = DateTime.UtcNow;
        var r = snap.Current;
        var level = _settings.LevelOf(r, now);
        var color = Draw.ColorOf(level);
        float w = Write(g, _settings.Format(r.Mgdl), 82, color, 30, 56, FontStyle.Bold);
        if (level != Level.Stale) Write(g, r.Arrow, 48, Ink, 40 + w, 84, FontStyle.Bold);
        Write(g, _settings.Unit, 13, Muted, 32, 158);

        var label = level switch
        {
            Level.Stale => L.t("Sin datos recientes", "No recent data"),
            Level.UrgentLow => L.t("Muy baja", "Very low"),
            Level.Low => L.t("Baja", "Low"),
            Level.High => L.t("Alta", "High"),
            _ => L.t("En rango", "In range"),
        };
        using (var font = FontOf(14, FontStyle.Bold))
        {
            float width = g.MeasureString(label, font, PointF.Empty, StringFormat.GenericTypographic).Width + 28;
            Fill(g, new(30, 184, width, 28), color, 14);
            Write(g, label, 14, Color.FromArgb(12, 18, 28), 44, 188, FontStyle.Bold);
        }
        int age = r.AgeMinutes(now);
        Write(g, age == 0 ? L.t("ahora mismo", "just now") : L.t($"hace {age} min", $"{age} min ago"), 13, Ink, 32, 224);
        if (error is not null) Write(g, L.t("⚠ sin conexión", "⚠ offline"), 12, High, 32, 244);
        Wrap(g, _sensor(), 12, Muted, new(29, 268, 236, 40));
    }

    void Graph(Graphics g)
    {
        Fill(g, new(290, 56, 794, 260), Card);
        Write(g, L.t("Glucosa", "Glucose"), 14, Ink, 306, 68, FontStyle.Bold);
        Write(g, L.t("rueda: moverse · Ctrl+rueda: zoom", "wheel: move · Ctrl+wheel: zoom"), 11, Muted, 376, 71);
        for (int i = 0; i < GraphWindow.Spans.Length; i++)
        {
            int hours = GraphWindow.Spans[i];
            Button(g, new(716 + i * 50, 64, 46, 24), $"{hours} h", _view.Hours == hours, () => { _view.Hours = hours; _view.CursorUtc = null; });
        }
        Button(g, new(926, 64, 34, 24), "◀", false, () => _view.Scroll(1));
        Button(g, new(964, 64, 70, 24), L.t("Ahora", "Now"), false, () => _view.Back = TimeSpan.Zero);
        Button(g, new(1038, 64, 34, 24), "▶", false, () => _view.Scroll(-1));

        var now = DateTime.UtcNow;
        var to = now - _view.Back;
        Draw.Graph(g, GraphArea, _settings, _history().Between(to.AddHours(-_view.Hours), to), _view, now);
    }

    static string Duration(int minutes) => minutes < 60 ? $"{minutes} min" : $"{minutes / 60} h {minutes % 60:00} min";

    string Format(double mgdl) => mgdl <= 0 ? "--" : _settings.Format((int)Math.Round(mgdl));

    void Summary(Graphics g, Stats s, Analysis a)
    {
        (string Name, string Value, string Note)[] tiles =
        [
            (L.t("Promedio", "Average"), Format(s.Mean), _settings.Unit),
            ("GMI (≈ A1c)", $"{s.Gmi:0.0} %", s.DaysWithData < 14 ? L.t("orientativo", "rough") : L.t("estimación", "estimate")),
            (L.t("Variabilidad (CV)", "Variability (CV)"), $"{s.Cv:0} %", L.t("estable si ≤ 36 %", "stable if ≤ 36 %")),
            (L.t("Desviación", "Std. deviation"), Format(s.Sd), _settings.Unit),
            (L.t("Mediana", "Median"), Format(s.Median), _settings.Unit),
            (L.t("Mínima / máxima", "Lowest / highest"), $"{_settings.Format(s.Min)} / {_settings.Format(s.Max)}", _settings.Unit),
            (L.t("Noche / día", "Night / day"), $"{Format(s.Night)} / {Format(s.Daytime)}", L.t("noche: 0–6 h", "night: 0–6 h")),
            (L.t("Datos disponibles", "Data coverage"), $"{s.Coverage * 100:0} %", L.t($"{s.DaysWithData} días", $"{s.DaysWithData} days")),
        ];
        for (int i = 0; i < tiles.Length; i++)
        {
            var r = new RectangleF(16 + i % 4 * 133, ContentTop + i / 4 * 84, 125, 76);
            Explain(g, r, tiles[i].Name);
            Write(g, tiles[i].Name, 11, Muted, r.X + 10, r.Y + 8);
            Write(g, tiles[i].Value, tiles[i].Value.Length > 7 ? 20 : 25, Ink, r.X + 10, r.Y + (tiles[i].Value.Length > 7 ? 30 : 26), FontStyle.Bold);
            Write(g, tiles[i].Note, 10, Muted, r.X + 10, r.Y + 58);
        }

        var notes = new RectangleF(16, 540, 524, 180);
        Fill(g, notes, Card);
        Explain(g, new(24, 546, 200, 22), L.t("Observaciones", "Observations"), card: false);
        Write(g, L.t("Observaciones", "Observations") + "  ⓘ", 14, Ink, 30, 549, FontStyle.Bold);
        for (int i = 0; i < a.Insights.Count && i < 8; i++)
            Wrap(g, "• " + a.Insights[i], 12, Ink, new(27, 572 + i * 18, 508, 18));

        Ranges(g, s);
        Pattern(g, s);
    }

    void Ranges(Graphics g, Stats s)
    {
        Fill(g, new(552, ContentTop, 532, 184), Card);
        Explain(g, new(560, 374, 200, 22), L.t("Tiempo en rango", "Time in range"), card: false);
        Write(g, L.t("Tiempo en rango", "Time in range") + "  ⓘ", 14, Ink, 566, 377, FontStyle.Bold);
        (string, double, Color)[] ranges =
        [
            (L.t("Muy alta", "Very high") + $" > {_settings.Format(250)}", s.VeryHigh, VeryHigh),
            (L.t("Alta", "High") + $" {_settings.Format(181)}–{_settings.Format(250)}", s.High, High),
            (L.t("En rango", "In range") + $" {_settings.Format(70)}–{_settings.Format(180)}", s.InRange, Good),
            (L.t("Baja", "Low") + $" {_settings.Format(54)}–{_settings.Format(69)}", s.Low, Low),
            (L.t("Muy baja", "Very low") + $" < {_settings.Format(54)}", s.VeryLow, VeryLow),
        ];
        float x = 566;
        foreach (var (_, share, color) in Enumerable.Reverse(ranges))
        {
            float w = (float)share * 504;
            if (w <= 0) continue;
            using var brush = new SolidBrush(color);
            g.FillRectangle(brush, x, 402, Math.Max(1, w - 2), 14);
            x += w;
        }
        for (int i = 0; i < ranges.Length; i++)
        {
            var (name, share, color) = ranges[i];
            float y = 424 + i * 24;
            Explain(g, new(560, y - 2, 356, 22), name, card: false);
            Fill(g, new(566, y + 5, 9, 9), color, 5);
            Write(g, name, 12, Ink, 582, y + 1);
            TextRight(g, $"{share * 100:0.0} %", 13, Ink, 752, y, FontStyle.Bold);
            Write(g, Duration((int)Math.Round(share * 1440)) + L.t(" al día", " a day"), 11, Muted, 766, y + 2);
        }
        void Episode(float y, string name, string threshold, Episodes e)
        {
            Explain(g, new(924, y - 4, 154, 58), name, card: false);
            Write(g, $"{name} {threshold}", 11, Muted, 930, y);
            Write(g, L.t($"{e.Count} episodios", $"{e.Count} episodes"), 16, Ink, 930, y + 15, FontStyle.Bold);
            Write(g, L.t("máx. ", "longest ") + Duration(e.LongestMinutes), 11, Muted, 930, y + 36);
        }
        Episode(426, L.t("Bajas", "Lows"), "< " + _settings.Format(70), s.Lows);
        Episode(486, L.t("Altas", "Highs"), "> " + _settings.Format(180), s.Highs);
    }

    void Pattern(Graphics g, Stats s)
    {
        Fill(g, new(552, 560, 532, 160), Card);
        var title = L.t("Patrón por hora del día", "Pattern by hour of day");
        Explain(g, new(560, 566, 220, 22), title, card: false);
        Write(g, title + "  ⓘ", 14, Ink, 566, 569, FontStyle.Bold);
        var a = new RectangleF(598, 596, 472, 102);
        float max = (float)Math.Max(250, s.Hours.Max(h => h.P90) + 20), min = 40;
        float X(int hour) => a.X + hour / 23f * a.Width;
        float Y(double v) => a.Bottom - ((float)Math.Clamp(v, min, max) - min) / (max - min) * a.Height;
        using (var guide = new Pen(Color.FromArgb(70, Muted)))
            foreach (var v in new[] { 70, 180 })
            {
                g.DrawLine(guide, a.X, Y(v), a.Right, Y(v));
                TextRight(g, _settings.Format(v), 10, Muted, a.X - 6, Y(v) - 7);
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
            using var brush = new SolidBrush(Color.FromArgb(alpha, Accent));
            g.FillPolygon(brush, points);
        }
        foreach (var run in runs)
        {
            if (run.Count == 1)
            {
                Fill(g, new(X(run[0].Of) - 3, Y(run[0].Median) - 3, 6, 6), Accent, 3);
                continue;
            }
            Band(run, h => h.P90, h => h.P10, 40);
            Band(run, h => h.P75, h => h.P25, 80);
            using var pen = new Pen(Accent, 2);
            g.DrawLines(pen, run.Select(h => new PointF(X(h.Of), Y(h.Median))).ToArray());
        }
        for (int h = 0; h < 24; h += 3) Write(g, $"{h}h", 10, Muted, X(h) - 6, a.Bottom + 4);

        int hour = (int)Math.Round((_mouse.X - a.X) / a.Width * 23);
        if (_help is null && a.Contains(_mouse) && s.Hours.FirstOrDefault(h => h.Of == hour) is { } at)
        {
            using var pen = new Pen(Ink);
            g.DrawLine(pen, X(at.Of), a.Y, X(at.Of), a.Bottom);
            TextRight(g, L.t($"{at.Of}:00 · mediana {Format(at.Median)} · 50 % entre {Format(at.P25)} y {Format(at.P75)}", $"{at.Of}:00 · median {Format(at.Median)} · 50 % between {Format(at.P25)} and {Format(at.P75)}"), 11, Ink, 1074, 572);
        }
        else TextRight(g, L.t("mediana · 50 % · 80 %", "median · 50 % · 80 %"), 11, Muted, 1074, 572);
    }

    void Metrics(Graphics g, Analysis a)
    {
        for (int i = 0; i < a.Metrics.Count && i < 21; i++)
        {
            var m = a.Metrics[i];
            var r = new RectangleF(16 + i % 3 * 358, ContentTop + i / 3 * 51, 352, 46);
            Explain(g, r, m.Name);
            Write(g, m.Name, 12, Ink, r.X + 12, r.Y + 7);
            Write(g, m.Note, 10.5f, Muted, r.X + 12, r.Y + 27);
            TextRight(g, m.Value, 17, Ink, r.Right - 12, r.Y + 11, FontStyle.Bold);
        }
    }

    void Days(Graphics g, Stats s)
    {
        Fill(g, new(16, ContentTop, 1068, 352), Card);
        float[] right = [330, 430, 530, 830, 910, 990, 1068];
        string[] head = [L.t("Promedio", "Average"), L.t("Mín", "Min"), L.t("Máx", "Max"), L.t("En rango", "In range"), L.t("Bajas", "Lows"), L.t("Altas", "Highs"), L.t("Datos", "Data")];
        Explain(g, new(24, 374, 1052, 22), L.t("Día a día", "Day by day"), card: false);
        Write(g, L.t("Fecha", "Date") + "  ⓘ", 11, Muted, 32, 378);
        for (int i = 0; i < head.Length; i++) TextRight(g, head[i], 11, Muted, right[i], 378);

        var culture = CultureInfo.GetCultureInfo(L.English ? "en-US" : "es-ES");
        float y = 400;
        foreach (var d in s.Days.Skip(_dayOffset).Take(DayRows))
        {
            Write(g, d.Date.ToString("dddd d MMM", culture), 13, Ink, 32, y + 3);
            TextRight(g, Format(d.Average), 13, Ink, right[0], y + 3, FontStyle.Bold);
            TextRight(g, _settings.Format(d.Min), 13, Ink, right[1], y + 3);
            TextRight(g, _settings.Format(d.Max), 13, Ink, right[2], y + 3);
            Fill(g, new(590, y + 7, 180, 8), Chip, 4);
            if (d.InRange > 0) Fill(g, new(590, y + 7, Math.Max(8, 180 * (float)d.InRange), 8), Good, 4);
            TextRight(g, $"{d.InRange * 100:0} %", 13, Ink, right[3], y + 3, FontStyle.Bold);
            TextRight(g, d.Lows.ToString(), 13, Ink, right[4], y + 3);
            TextRight(g, d.Highs.ToString(), 13, Ink, right[5], y + 3);
            TextRight(g, $"{d.Coverage * 100:0} %", 13, Muted, right[6], y + 3);
            y += 24;
        }
        if (s.Days.Count > DayRows)
            Write(g, L.t($"rueda del ratón para ver los {s.Days.Count} días", $"mouse wheel to see all {s.Days.Count} days"), 11, Muted, 160, 378);
    }

    void Help(Graphics g)
    {
        if (_help is not { } help) return;
        using (var shade = new SolidBrush(Color.FromArgb(190, 8, 11, 18))) g.FillRectangle(shade, 0, 0, Logical.Width, Logical.Height);
        using var font = FontOf(14, FontStyle.Regular);
        float height = g.MeasureString(help.Text, font, 448).Height;
        var box = new RectangleF(310, (Logical.Height - height - 110) / 2, 480, height + 110);
        Fill(g, box, Chip, 14);
        Write(g, help.Title, 18, Ink, box.X + 18, box.Y + 18, FontStyle.Bold);
        Wrap(g, help.Text, 14, Ink, new(box.X + 15, box.Y + 54, 450, height + 6));
        TextRight(g, L.t("Clic para cerrar", "Click to close"), 11, Muted, box.Right - 18, box.Bottom - 26);
    }
}
