using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Runtime.InteropServices;

namespace Glucofree;

/// <summary>Todo lo que se dibuja: icono de la bandeja, widget y panel.</summary>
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

    public static readonly Size PanelSize = new(360, 300);

    public static void Panel(Graphics g, float scale, Settings s, Snapshot? snap, string? error, DateTime now)
    {
        Setup(g, scale);
        g.Clear(Background);
        if (snap is null)
        {
            Text(g, "Glucofree", 22, FontStyle.Bold, Color.White, 20, 18);
            using var font = new Font("Segoe UI", 13, GraphicsUnit.Pixel);
            using var brush = new SolidBrush(Muted);
            g.DrawString(error ?? L.t("Conectando…", "Connecting…"), font, brush, new RectangleF(20, 60, 320, 200));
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

        Graph(g, new RectangleF(20, 112, 320, 160), s, snap, now);
        Text(g, L.t("Últimas 12 h · no sustituye a la app oficial", "Last 12 h · not a medical device"), 10, FontStyle.Regular, Muted, 20, 280);
    }

    static void Graph(Graphics g, RectangleF area, Settings s, Snapshot snap, DateTime now)
    {
        var from = now.AddHours(-12);
        var points = snap.History.Where(p => p.TimeUtc >= from).ToList();
        float max = Math.Max(250, points.Count == 0 ? 0 : points.Max(p => p.Mgdl) + 20), min = 40;
        float X(DateTime t) => area.X + (float)((t - from).TotalHours / 12) * area.Width;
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

        for (int i = 0; i < points.Count; i++)
        {
            var p = points[i];
            var c = ColorOf(s.LevelOf(p, p.TimeUtc));
            // No se unen puntos separados por huecos sin datos.
            if (i > 0 && p.TimeUtc - points[i - 1].TimeUtc <= TimeSpan.FromMinutes(30))
            {
                using var pen = new Pen(c, 2.5f);
                g.DrawLine(pen, X(points[i - 1].TimeUtc), Y(points[i - 1].Mgdl), X(p.TimeUtc), Y(p.Mgdl));
            }
            using var dot = new SolidBrush(c);
            float size = i == points.Count - 1 ? 8 : 3;
            g.FillEllipse(dot, X(p.TimeUtc) - size / 2, Y(p.Mgdl) - size / 2, size, size);
        }
    }
}
