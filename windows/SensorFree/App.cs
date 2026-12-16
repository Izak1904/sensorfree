using System.Media;
using System.Net.NetworkInformation;
using Microsoft.Win32;

namespace SensorFree;

/// <summary>Ventana sin bordes que se pinta con un delegado (el widget flotante).</summary>
sealed class Canvas : Form
{
    readonly Size _logical;
    public Action<Graphics, float>? Render;
    public bool NoActivate;

    public Canvas(Size logical)
    {
        _logical = logical;
        FormBorderStyle = FormBorderStyle.None;
        ShowInTaskbar = false;
        TopMost = true;
        DoubleBuffered = true;
        AutoScaleMode = AutoScaleMode.None;
        StartPosition = FormStartPosition.Manual;
    }

    public void ApplySize() => ClientSize = new Size(_logical.Width * DeviceDpi / 96, _logical.Height * DeviceDpi / 96);

    protected override bool ShowWithoutActivation => NoActivate;

    protected override CreateParams CreateParams
    {
        get
        {
            var p = base.CreateParams;
            p.ExStyle |= 0x80; // fuera de Alt+Tab
            return p;
        }
    }

    protected override void OnHandleCreated(EventArgs e) { base.OnHandleCreated(e); ApplySize(); }
    protected override void OnDpiChanged(DpiChangedEventArgs e) { base.OnDpiChanged(e); ApplySize(); Invalidate(); }
    protected override void OnPaint(PaintEventArgs e) => Render?.Invoke(e.Graphics, DeviceDpi / 96f);
}

sealed class TrayApp : ApplicationContext
{
    readonly Settings _settings = Settings.Load();
    readonly NotifyIcon _tray = new() { Visible = true, Text = "SensorFree" };
    readonly Canvas _widget = new(Draw.WidgetSize) { NoActivate = true };
    readonly System.Windows.Forms.Timer _timer = new() { Interval = 5000 };
    readonly AlertPolicy _alerts = new();

    IGlucoseSource? _source;
    HistoryStore _history = new(null);
    MainForm? _main;
    ChangeNotifier _changes = new();
    DateTime _nextUpdateCheck = DateTime.UtcNow.AddSeconds(30);
    bool _updating;
    Snapshot? _snapshot;
    string? _error;
    DateTime _nextFetch = DateTime.MinValue;
    bool _busy;
    bool _offline; // falló por falta de conexión, no porque Abbott pidiera esperar
    int _generation;

    public TrayApp(bool forceDemo)
    {
        if (forceDemo) _settings.Demo = true;
        L.Set(_settings.Language);
        _ = _widget.Handle; // crea los controles en el hilo de la interfaz
        _widget.Render = (g, sc) => Draw.Widget(g, sc, _settings, _snapshot, DateTime.UtcNow);
        SetupWidgetMouse();

        var menu = new ContextMenuStrip();
        _menu = menu;
        BuildMenu();
        _tray.ContextMenuStrip = menu;
        _widget.ContextMenuStrip = menu;
        _tray.MouseClick += (_, e) =>
        {
            if (e.Button == MouseButtons.Left) ShowMain();
        };
        _tray.BalloonTipClicked += (_, _) => ShowMain();
        // Abrir SensorFree otra vez (menú Inicio) muestra la ventana de la copia que ya está en marcha.
        ThreadPool.RegisterWaitForSingleObject(ShowRequest, (_, _) => _widget.BeginInvoke(ShowMain), null, -1, false);

        NetworkChange.NetworkAddressChanged += OnNetworkChanged;

        ResetSource();
        Refresh();
        ShowWidget();
        _timer.Tick += async (_, _) => await TickAsync();
        _timer.Start();
        if (_source is null) _widget.BeginInvoke(Configure);
        else _ = TickAsync();
    }

    /// <summary>En cuanto vuelve la red se consulta de nuevo, sin esperar.</summary>
    void OnNetworkChanged(object? sender, EventArgs e) => _widget.BeginInvoke(() =>
    {
        if (!_offline || !NetworkInterface.GetIsNetworkAvailable()) return;
        _nextFetch = DateTime.MinValue;
        _ = TickAsync();
    });

    ContextMenuStrip _menu = null!;

    void BuildMenu()
    {
        var menu = _menu;
        menu.Items.Clear();
        menu.Items.Add(new ToolStripMenuItem("SensorFree " + L.Version) { Enabled = false });
        menu.Items.Add(L.t("Abrir SensorFree", "Open SensorFree"), null, (_, _) => ShowMain());
        menu.Items.Add(L.t("Actualizar ahora", "Refresh now"), null, (_, _) => { _nextFetch = DateTime.MinValue; _ = TickAsync(); });
        menu.Items.Add(L.t("Silenciar alertas 30 min", "Snooze alerts 30 min"), null, (_, _) => _alerts.Snooze(DateTime.UtcNow, TimeSpan.FromMinutes(30)));
        var widgetItem = new ToolStripMenuItem(L.t("Widget flotante", "Floating widget")) { Checked = _settings.Widget, CheckOnClick = true };
        widgetItem.Click += (_, _) => { _settings.Widget = widgetItem.Checked; _settings.Save(); ShowWidget(); };
        menu.Items.Add(widgetItem);
        var startItem = new ToolStripMenuItem(L.t("Iniciar con Windows", "Start with Windows")) { Checked = StartsWithWindows, CheckOnClick = true };
        startItem.Click += (_, _) => StartsWithWindows = startItem.Checked;
        menu.Items.Add(startItem);
        menu.Items.Add(L.t("Mi teléfono…", "My phone…"), null, (_, _) => ShowPhone());
        menu.Items.Add(L.t("Configuración…", "Settings…"), null, (_, _) => Configure());
        menu.Items.Add(L.t("Buscar actualizaciones", "Check for updates"), null, (_, _) => _ = CheckUpdateAsync(true));
        menu.Items.Add(L.t("☕ Donaciones", "☕ Donations"), null, (_, _) => System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(L.DonateUrl) { UseShellExecute = true }));
        menu.Items.Add(L.t("Aviso legal", "Legal notice"), null, (_, _) => MessageBox.Show(L.Legal, "SensorFree"));
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add(L.t("Salir", "Exit"), null, (_, _) => ExitThread());
    }

    static bool StartsWithWindows
    {
        get
        {
            using var key = Registry.CurrentUser.OpenSubKey(Installer.RunKey);
            return key?.GetValue("SensorFree") is not null;
        }
        set
        {
            using var key = Registry.CurrentUser.CreateSubKey(Installer.RunKey);
            if (value) key.SetValue("SensorFree", $"\"{Environment.ProcessPath}\"");
            else key.DeleteValue("SensorFree", false);
        }
    }

    void ResetSource()
    {
        _generation++;
        var password = _settings.GetPassword();
        _source = Sources.Create(_settings, password);
        _snapshot = null;
        _changes = new();
        _history = _settings.Demo || (_settings.Email.Length == 0 && _settings.Source != Sources.Phone) ? new HistoryStore(null) : new HistoryStore(HistoryStore.FileFor(_settings.HistoryKey));
        _error = _source is null ? L.t("Abre Configuración y escribe tu cuenta.", "Open Settings and enter your account.") : null;
        _nextFetch = DateTime.MinValue;
    }

    async Task CheckUpdateAsync(bool manual)
    {
        if (_updating) return;
        _updating = true;
        _nextUpdateCheck = DateTime.UtcNow.AddHours(24);
        try
        {
            var update = await Updater.CheckAsync();
            if (update is null)
            {
                if (manual) MessageBox.Show(L.t($"Ya tienes la última versión ({L.Version}).", $"You have the latest version ({L.Version})."), "SensorFree");
            }
            else if (MessageBox.Show(L.t($"Hay una versión nueva: {update.Version}. ¿Instalarla ahora?", $"A new version is available: {update.Version}. Install it now?"),
                         "SensorFree", MessageBoxButtons.YesNo, MessageBoxIcon.Question) == DialogResult.Yes)
                await DownloadAsync(update);
        }
        catch (Exception e)
        {
            // Sin conexión no es un error que merezca interrumpir, salvo que lo hayas pedido.
            if (manual) MessageBox.Show(L.t("No se pudo actualizar: ", "Could not update: ") + e.Message, "SensorFree");
        }
        finally { _updating = false; }
    }

    static async Task DownloadAsync(Update update)
    {
        using var window = new Form
        {
            Text = "SensorFree", FormBorderStyle = FormBorderStyle.FixedDialog, ControlBox = false, TopMost = true,
            StartPosition = FormStartPosition.CenterScreen, AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink,
            Font = new Font("Segoe UI", 9.5f),
        };
        var layout = new FlowLayoutPanel { FlowDirection = FlowDirection.TopDown, AutoSize = true, Padding = new Padding(16) };
        var label = new Label { AutoSize = true };
        var bar = new ProgressBar { Width = 320 * window.DeviceDpi / 96 };
        layout.Controls.AddRange([label, bar]);
        window.Controls.Add(layout);
        void Show(int percent)
        {
            if (window.IsDisposed) return;
            bar.Value = Math.Clamp(percent, 0, 100);
            label.Text = L.t($"Descargando la versión {update.Version}… {percent} %", $"Downloading version {update.Version}… {percent} %");
        }
        Show(0);
        window.Show();
        await Updater.InstallAsync(update, new Progress<int>(Show));
    }

    async Task TickAsync()
    {
        if (_settings.CheckUpdates && DateTime.UtcNow >= _nextUpdateCheck) _ = CheckUpdateAsync(false);
        if (_source is not null && !_busy && DateTime.UtcNow >= _nextFetch)
        {
            _busy = true;
            int generation = _generation;
            var wait = TimeSpan.FromSeconds(60);
            try
            {
                var snap = await _source.FetchAsync();
                if (generation == _generation)
                {
                    _snapshot = snap;
                    _error = null;
                    _offline = false;
                    // Si el disco falla, la lectura actual se sigue mostrando.
                    try { _history.Add(snap.History); }
                    catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
                }
            }
            catch (Exception ex)
            {
                if (generation == _generation)
                {
                    _error = ex is LluException ? ex.Message : L.t("Sin conexión: ", "Offline: ") + ex.Message;
                    if (ex is LluException { RetryAfter: { } retry }) wait = retry;
                    // Sin conexión se insiste antes: la red puede tardar unos segundos en responder.
                    _offline = ex is HttpRequestException or IOException or TaskCanceledException;
                    if (_offline) wait = TimeSpan.FromSeconds(15);
                }
            }
            finally { _busy = false; }
            if (generation == _generation) _nextFetch = DateTime.UtcNow + wait;
        }
        Refresh();
    }

    void Refresh()
    {
        var now = DateTime.UtcNow;
        var r = _snapshot?.Current;
        var level = r is null ? Level.Stale : _settings.LevelOf(r, now);
        var value = r is null ? "?" : _settings.Format(r.Mgdl);

        var old = _tray.Icon;
        _tray.Icon = Draw.TrayIcon(value, level, SystemInformation.SmallIconSize.Width);
        old?.Dispose();
        var tip = r is null ? _error ?? L.t("Conectando…", "Connecting…")
            : L.t($"{value} {_settings.Unit} {r.Arrow} · hace {r.AgeMinutes(now)} min", $"{value} {_settings.Unit} {r.Arrow} · {r.AgeMinutes(now)} min ago") + (_settings.Demo ? " · DEMO" : "");
        _tray.Text = tip.Length > 127 ? tip[..127] : tip;

        _widget.Invalidate();
        _main?.UpdateData();

        if (r is null) return;
        bool alerted = _alerts.ShouldAlert(level, _settings, now);
        if (alerted) Alert(level, value, r, now);
        // Nunca se avisa de un cambio con un dato viejo. La primera lectura solo fija la referencia.
        if (level == Level.Stale || _changes.Change(r.Mgdl, _settings.ChangeDelta) is not { } change) return;
        // Un aviso de baja o alta tiene prioridad: Windows solo muestra una notificación a la vez.
        if (change == 0 || alerted || !_settings.ChangeAlerts || _alerts.IsSnoozed(now)) return;
        var difference = (change > 0 ? "+" : "-") + _settings.Format(Math.Abs(change));
        _tray.ShowBalloonTip(8000, $"{value} {_settings.Unit} {r.Arrow}",
            L.t($"Cambió {difference} desde el último aviso.", $"Changed {difference} since the last notice."), ToolTipIcon.Info);
        if (_settings.Sound) SystemSounds.Asterisk.Play();
    }

    void Alert(Level level, string value, Reading r, DateTime now)
    {
        var title = level switch
        {
            Level.UrgentLow => L.t("⚠ Glucosa MUY BAJA", "⚠ VERY LOW glucose"),
            Level.Low => L.t("Glucosa baja", "Low glucose"),
            Level.High => L.t("Glucosa alta", "High glucose"),
            _ => L.t("Sin datos del sensor", "No sensor data"),
        };
        var text = level == Level.Stale
            ? L.t($"La última lectura es de hace {r.AgeMinutes(now)} min.", $"The last reading is {r.AgeMinutes(now)} min old.")
            : $"{value} {_settings.Unit} {r.Arrow}";
        _tray.ShowBalloonTip(10000, title, text, level == Level.High ? ToolTipIcon.Info : ToolTipIcon.Warning);
        if (_settings.Sound) (level == Level.UrgentLow ? SystemSounds.Hand : SystemSounds.Exclamation).Play();
    }

    public static readonly EventWaitHandle ShowRequest = new(false, EventResetMode.AutoReset, "SensorFree.Show");

    void ShowMain()
    {
        if (_main is not { IsDisposed: false })
            _main = new MainForm(_settings, () => _history, () => (_snapshot, _error), SensorText, Configure, ShowPhone);
        // Un segundo clic la cierra; el clic que ya la cerró al quitarle el foco no la reabre.
        if (_main.Visible) { _main.Hide(); return; }
        if (DateTime.UtcNow - _main.HiddenAt < TimeSpan.FromMilliseconds(300)) return;
        _main.Place(Screen.FromPoint(Cursor.Position));
        _main.UpdateData();
        _main.Show();
        _main.Activate();
    }

    string SensorText() => _snapshot?.SensorStartUtc is { } start
        ? L.t($"Sensor activo desde {start.ToLocalTime():d/M HH:mm} (día {(int)(DateTime.UtcNow - start).TotalDays + 1})",
              $"Sensor active since {start.ToLocalTime():M/d HH:mm} (day {(int)(DateTime.UtcNow - start).TotalDays + 1})")
        : "";

    void ShowWidget()
    {
        if (!_settings.Widget) { _widget.Hide(); return; }
        var saved = new Point(_settings.WidgetX, _settings.WidgetY);
        _widget.Location = saved;
        _widget.ApplySize();
        // Si no hay posición guardada o el monitor ya no existe, va sobre la barra de tareas, a la derecha.
        if (!Screen.AllScreens.Any(sc => sc.Bounds.IntersectsWith(new Rectangle(saved, _widget.Size))))
        {
            var area = Screen.PrimaryScreen!.WorkingArea;
            _widget.Location = new Point(area.Right - _widget.Width - 12, area.Bottom - _widget.Height - 8);
        }
        _widget.Show();
    }

    void SetupWidgetMouse()
    {
        Point start = default, origin = default;
        bool moved = false;
        _widget.MouseDown += (_, e) =>
        {
            if (e.Button != MouseButtons.Left) return;
            start = Cursor.Position; origin = _widget.Location; moved = false;
        };
        _widget.MouseMove += (_, e) =>
        {
            if (e.Button != MouseButtons.Left) return;
            var d = new Size(Cursor.Position.X - start.X, Cursor.Position.Y - start.Y);
            if (Math.Abs(d.Width) + Math.Abs(d.Height) > 4) moved = true;
            if (moved) _widget.Location = origin + d;
        };
        _widget.MouseUp += (_, e) =>
        {
            if (e.Button != MouseButtons.Left) return;
            if (!moved) { ShowMain(); return; }
            (_settings.WidgetX, _settings.WidgetY) = (_widget.Left, _widget.Top);
            _settings.Save();
        };
    }

    PhoneForm? _phone;

    void ShowPhone()
    {
        if (_phone is not { IsDisposed: false })
            _phone = new PhoneForm(_settings, () => { ResetSource(); Refresh(); _ = TickAsync(); });
        _phone.Show();
        _phone.Activate();
    }

    bool _configuring;

    void Configure()
    {
        if (_configuring) return;
        _configuring = true;
        _phone?.Close();
        using var form = new SettingsForm(_settings);
        if (form.ShowDialog() == DialogResult.OK)
        {
            _settings.Save();
            L.Set(_settings.Language);
            BuildMenu();
            bool reopen = _main is { IsDisposed: false, Visible: true };
            _main?.Close(); // se abre de nuevo con el idioma y las unidades elegidas
            ResetSource();
            ShowWidget();
            Refresh();
            if (reopen) ShowMain();
            _ = TickAsync();
        }
        _configuring = false;
    }

    protected override void ExitThreadCore()
    {
        NetworkChange.NetworkAddressChanged -= OnNetworkChanged;
        _timer.Stop();
        _tray.Visible = false;
        _tray.Dispose();
        base.ExitThreadCore();
    }
}
