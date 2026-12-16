namespace SensorFree;

/// <summary>Emparejar el teléfono y ver las mediciones que reenvía.</summary>
sealed class PhoneForm : Form
{
    readonly Settings _settings;
    readonly Action _changed;
    readonly FlowLayoutPanel _layout = new() { Dock = DockStyle.Fill, FlowDirection = FlowDirection.TopDown, WrapContents = false, AutoScroll = true };
    readonly System.Windows.Forms.Timer _timer = new() { Interval = 60_000 };
    PhoneData? _data;
    // Búsqueda automática del teléfono mientras no haya emparejamiento.
    CancellationTokenSource? _search;
    Label? _searching, _number;
    Button? _again;
    string _typed = "";
    string _status = "";
    bool _busy;
    static readonly int[] Ranges = [1, 7, 30];
    int _days = 1;

    public PhoneForm(Settings settings, Action changed)
    {
        (_settings, _changed) = (settings, changed);
        Text = L.t("SensorFree - Mi teléfono", "SensorFree - My phone");
        Icon = Draw.TrayIcon("G", Level.InRange, 32);
        BackColor = Draw.Background;
        ForeColor = Color.White;
        AutoScaleMode = AutoScaleMode.None;
        // El tamaño sigue la escala de la pantalla, sin pasarse del área visible.
        var area = Screen.FromPoint(Cursor.Position).WorkingArea;
        var scale = DeviceDpi / 96f;
        ClientSize = new Size(Math.Min((int)(460 * scale), area.Width - 40), Math.Min((int)(620 * scale), area.Height - 60));
        MinimumSize = new Size(Math.Min((int)(400 * scale), area.Width), Math.Min((int)(320 * scale), area.Height));
        StartPosition = FormStartPosition.CenterScreen;
        Font = new Font("Segoe UI", 10f);
        _layout.Padding = new Padding(16);
        Controls.Add(_layout);
        _timer.Tick += async (_, _) => await RefreshAsync();
        FormClosed += (_, _) => { _timer.Dispose(); _search?.Cancel(); };
        Shown += async (_, _) => { if (Paired) await RefreshAsync(); else await SearchAsync(); };
        _timer.Start();
        Rebuild();
    }

    bool Paired => _settings.GetPhoneCode().Length > 0;

    int Wide => Math.Max(200, ClientSize.Width - _layout.Padding.Horizontal - SystemInformation.VerticalScrollBarWidth - 12);

    Label Say(string text, float size = 10f, Color? color = null, bool bold = false)
    {
        var label = new Label
        {
            Text = text, AutoSize = true, MaximumSize = new Size(Wide, 0), ForeColor = color ?? Color.White,
            Font = new Font("Segoe UI", size, bold ? FontStyle.Bold : FontStyle.Regular), Margin = new Padding(0, 4, 0, 4),
        };
        _layout.Controls.Add(label);
        return label;
    }

    Button Press(string text, Action click)
    {
        var button = new Button { Text = text, AutoSize = true, Padding = new Padding(10, 4, 10, 4), FlatStyle = FlatStyle.Flat, BackColor = Style.Chip, Margin = new Padding(0, 10, 0, 4) };
        button.Click += (_, _) => click();
        _layout.Controls.Add(button);
        return button;
    }

    TextBox Box(string value)
    {
        var box = new TextBox { Text = value, Width = Wide, BackColor = Style.Chip, ForeColor = Color.White, BorderStyle = BorderStyle.FixedSingle };
        _layout.Controls.Add(box);
        return box;
    }

    void Rebuild()
    {
        // La ventana se redibuja cada minuto: no debe saltar arriba mientras se lee.
        var scroll = -_layout.AutoScrollPosition.Y;
        _layout.SuspendLayout();
        foreach (Control c in _layout.Controls.Cast<Control>().ToArray()) c.Dispose();
        _layout.Controls.Clear();
        (_searching, _number, _again) = (null, null, null);
        if (!Paired) Pairing(); else Readings();
        _layout.ResumeLayout();
        _layout.AutoScrollPosition = new Point(0, scroll);
    }

    void Pairing()
    {
        Say(L.t("Emparejar el teléfono", "Pair your phone"), 14f, bold: true);
        Say(L.t("En el teléfono abre SensorFree → Configuración → «Compartir con mi PC», actívalo y deja esa pantalla abierta. Este PC lo encuentra solo; tú solo aceptas en el teléfono.",
            "On the phone open SensorFree → Settings → \"Share with my PC\", turn it on and keep that screen open. This PC finds it by itself; you only accept on the phone."), color: Draw.Muted);
        _searching = Say(L.t("Buscando tu teléfono…", "Looking for your phone…"), 11f, bold: true);
        _number = Say("", 28f, bold: true);
        _number.Visible = false;
        _again = Press(L.t("Buscar de nuevo", "Search again"), async () => await SearchAsync());
        _again.Visible = false;
        Say(L.t("O escribe el código a mano", "Or type the code by hand"), 9f, Draw.Muted).Margin = new Padding(0, 24, 0, 4);
        Say(L.t("Código", "Code"));
        var code = Box(_typed);
        code.TextChanged += (_, _) => _typed = code.Text;
        code.PlaceholderText = "XXXX-XXXX-XXXX";
        code.CharacterCasing = CharacterCasing.Upper;
        Say(L.t("Dirección del teléfono (solo si no lo encuentra)", "Phone address (only if it is not found)"));
        var address = Box(_settings.PhoneAddress);
        Button? connect = null;
        connect = Press(L.t("Conectar", "Connect"), async () =>
        {
            if (PhoneLink.Clean(code.Text).Length != 12) { MessageBox.Show(this, L.t("El código tiene 12 letras y números.", "The code has 12 letters and numbers."), Text); return; }
            connect!.Enabled = false;
            connect.Text = L.t("Buscando el teléfono…", "Looking for the phone…");
            try
            {
                var (data, host) = await PhoneLink.GetAsync(code.Text, address.Text.Trim());
                if (IsDisposed) return;
                _settings.SetPhoneCode(PhoneLink.Clean(code.Text));
                _settings.PhoneAddress = host;
                _settings.Save();
                _data = data;
                _status = "";
                _search?.Cancel();
                Rebuild();
                _changed();
            }
            catch (Exception e)
            {
                if (IsDisposed) return;
                MessageBox.Show(this, Explain(e), Text);
                connect.Enabled = true;
                connect.Text = L.t("Conectar", "Connect");
            }
        });
        Say(L.t("Los datos viajan cifrados dentro de tu red. Si Windows pregunta por la red, elige «privada».",
            "Data travels encrypted inside your network. If Windows asks about the network, choose \"private\"."), 9f, Draw.Muted);
    }

    /// <summary>Busca el teléfono y pide emparejar, hasta conseguirlo, que lo rechacen o que se cierre la ventana.</summary>
    async Task SearchAsync()
    {
        _search?.Cancel();
        var search = _search = new CancellationTokenSource();
        var ct = search.Token;
        void Tell(string text, string number = "", bool again = false)
        {
            if (IsDisposed || ct.IsCancellationRequested || _searching is null || _number is null || _again is null) return;
            _searching.Text = text;
            _number.Text = number;
            _number.Visible = number.Length > 0;
            _again.Visible = again;
        }
        Tell(L.t("Buscando tu teléfono…", "Looking for your phone…"));
        while (!IsDisposed && !Paired && !ct.IsCancellationRequested)
        {
            try
            {
                var address = _settings.PhoneAddress;
                var host = await PhoneLink.DiscoverAsync(ct: ct) ?? (address.Length > 0 ? address : null);
                if (host is null)
                    Tell(L.t("Buscando tu teléfono… Revisa que esté en la misma red Wi-Fi y con «Compartir con mi PC» activado.",
                        "Looking for your phone… Check it is on the same Wi-Fi network with \"Share with my PC\" on."));
                else
                {
                    Tell(L.t("Teléfono encontrado. Abre en él «Compartir con mi PC».", "Phone found. Open \"Share with my PC\" on it."));
                    var code = await PhoneLink.PairAsync(host, Environment.MachineName,
                        n => Tell(L.t("Acepta en el teléfono si muestra este número:", "Accept on the phone if it shows this number:"), $"{n[..3]} {n[3..]}"), ct: ct);
                    if (code is not null)
                    {
                        _settings.SetPhoneCode(code);
                        _settings.PhoneAddress = host;
                        _settings.Save();
                        (_data, _status) = (null, "");
                        if (IsDisposed) return;
                        Rebuild();
                        _changed();
                        await RefreshAsync();
                        return;
                    }
                }
                await Task.Delay(3000, ct);
            }
            catch (LluException e) { Tell(e.Message, again: true); return; }
            catch (OperationCanceledException) when (ct.IsCancellationRequested) { return; }
            catch (Exception e) when (e is System.Net.Sockets.SocketException or IOException or OperationCanceledException or System.Security.Cryptography.CryptographicException)
            {
                try { await Task.Delay(3000, ct); }
                catch (OperationCanceledException) { return; }
            }
        }
    }

    void Readings()
    {
        Say(L.t("Datos de mi teléfono", "Data from my phone"), 14f, bold: true);
        if (_status.Length > 0) Say(_status, color: Style.Error);
        var use = new CheckBox
        {
            Text = L.t("Usar la glucosa del teléfono en este PC", "Use the phone's glucose on this PC"),
            Checked = _settings.Source == Sources.Phone, AutoSize = true, Margin = new Padding(0, 6, 0, 10),
        };
        use.CheckedChanged += (_, _) =>
        {
            if (use.Checked) { _settings.PreviousSource = _settings.Source; _settings.Source = Sources.Phone; _settings.Demo = false; }
            else _settings.Source = _settings.PreviousSource;
            _settings.Save();
            _changed();
        };
        _layout.Controls.Add(use);
        Say(L.t("Si el teléfono no responde, se lee de tu cuenta como siempre (si la escribiste en Configuración).",
            "If the phone does not answer, it is read from your account as usual (if you entered it in Settings)."), 9f, Draw.Muted);

        if (_data is null) Say(L.t("Conectando…", "Connecting…"), color: Draw.Muted);
        else
        {
            if (_data.Demo) Say(L.t("El teléfono está en modo demostración: datos inventados.", "The phone is in demo mode: made-up data."), color: Style.Error);
            Periods();
            var to = DateTime.UtcNow;
            var from = to.AddDays(-_days);
            if (_data.Glucose.Count > 0)
            {
                var last = _data.Glucose[^1];
                Row(L.t("Glucosa", "Glucose"), $"{_settings.Format(last.Mgdl)} {_settings.Unit} {last.Arrow}", last.TimeUtc, "");
                var readings = _data.Glucose.Where(r => r.TimeUtc >= from).Select(r => new PhoneSample(r.TimeUtc, r.Mgdl, 0)).ToList();
                Chart(readings, from, to, v => _settings.Format((int)Math.Round(v)), false, false);
            }
            // Lo que no tiene ninguna medición no se muestra; aparece solo cuando el teléfono lo mande.
            var health = _data.Health.Where(h => h.Samples.Count > 0).ToList();
            foreach (var series in health)
            {
                var (name, unit, _) = PhoneLink.Describe(series.Id);
                var last = series.Samples[^1];
                var paired = series.Id == "bp";
                var daily = series.Id is "steps" or "sleep";
                string F(double v) => PhoneLink.Format(series.Id, v);
                Row(name, (paired ? $"{F(last.A)}/{F(last.B)}" : F(last.A)) + " " + unit, last.TimeUtc, "");
                // Los totales diarios no tienen gráfica de un solo día: se muestran los últimos 7.
                var since = daily && _days == 1 ? to.AddDays(-7) : from;
                Chart(series.Samples.Where(s => s.TimeUtc >= since).ToList(), since, to, F, daily, paired);
            }
            if (_data.Glucose.Count == 0 && health.Count == 0)
                Say(L.t("El teléfono todavía no tiene mediciones que enviar.", "The phone has no measurements to send yet."), color: Draw.Muted);
        }
        Press(L.t("Desemparejar", "Unpair"), () =>
        {
            _settings.SetPhoneCode("");
            if (_settings.Source == Sources.Phone) _settings.Source = _settings.PreviousSource;
            _settings.Save();
            _data = null;
            _status = "";
            Rebuild();
            _changed();
            BeginInvoke(async () => await SearchAsync());
        });
        Say(L.t("SensorFree no es una aplicación médica: no interpreta estos datos.", "SensorFree is not a medical app: it does not interpret this data."), 9f, Draw.Muted);
    }

    void Periods()
    {
        var row = new FlowLayoutPanel { AutoSize = true, Margin = new Padding(0, 4, 0, 4), WrapContents = false };
        foreach (var days in Ranges)
        {
            var button = new Button
            {
                Text = days == 1 ? L.t("24 h", "24 h") : L.t($"{days} días", $"{days} days"), AutoSize = true,
                FlatStyle = FlatStyle.Flat, BackColor = days == _days ? Style.Hover : Style.Chip, Margin = new Padding(0, 0, 6, 0),
            };
            button.Click += (_, _) => { _days = days; BeginInvoke(Rebuild); };
            row.Controls.Add(button);
        }
        _layout.Controls.Add(row);
    }

    void Chart(IReadOnlyList<PhoneSample> samples, DateTime from, DateTime to, Func<double, string> format, bool bars, bool pair) =>
        _layout.Controls.Add(new PhoneChart(samples, from, to, format, bars, pair) { Size = new Size(Wide, (int)(110 * DeviceDpi / 96f)) });

    void Row(string name, string value, DateTime timeUtc, string extra)
    {
        var minutes = Math.Max(0, (int)(DateTime.UtcNow - timeUtc).TotalMinutes);
        var ago = minutes < 90 ? L.t($"hace {minutes} min", $"{minutes} min ago") : L.t($"hace {minutes / 60} h", $"{minutes / 60} h ago");
        Say(name, 9f, Draw.Muted).Margin = new Padding(0, 10, 0, 0);
        Say(value, 18f, bold: true).Margin = new Padding(0);
        Say(extra.Length > 0 ? $"{ago} · {extra}" : ago, 9f, Draw.Muted).Margin = new Padding(0);
    }

    static string Explain(Exception e) => e is LluException ? e.Message
        : L.t("No se pudo conectar: ", "Could not connect: ") + e.Message;

    async Task RefreshAsync()
    {
        if (_busy || !Paired) return;
        _busy = true;
        try
        {
            var (data, host) = await PhoneLink.GetAsync(_settings.GetPhoneCode(), _settings.PhoneAddress);
            if (IsDisposed) return;
            if (host != _settings.PhoneAddress) { _settings.PhoneAddress = host; _settings.Save(); }
            (_data, _status) = (data, "");
        }
        catch (Exception e)
        {
            if (IsDisposed) return;
            _status = Explain(e);
        }
        finally { _busy = false; }
        if (Paired) Rebuild();
    }
}
