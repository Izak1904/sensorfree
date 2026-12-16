using System.Drawing.Drawing2D;

namespace SensorFree;

/// <summary>
/// Gráfica pequeña de una medición del teléfono: línea (o barras para los totales diarios),
/// con el máximo y el mínimo del periodo y el valor del punto señalado con el ratón.
/// </summary>
sealed class PhoneChart : Control
{
    static readonly Color First = Color.FromArgb(57, 135, 229), Second = Color.FromArgb(25, 158, 112);
    readonly IReadOnlyList<PhoneSample> _samples;
    readonly DateTime _from, _to;
    readonly bool _bars, _pair;
    readonly Func<double, string> _format;
    int _hover = -1;

    public PhoneChart(IReadOnlyList<PhoneSample> samples, DateTime fromUtc, DateTime toUtc, Func<double, string> format, bool bars, bool pair)
    {
        (_samples, _from, _to, _format, _bars, _pair) = (samples, fromUtc, toUtc, format, bars, pair);
        DoubleBuffered = true;
        ResizeRedraw = true;
        BackColor = Style.Card;
        Font = new Font("Segoe UI", 8.5f);
        Margin = new Padding(0, 4, 0, 6);
    }

    float Scale96 => DeviceDpi / 96f;

    RectangleF Plot => new(8 * Scale96, 20 * Scale96, Width - 16 * Scale96, Height - 40 * Scale96);

    float X(DateTime t)
    {
        var p = Plot;
        // Las barras necesitan medio ancho libre a cada lado.
        var pad = _bars ? BarWidth / 2 : 0;
        return p.Left + pad + (float)((t - _from) / (_to - _from)) * (p.Width - 2 * pad);
    }

    float BarWidth => Math.Clamp(Plot.Width / (float)Math.Max(1, (_to - _from).TotalDays + 1) - 2 * Scale96, 2, 22 * Scale96);

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        var p = Plot;
        using var muted = new SolidBrush(Draw.Muted);
        if (_samples.Count == 0)
        {
            g.DrawString(L.t("Sin mediciones en este periodo", "No measurements in this period"), Font, muted, p.Left, p.Top);
            return;
        }
        var high = _samples.Max(s => s.A);
        var low = _pair ? _samples.Min(s => s.B) : _samples.Min(s => s.A);
        // Las barras parten de cero; las líneas, de un margen alrededor de los datos.
        var bottom = _bars ? 0 : low - Math.Max((high - low) * 0.1, 0.5);
        var top = _bars ? Math.Max(high, 1) : high + Math.Max((high - low) * 0.1, 0.5);
        float Y(double v) => p.Bottom - (float)((v - bottom) / (top - bottom)) * p.Height;

        using var grid = new Pen(Color.FromArgb(55, 68, 98));
        g.DrawLine(grid, p.Left, p.Bottom, p.Right, p.Bottom);

        if (_bars)
        {
            using var fill = new SolidBrush(First);
            foreach (var s in _samples)
                g.FillRectangle(fill, X(s.TimeUtc) - BarWidth / 2, Y(s.A), BarWidth, Math.Max(1, p.Bottom - Y(s.A)));
        }
        else
        {
            Line(g, s => s.A, First, Y);
            if (_pair) Line(g, s => s.B, Second, Y);
        }

        var stamp = (_to - _from).TotalHours <= 24 ? "HH:mm" : "d MMM";
        g.DrawString(_from.ToLocalTime().ToString((_to - _from).TotalHours <= 24 ? "d MMM HH:mm" : "d MMM"), Font, muted, p.Left, p.Bottom + 3 * Scale96);
        using var right = new StringFormat { Alignment = StringAlignment.Far };
        g.DrawString(_to.ToLocalTime().ToString(stamp), Font, muted, new RectangleF(p.Left, p.Bottom + 3 * Scale96, p.Width, 20 * Scale96), right);

        // Arriba: el rango del periodo, o el punto señalado.
        var header = L.t($"mín {_format(low)} · máx {_format(high)}", $"min {_format(low)} · max {_format(high)}")
            + (_pair ? L.t("   ● alta  ● baja", "   ● upper  ● lower") : "");
        if (_hover >= 0 && _hover < _samples.Count)
        {
            var s = _samples[_hover];
            var x = X(s.TimeUtc);
            using var cross = new Pen(Draw.Muted) { DashStyle = DashStyle.Dot };
            g.DrawLine(cross, x, p.Top, x, p.Bottom);
            using var dot = new SolidBrush(Color.White);
            g.FillEllipse(dot, x - 3 * Scale96, Y(s.A) - 3 * Scale96, 6 * Scale96, 6 * Scale96);
            var when = s.TimeUtc.ToLocalTime().ToString(_bars ? "ddd d MMM" : "ddd d MMM HH:mm");
            header = $"{when}:  {_format(s.A)}" + (_pair ? $"/{_format(s.B)}" : "");
        }
        using var ink = new SolidBrush(_hover >= 0 ? Color.White : Draw.Muted);
        if (_pair && _hover < 0)
        {
            var x = p.Left;
            var range = header[..header.IndexOf("   ●", StringComparison.Ordinal)];
            void Part(string text, Color color)
            {
                using var brush = new SolidBrush(color);
                g.DrawString(text, Font, brush, x, 2 * Scale96);
                x += g.MeasureString(text, Font).Width;
            }
            Part(range + "   ", Draw.Muted);
            Part("● ", First);
            Part(L.t("alta   ", "upper   "), Draw.Muted);
            Part("● ", Second);
            Part(L.t("baja", "lower"), Draw.Muted);
        }
        else g.DrawString(header, Font, ink, p.Left, 2 * Scale96);
    }

    /// <summary>Une los puntos seguidos; un hueco largo sin datos corta la línea.</summary>
    void Line(Graphics g, Func<PhoneSample, double> value, Color color, Func<double, float> y)
    {
        using var pen = new Pen(color, 2 * Scale96) { LineJoin = LineJoin.Round };
        using var brush = new SolidBrush(color);
        var gap = TimeSpan.FromHours(Math.Max(2, (_to - _from).TotalHours / 12));
        // Pocas mediciones (peso, presión…) se marcan con puntos; muchas, solo con la línea.
        var dots = _samples.Count <= 40;
        var run = new List<PointF>();
        void Flush()
        {
            if (run.Count > 1) g.DrawLines(pen, run.ToArray());
            else if (run.Count == 1 && !dots) g.FillEllipse(brush, run[0].X - 2 * Scale96, run[0].Y - 2 * Scale96, 4 * Scale96, 4 * Scale96);
            run.Clear();
        }
        for (int i = 0; i < _samples.Count; i++)
        {
            if (i > 0 && _samples[i].TimeUtc - _samples[i - 1].TimeUtc > gap) Flush();
            var point = new PointF(X(_samples[i].TimeUtc), y(value(_samples[i])));
            run.Add(point);
            if (dots) g.FillEllipse(brush, point.X - 3 * Scale96, point.Y - 3 * Scale96, 6 * Scale96, 6 * Scale96);
        }
        Flush();
    }

    protected override void OnMouseMove(MouseEventArgs e)
    {
        var nearest = -1;
        var best = float.MaxValue;
        for (int i = 0; i < _samples.Count; i++)
        {
            var distance = Math.Abs(X(_samples[i].TimeUtc) - e.X);
            if (distance < best) (nearest, best) = (i, distance);
        }
        if (nearest != _hover) { _hover = nearest; Invalidate(); }
        base.OnMouseMove(e);
    }

    protected override void OnMouseLeave(EventArgs e)
    {
        _hover = -1;
        Invalidate();
        base.OnMouseLeave(e);
    }
}
