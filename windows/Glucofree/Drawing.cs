using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Runtime.InteropServices;

namespace Glucofree;

/// <summary>Qué tramo de la gráfica se ve y dónde está el cursor.</summary>
public sealed class GraphWindow
{
    public static readonly int[] Spans = [3, 6, 12, 24];
    public int Hours = 12;
    public TimeSpan Back = TimeSpan.Zero;
    public DateTime? CursorUtc;

    public void Scroll(int steps)
    {
        Back += TimeSpan.FromHours(steps * Hours / 4.0);
        var limit = TimeSpan.FromDays(HistoryStore.KeepDays);
        Back = Back < TimeSpan.Zero ? TimeSpan.Zero : Back > limit ? limit : Back;
        CursorUtc = null;
    }

    public void Zoom(int steps)
    {
        Hours = Spans[Math.Clamp(Array.IndexOf(Spans, Hours) + steps, 0, Spans.Length - 1)];
        CursorUtc = null;
    }
}

/// <summary>Todo lo que se dibuja: icono de la bandeja, widget y parte superior de la ventana.</summary>
public static class Draw
{
    public static readonly Color Background = Color.FromArgb(17, 22, 34);
    public static readonly Color Muted = Color.FromArgb(148, 160, 184);

    public static Color ColorOf(Level level) => level switch
    {
        Level.UrgentLow => Color.FromArgb(235, 64, 72),
        Level.Low => Color.FromArgb(255, 112, 67),
        Level.High => Color.FromArgb(246, 173, 37),
        Level.InRange => Color.FromArgb(46, 196, 122),
        _ => Color.FromArgb(120, 130, 150),
    };

    public static GraphicsPath Rounded(RectangleF r, float radius)
    {
        var p = new GraphicsPath();
        float d = radius * 2;
        p.AddArc(r.X, r.Y, d, d, 180, 90);
        p.AddArc(r.Right - d, r.Y, d, d, 270, 90);
        p.AddArc(r.Right - d, r.Bottom - d, d, d, 0, 90);
        p.AddArc(r.X, r.Bottom - d, d, d, 90, 90);
        p.CloseFigure();
        return p;
    }

    /// <summary>Escala el texto para que llene la caja; así "105" se lee incluso a 16 px.</summary>
    static void FitText(Graphics g, string text, RectangleF box, Color color)
    {
        using var path = new GraphicsPath();
        using var family = new FontFamily("Segoe UI");
        path.AddString(text, family, (int)FontStyle.Bold, 100, PointF.Empty, StringFormat.GenericTypographic);
        var b = path.GetBounds();
        if (b.Width <= 0 || b.Height <= 0) return;
        float sy = box.Height / b.Height;
        // El número puede estrecharse un poco, nunca ensancharse.
        float sx = Math.Min(box.Width / b.Width, sy);
        using var m = new Matrix();
        m.Translate(box.X + (box.Width - b.Width * sx) / 2, box.Y);
        m.Scale(sx, sy);
        m.Translate(-b.X, -b.Y);
        path.Transform(m);
        using var brush = new SolidBrush(color);
        g.FillPath(brush, path);
    }

    public static Bitmap TrayBitmap(string text, Level level, int size)
    {
        var bmp = new Bitmap(size, size);
        using var g = Graphics.FromImage(bmp);
        g.SmoothingMode = SmoothingMode.AntiAlias;
        using (var bg = new SolidBrush(ColorOf(level)))
        using (var path = Rounded(new RectangleF(0, 0, size, size), size * 0.2f))
            g.FillPath(bg, path);
        FitText(g, text, new RectangleF(size * 0.04f, size * 0.18f, size * 0.92f, size * 0.64f),
            level is Level.InRange or Level.High ? Color.FromArgb(12, 18, 28) : Color.White);
        return bmp;
    }

    [DllImport("user32.dll")] static extern bool DestroyIcon(IntPtr handle);

    public static Icon TrayIcon(string text, Level level, int size)
    {
        using var bmp = TrayBitmap(text, level, size);
        var handle = bmp.GetHicon();
        using var tmp = Icon.FromHandle(handle);
        var icon = (Icon)tmp.Clone();
        DestroyIcon(handle);
        return icon;
    }

    static void Text(Graphics g, string s, float px, FontStyle style, Color color, float x, float y)
    {
        using var font = new Font("Segoe UI", px, style, GraphicsUnit.Pixel);
        using var brush = new SolidBrush(color);
        g.DrawString(s, font, brush, x, y, StringFormat.GenericTypographic);
    }

    static void Setup(Graphics g, float scale)
    {
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.AntiAliasGridFit;
        g.ScaleTransform(scale, scale);
    }

    public static readonly Size WidgetSize = new(132, 46);

    public static void Widget(Graphics g, float scale, Settings s, Snapshot? snap, DateTime now)
    {
        Setup(g, scale);
        g.Clear(Background);
        var r = snap?.Current;
        var level = r is null ? Level.Stale : s.LevelOf(r, now);
        using (var bar = new SolidBrush(ColorOf(level)))
            g.FillRectangle(bar, 0, 0, 5, WidgetSize.Height);
        Text(g, r is null ? "--" : s.Format(r.Mgdl), 28, FontStyle.Bold, ColorOf(level), 13, 3);
        if (r is null) return;
        bool stale = level == Level.Stale;
        Text(g, stale ? "?" : r.Arrow, 24, FontStyle.Bold, Color.White, 86, 5);
        Text(g, stale ? L.t($"hace {r.AgeMinutes(now)} min", $"{r.AgeMinutes(now)} min ago") : s.Unit + (s.Demo ? " · DEMO" : ""), 10, FontStyle.Regular, Muted, 13, 33);
    }

    public static readonly Size PanelSize = new(720, 340);

    public static readonly RectangleF GraphArea = new(20, 112, 680, 188);

    public static void Panel(Graphics g, float scale, Settings s, Snapshot? snap, IReadOnlyList<Reading> history, GraphWindow view, string? error, DateTime now)
    {
        Setup(g, scale);
        g.Clear(Background);
        if (snap is null)
        {
            Text(g, "Glucofree", 22, FontStyle.Bold, Color.White, 20, 18);
            using var font = new Font("Segoe UI", 13, GraphicsUnit.Pixel);
            using var brush = new SolidBrush(Muted);
            g.DrawString(error ?? L.t("Conectando…", "Connecting…"), font, brush, new RectangleF(20, 60, 680, 260));
            return;
        }

        var r = snap.Current;
        var level = s.LevelOf(r, now);
        var color = ColorOf(level);
        var value = s.Format(r.Mgdl);
        Text(g, value, 64, FontStyle.Bold, color, 18, 4);
        using (var font = new Font("Segoe UI", 64, FontStyle.Bold, GraphicsUnit.Pixel))
        {
            float w = g.MeasureString(value, font, PointF.Empty, StringFormat.GenericTypographic).Width;
            Text(g, level == Level.Stale ? "" : r.Arrow, 44, FontStyle.Bold, Color.White, 28 + w, 18);
        }
        Text(g, s.Unit + (s.Demo ? " · DEMO" : ""), 13, FontStyle.Regular, Muted, 20, 84);
        int age = r.AgeMinutes(now);
        var label = level switch
        {
            Level.Stale => L.t("Sin datos recientes", "No recent data"),
            Level.UrgentLow => L.t("Muy baja", "Very low"),
            Level.Low => L.t("Baja", "Low"),
            Level.High => L.t("Alta", "High"),
            _ => L.t("En rango", "In range"),
        };
        Text(g, label, 15, FontStyle.Bold, color, 240, 22);
        Text(g, age == 0 ? L.t("ahora mismo", "just now") : L.t($"hace {age} min", $"{age} min ago"), 13, FontStyle.Regular, Muted, 240, 44);
        if (error is not null) Text(g, L.t("⚠ sin conexión", "⚠ offline"), 12, FontStyle.Regular, ColorOf(Level.High), 240, 64);

        Graph(g, GraphArea, s, history, view, now);
        Text(g, L.t($"{view.Hours} h · rueda: moverse · Ctrl+rueda: zoom", $"{view.Hours} h · wheel: move · Ctrl+wheel: zoom"), 10, FontStyle.Regular, Muted, 20, 312);
        Text(g, L.t("No es una app médica · clic derecho: volver a ahora", "Not a medical app · right click: back to now"), 10, FontStyle.Regular, Muted, 20, 325);
    }

    static void Graph(Graphics g, RectangleF area, Settings s, IReadOnlyList<Reading> history, GraphWindow view, DateTime now)
    {
        var to = now - view.Back;
        var from = to.AddHours(-view.Hours);
        var points = history.Where(p => p.TimeUtc >= from && p.TimeUtc <= to).ToList();
        float max = Math.Max(250, points.Count == 0 ? 0 : points.Max(p => p.Mgdl) + 20), min = 40;
        float X(DateTime t) => area.X + (float)((t - from).TotalHours / view.Hours) * area.Width;
        float Y(float v) => area.Bottom - (Math.Clamp(v, min, max) - min) / (max - min) * area.Height;

        using (var band = new SolidBrush(Color.FromArgb(30, ColorOf(Level.InRange))))
            g.FillRectangle(band, area.X, Y(s.High), area.Width, Y(s.Low) - Y(s.High));
        using (var guide = new Pen(Color.FromArgb(90, Muted)) { DashStyle = DashStyle.Dash })
        {
            g.DrawLine(guide, area.X, Y(s.Low), area.Right, Y(s.Low));
            g.DrawLine(guide, area.X, Y(s.High), area.Right, Y(s.High));
        }
        Text(g, s.Format(s.High), 10, FontStyle.Regular, Muted, area.X, Y(s.High) - 13);
        Text(g, s.Format(s.Low), 10, FontStyle.Regular, Muted, area.X, Y(s.Low) + 1);
        Text(g, When(from, now), 9, FontStyle.Regular, Muted, area.X, area.Bottom - 1);
        bool live = view.Back == TimeSpan.Zero;
        Text(g, live ? L.t("ahora", "now") : When(to, now), 9, FontStyle.Regular, Muted, area.Right - (live ? 26 : 56), area.Bottom - 1);
        if (points.Count == 0) Text(g, L.t("Sin datos en este tramo", "No data in this period"), 12, FontStyle.Regular, Muted, area.X + area.Width / 2 - 70, area.Y + area.Height / 2 - 8);

        for (int i = 0; i < points.Count; i++)
        {
            var p = points[i];
            var c = ColorOf(s.LevelOf(p, p.TimeUtc));
            // No se unen puntos separados por huecos sin datos.
            if (i > 0 && p.TimeUtc - points[i - 1].TimeUtc <= TimeSpan.FromMinutes(30))
            {
                using var pen = new Pen(c, 2f);
                g.DrawLine(pen, X(points[i - 1].TimeUtc), Y(points[i - 1].Mgdl), X(p.TimeUtc), Y(p.Mgdl));
            }
            if (i == points.Count - 1 || points.Count < 60)
            {
                using var dot = new SolidBrush(c);
                float size = i == points.Count - 1 ? 8 : 3;
                g.FillEllipse(dot, X(p.TimeUtc) - size / 2, Y(p.Mgdl) - size / 2, size, size);
            }
        }

        if (view.CursorUtc is not { } cursor || points.Count == 0) return;
        var near = points.MinBy(p => Math.Abs((p.TimeUtc - cursor).Ticks))!;
        float cx = X(near.TimeUtc), cy = Y(near.Mgdl);
        using (var line = new Pen(Color.White, 1)) g.DrawLine(line, cx, area.Y, cx, area.Bottom);
        using (var dot = new SolidBrush(ColorOf(s.LevelOf(near, near.TimeUtc)))) g.FillEllipse(dot, cx - 5, cy - 5, 10, 10);
        var box = new RectangleF(Math.Clamp(cx - 70, area.X, area.Right - 140), area.Y - 18, 140, 18);
        using (var back = new SolidBrush(Color.FromArgb(240, 40, 50, 74)))
        using (var path = Rounded(box, 5)) g.FillPath(back, path);
        Text(g, $"{s.Format(near.Mgdl)} {near.Arrow} · {When(near.TimeUtc, now)}", 11, FontStyle.Bold, Color.White, box.X + 7, box.Y + 2);
    }

    static string When(DateTime utc, DateTime now)
    {
        var local = utc.ToLocalTime();
        return local.Date == now.ToLocalTime().Date ? local.ToString("HH:mm") : local.ToString("d/M HH:mm");
    }
}
