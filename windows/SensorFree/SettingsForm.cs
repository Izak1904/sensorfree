using System.ComponentModel;
using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Runtime.InteropServices;

namespace SensorFree;

/// <summary>Colores y formas comunes de las ventanas oscuras.</summary>
static class Style
{
    public static readonly Color Card = Color.FromArgb(26, 33, 50), Chip = Color.FromArgb(37, 46, 68),
        Hover = Color.FromArgb(55, 68, 98), Accent = Color.FromArgb(96, 165, 250), Dark = Color.FromArgb(12, 18, 28),
        Error = Color.FromArgb(255, 112, 67);

    public static void Prepare(Graphics g, Color behind)
    {
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.AntiAliasGridFit;
        g.Clear(behind);
    }

    public static void Fill(Graphics g, RectangleF r, Color color, float radius)
    {
        using var brush = new SolidBrush(color);
        using var path = Draw.Rounded(r, Math.Min(radius, Math.Min(r.Width, r.Height) / 2));
        g.FillPath(brush, path);
    }

    public static void Centered(Graphics g, string text, Font font, Color color, RectangleF box)
    {
        using var brush = new SolidBrush(color);
        using var format = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString(text, font, brush, box, format);
    }
}

sealed class PillButton : Button
{
    readonly bool _primary;
    bool _over;

    public PillButton(bool primary = false)
    {
        _primary = primary;
        SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer, true);
        Cursor = Cursors.Hand;
    }

    protected override void OnMouseEnter(EventArgs e) { _over = true; Invalidate(); base.OnMouseEnter(e); }
    protected override void OnMouseLeave(EventArgs e) { _over = false; Invalidate(); base.OnMouseLeave(e); }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        Style.Prepare(g, BackColor);
        var color = _primary ? (_over ? Color.FromArgb(125, 185, 255) : Style.Accent) : _over ? Style.Hover : Style.Chip;
        Style.Fill(g, new(0, 0, Width - 1, Height - 1), color, Height / 2f);
        Style.Centered(g, Text, Font, _primary ? Style.Dark : Color.White, ClientRectangle);
        if (Focused && ShowFocusCues)
        {
            using var pen = new Pen(Color.White);
            using var path = Draw.Rounded(new(2, 2, Width - 5, Height - 5), (Height - 5) / 2f);
            g.DrawPath(pen, path);
        }
    }
}

/// <summary>Interruptor con su texto a la izquierda.</summary>
sealed class Toggle : CheckBox
{
    public Toggle()
    {
        SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer, true);
        AutoSize = false;
        Cursor = Cursors.Hand;
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        Style.Prepare(g, BackColor);
        using var brush = new SolidBrush(Color.White);
        using var format = new StringFormat { LineAlignment = StringAlignment.Center };
        float h = Height * 0.68f, w = h * 1.9f;
        g.DrawString(Text, Font, brush, new RectangleF(0, 0, Width - w - 8, Height), format);
        var track = new RectangleF(Width - w - 1, (Height - h) / 2, w, h);
        Style.Fill(g, track, Checked ? Style.Accent : Style.Hover, h / 2);
        float knob = h - 6;
        Style.Fill(g, new(Checked ? track.Right - knob - 3 : track.X + 3, track.Y + 3, knob, knob), Color.White, knob / 2);
        if (!Focused || !ShowFocusCues) return;
        using var pen = new Pen(Color.White);
        g.DrawRectangle(pen, track.X - 2, track.Y - 2, track.Width + 2, track.Height + 3);
    }
}

/// <summary>Elegir una entre pocas opciones, con el ratón o las flechas.</summary>
sealed class Segmented : Control
{
    readonly string[] _items;
    int _selected;

    [DesignerSerializationVisibility(DesignerSerializationVisibility.Hidden)]
    public int Selected
    {
        get => _selected;
        set
        {
            var next = Math.Clamp(value, 0, _items.Length - 1);
            if (next == _selected) return;
            _selected = next;
            Invalidate();
            SelectedChanged?.Invoke(this, EventArgs.Empty);
        }
    }

    public event EventHandler? SelectedChanged;

    public Segmented(int selected, params string[] items)
    {
        _items = items;
        _selected = selected;
        SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.Selectable, true);
        TabStop = true;
        Cursor = Cursors.Hand;
    }

    protected override void OnMouseDown(MouseEventArgs e) { Focus(); Selected = e.X * _items.Length / Math.Max(1, Width); base.OnMouseDown(e); }
    protected override bool IsInputKey(Keys key) => key is Keys.Left or Keys.Right || base.IsInputKey(key);
    protected override void OnKeyDown(KeyEventArgs e)
    {
        if (e.KeyCode == Keys.Left) Selected--;
        if (e.KeyCode == Keys.Right) Selected++;
        base.OnKeyDown(e);
    }
    protected override void OnGotFocus(EventArgs e) { Invalidate(); base.OnGotFocus(e); }
    protected override void OnLostFocus(EventArgs e) { Invalidate(); base.OnLostFocus(e); }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        Style.Prepare(g, BackColor);
        Style.Fill(g, new(0, 0, Width - 1, Height - 1), Style.Chip, Height / 2f);
        float w = (Width - 1f) / _items.Length;
        for (int i = 0; i < _items.Length; i++)
        {
            var r = new RectangleF(i * w, 0, w, Height - 1);
            if (i == _selected) Style.Fill(g, new(r.X + 2, 2, r.Width - 4, Height - 5), Style.Accent, Height / 2f);
            Style.Centered(g, _items[i], Font, i == _selected ? Style.Dark : Color.White, r);
        }
        if (!Focused) return;
        using var pen = new Pen(Color.FromArgb(150, Color.White));
        using var path = Draw.Rounded(new(0, 0, Width - 1, Height - 1), (Height - 1) / 2f);
        g.DrawPath(pen, path);
    }
}

/// <summary>Configuración. Los umbrales se escriben siempre en mg/dL.</summary>
sealed class SettingsForm : Form
{
    static readonly Size Logical = new(760, 596);
    readonly float _k;
    readonly List<(RectangleF Area, string Title)> _cards = [];
    readonly List<(PointF At, string Text)> _labels = [];
    readonly List<RectangleF> _boxes = [];
    string _error = "";

    public SettingsForm(Settings s)
    {
        Text = L.t("SensorFree - Configuración", "SensorFree - Settings");
        Icon = Draw.TrayIcon("G", Level.InRange, 32);
        FormBorderStyle = FormBorderStyle.None;
        AutoScaleMode = AutoScaleMode.None;
        StartPosition = FormStartPosition.Manual;
        DoubleBuffered = true;
        TopMost = true;
        BackColor = Draw.Background;

        var area = Screen.FromPoint(Cursor.Position).WorkingArea;
        Location = area.Location;
        _k = Math.Min(DeviceDpi / 96f, Math.Min((area.Width - 16f) / Logical.Width, (area.Height - 16f) / Logical.Height));
        Font = new Font("Segoe UI", 13 * _k, GraphicsUnit.Pixel);
        ClientSize = new Size((int)(Logical.Width * _k), (int)(Logical.Height * _k));
        Location = new Point(area.X + (area.Width - Width) / 2, area.Y + (area.Height - Height) / 2);

        Rectangle At(float x, float y, float w, float h) => Rectangle.Round(new(x * _k, y * _k, w * _k, h * _k));

        T Put<T>(T control, float x, float y, float w, float h, Color back) where T : Control
        {
            control.Bounds = At(x, y, w, h);
            control.BackColor = back;
            Controls.Add(control);
            return control;
        }

        // Caja de texto sin borde sobre un fondo redondeado.
        TextBox Field(string label, string value, float x, float y, float w)
        {
            _labels.Add((new(x, y), label));
            _boxes.Add(new(x, y + 18, w, 32));
            var box = new TextBox { Text = value, BorderStyle = BorderStyle.None, BackColor = Style.Chip, ForeColor = Color.White };
            box.Location = At(x + 10, y + 26, 1, 1).Location;
            box.Width = (int)((w - 20) * _k);
            Controls.Add(box);
            return box;
        }

        Toggle Switch(string label, bool value, float x, float y) =>
            Put(new Toggle { Text = label, Checked = value }, x, y, 324, 30, Style.Card);

        // El orden de creación es el orden del tabulador.
        _cards.Add((new(16, 56, 356, 224), L.t("Fuente de datos", "Data source")));
        var source = Put(new Segmented(s.Source == Sources.Phone ? -1 : s.Source == Sources.Dexcom ? 1 : s.Source == Sources.Nightscout ? 2 : s.Source == Sources.Tidepool ? 3 : 0, "Libre", "Dexcom", "Nightscout", "Tidepool"), 32, 90, 324, 30, Style.Card);
        var email = Field("", s.Email, 32, 128, 324);
        int emailLabel = _labels.Count - 1;
        var password = Field("", "", 32, 186, 324);
        int passwordLabel = _labels.Count - 1;
        password.UseSystemPasswordChar = true;
        password.PlaceholderText = s.ProtectedPassword.Length > 0 ? L.t("(guardada)", "(saved)") : "";
        _labels.Add((new(32, 248), ""));
        int noteLabel = _labels.Count - 1;
        var region = Switch(L.t("Dexcom fuera de EE. UU.", "Dexcom outside the US"), s.DexcomOutsideUs, 32, 244);

        void ShowSource()
        {
            int n = source.Selected;
            _labels[emailLabel] = (_labels[emailLabel].At, n switch
            {
                1 => L.t("Usuario de Dexcom Share", "Dexcom Share username"),
                2 => L.t("Dirección de Nightscout (https://…)", "Nightscout address (https://…)"),
                3 => L.t("Correo de Tidepool", "Tidepool email"),
                _ => L.t("Correo de LibreLinkUp", "LibreLinkUp email"),
            });
            _labels[passwordLabel] = (_labels[passwordLabel].At, n switch
            {
                1 => L.t("Contraseña de Dexcom", "Dexcom password"),
                2 => L.t("API secret o token (opcional)", "API secret or token (optional)"),
                3 => L.t("Contraseña de Tidepool", "Tidepool password"),
                _ => L.t("Contraseña", "Password"),
            });
            _labels[noteLabel] = (_labels[noteLabel].At, n < 0 ? L.t("Ahora: la glucosa viene de tu teléfono.", "Now: glucose comes from your phone.") : n == 1 ? "" : L.t("Se guarda cifrada en tu equipo.", "Stored encrypted on your computer."));
            region.Visible = n == 1;
            Invalidate();
        }
        source.SelectedChanged += (_, _) => ShowSource();
        ShowSource();

        _cards.Add((new(16, 292, 356, 232), L.t("Umbrales y tiempos", "Thresholds and timing")));
        var urgent = Field(L.t("Muy baja (mg/dL)", "Very low (mg/dL)"), s.UrgentLow.ToString(), 32, 328, 156);
        var low = Field(L.t("Baja (mg/dL)", "Low (mg/dL)"), s.Low.ToString(), 200, 328, 156);
        var high = Field(L.t("Alta (mg/dL)", "High (mg/dL)"), s.High.ToString(), 32, 392, 156);
        var delta = Field(L.t("Avisar cambio de (mg/dL)", "Notify change of (mg/dL)"), s.ChangeDelta.ToString(), 200, 392, 156);
        var stale = Field(L.t("Sin datos tras (min)", "No data after (min)"), s.StaleMinutes.ToString(), 32, 456, 156);
        var repeat = Field(L.t("Repetir alerta (min)", "Repeat alert (min)"), s.RepeatMinutes.ToString(), 200, 456, 156);

        _cards.Add((new(388, 56, 356, 224), L.t("Alertas", "Alerts")));
        var alerts = Switch(L.t("Alertas de baja, alta y sin datos", "Low, high and no-data alerts"), s.Alerts, 404, 100);
        var sound = Switch(L.t("Con sonido", "With sound"), s.Sound, 404, 144);
        var changes = Switch(L.t("Avisar cuando el valor cambie", "Notify when the value changes"), s.ChangeAlerts, 404, 188);

        _cards.Add((new(388, 292, 356, 232), "General"));
        _labels.Add((new(404, 336), L.t("Unidad", "Unit")));
        var unit = Put(new Segmented(s.Mmol ? 1 : 0, "mg/dL", "mmol/L"), 528, 329, 200, 30, Style.Card);
        _labels.Add((new(404, 374), "Idioma / Language"));
        var language = Put(new Segmented(s.Language == "es" ? 1 : s.Language == "en" ? 2 : 0, "Auto", "Español", "English"), 528, 367, 200, 30, Style.Card);
        var widget = Switch(L.t("Widget flotante siempre visible", "Always-on-top floating widget"), s.Widget, 404, 410);
        var updates = Switch(L.t("Buscar actualizaciones", "Check for updates"), s.CheckUpdates, 404, 446);
        var demo = Switch(L.t("Demostración (datos inventados)", "Demo mode (made-up data)"), s.Demo, 404, 482);

        var ok = Put(new PillButton(true) { Text = L.t("Guardar", "Save"), DialogResult = DialogResult.OK }, 624, 542, 120, 36, Draw.Background);
        var cancel = Put(new PillButton { Text = L.t("Cancelar", "Cancel"), DialogResult = DialogResult.Cancel }, 492, 542, 120, 36, Draw.Background);
        Put(new PillButton { Text = "✕", DialogResult = DialogResult.Cancel, TabStop = false }, 712, 12, 32, 28, Draw.Background);
        AcceptButton = ok;
        CancelButton = cancel;
        ActiveControl = source;

        FormClosing += (_, e) =>
        {
            if (DialogResult != DialogResult.OK) return;
            bool valid = true;
            int Number(TextBox box, int min, int max)
            {
                if (int.TryParse(box.Text.Trim(), out var v) && v >= min && v <= max) return v;
                valid = false;
                return 0;
            }
            int vUrgent = Number(urgent, 40, 80), vLow = Number(low, 60, 120), vHigh = Number(high, 120, 400),
                vDelta = Number(delta, 5, 100), vStale = Number(stale, 5, 60), vRepeat = Number(repeat, 5, 120);
            _error = !valid
                ? L.t("Revisa: muy baja 40-80, baja 60-120, alta 120-400, cambio 5-100, sin datos 5-60, repetir 5-120.",
                    "Check: very low 40-80, low 60-120, high 120-400, change 5-100, no data 5-60, repeat 5-120.")
                : vUrgent >= vLow || vLow >= vHigh ? L.t("Debe cumplirse: muy baja < baja < alta.", "Required: very low < low < high.") : "";
            if (_error.Length > 0)
            {
                e.Cancel = true;
                DialogResult = DialogResult.None;
                Invalidate();
                return;
            }
            s.Language = language.Selected switch { 1 => "es", 2 => "en", _ => "auto" };
            s.CheckUpdates = updates.Checked;
            (s.ChangeAlerts, s.ChangeDelta) = (changes.Checked, vDelta);
            if (source.Selected >= 0) s.Source = source.Selected switch { 1 => Sources.Dexcom, 2 => Sources.Nightscout, 3 => Sources.Tidepool, _ => Sources.Libre };
            s.DexcomOutsideUs = region.Checked;
            s.Email = email.Text.Trim();
            if (password.Text.Length > 0) s.SetPassword(password.Text);
            s.Mmol = unit.Selected == 1;
            (s.UrgentLow, s.Low, s.High) = (vUrgent, vLow, vHigh);
            (s.StaleMinutes, s.RepeatMinutes) = (vStale, vRepeat);
            (s.Alerts, s.Sound, s.Widget, s.Demo) = (alerts.Checked, sound.Checked, widget.Checked, demo.Checked);
        };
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
    [DllImport("user32.dll")] static extern bool ReleaseCapture();
    [DllImport("user32.dll")] static extern IntPtr SendMessage(IntPtr window, int message, IntPtr w, IntPtr l);

    protected override void OnHandleCreated(EventArgs e)
    {
        base.OnHandleCreated(e);
        int round = 2; // esquinas redondeadas en Windows 11
        DwmSetWindowAttribute(Handle, 33, ref round, sizeof(int));
    }

    protected override void OnMouseDown(MouseEventArgs e)
    {
        base.OnMouseDown(e);
        if (e.Button != MouseButtons.Left || e.Y > 52 * _k) return;
        ReleaseCapture();
        SendMessage(Handle, 0xA1, 2, 0); // arrastrar por la cabecera
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        Style.Prepare(g, Draw.Background);
        g.ScaleTransform(_k, _k);
        using var title = new Font("Segoe UI", 18, FontStyle.Bold, GraphicsUnit.Pixel);
        using var heading = new Font("Segoe UI", 14, FontStyle.Bold, GraphicsUnit.Pixel);
        using var small = new Font("Segoe UI", 11.5f, GraphicsUnit.Pixel);
        using var muted = new SolidBrush(Draw.Muted);

        Style.Fill(g, new(16, 18, 16, 16), Draw.ColorOf(Level.InRange), 8);
        g.DrawString(L.t("Configuración", "Settings"), title, Brushes.White, 40, 14);
        foreach (var (area, name) in _cards)
        {
            Style.Fill(g, area, Style.Card, 10);
            g.DrawString(name, heading, Brushes.White, area.X + 13, area.Y + 9);
        }
        foreach (var box in _boxes) Style.Fill(g, box, Style.Chip, 8);
        foreach (var (at, text) in _labels) g.DrawString(text, small, muted, at.X - 2, at.Y);
        if (_error.Length > 0)
        {
            using var red = new SolidBrush(Style.Error);
            g.DrawString(_error, small, red, new RectangleF(14, 540, 460, 44));
        }
        using var border = new Pen(Style.Hover);
        g.DrawRectangle(border, 0, 0, Logical.Width - 1, Logical.Height - 1);
    }
}
