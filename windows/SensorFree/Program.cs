using System.Drawing.Imaging;
using SensorFree;

ApplicationConfiguration.Initialize();

// --render <carpeta>: genera imágenes de muestra con datos de demostración.
if (args is ["--render", var folder])
{
    Directory.CreateDirectory(folder);
    var s = new Settings();
    var snap = await new DemoSource().FetchAsync();
    void Save(string name, Size size, Action<Graphics> draw)
    {
        using var bmp = new Bitmap(size.Width * 2, size.Height * 2);
        using (var g = Graphics.FromImage(bmp)) draw(g);
        bmp.Save(Path.Combine(folder, name), ImageFormat.Png);
    }
    var history = new HistoryStore(null);
    history.Add(snap.History);
    Save("widget.png", Draw.WidgetSize, g => Draw.Widget(g, 2, s, snap, DateTime.UtcNow));
    Save("tray.png", new Size(110, 30), g =>
    {
        g.Clear(Color.FromArgb(31, 78, 150));
        var samples = new[] { ("105", Level.InRange), ("62", Level.Low), ("245", Level.High), ("48", Level.UrgentLow), ("?", Level.Stale) };
        for (int i = 0; i < samples.Length; i++)
        {
            using var icon = Draw.TrayBitmap(samples[i].Item1, samples[i].Item2, 32);
            g.DrawImage(icon, 8 + i * 42, 14, 32, 32);
        }
    });
    // La ventana principal, pestaña por pestaña.
    using var form = new MainForm(s, () => history, () => (snap, null), () => "Sensor: demo", () => { }, () => { });
    string[] names = ["panel.png", "analisis.png", "dias.png", "salud.png"];
    for (int tab = 0; tab < names.Length; tab++)
    {
        form.Tab = tab;
        using var shot = new Bitmap(MainForm.Logical.Width * 3 / 2, MainForm.Logical.Height * 3 / 2);
        using (var g = Graphics.FromImage(shot)) form.Render(g, 1.5f);
        shot.Save(Path.Combine(folder, names[tab]), ImageFormat.Png);
    }
    using var setup = new SettingsForm(new Settings { Email = "demo@example.com" });
    setup.Show();
    Application.DoEvents();
    using (var shot = new Bitmap(setup.Width, setup.Height))
    {
        setup.DrawToBitmap(shot, new Rectangle(Point.Empty, setup.Size));
        shot.Save(Path.Combine(folder, "config.png"), ImageFormat.Png);
    }
    return;
}

if (args.Contains("--uninstall"))
{
    L.Set(Settings.Load().Language);
    Installer.Uninstall();
    return;
}

// Al abrir un instalador más nuevo, se cierra la copia anterior para actualizarla.
if (Installer.ShouldInstall && !args.Contains("--demo")) Installer.StopRunning();
if (!args.Contains("--demo")) Settings.MigrateOldData(); // viene de la app llamada Glucofree

using var mutex = new Mutex(true, "SensorFree.SingleInstance", out bool first);
if (!first)
{
    TrayApp.ShowRequest.Set(); // ya está en marcha: que muestre la ventana
    return;
}

// Nadie usa la app sin aceptar antes el aviso legal.
var settings = Settings.Load();
L.Set(settings.Language);
if (settings.AcceptedTerms < L.TermsVersion)
{
    using var terms = new TermsForm();
    if (terms.ShowDialog() != DialogResult.OK) return;
    settings.AcceptedTerms = L.TermsVersion;
    settings.Save();
}
if (Installer.ShouldInstall && !args.Contains("--demo"))
{
    try
    {
        Installer.Install();
        mutex.ReleaseMutex();
        System.Diagnostics.Process.Start(Installer.Target);
        return;
    }
    catch (Exception e)
    {
        // Si no se puede instalar, la app sigue funcionando desde donde está.
        MessageBox.Show(L.t("No se pudo instalar: ", "Could not install: ") + e.Message, "SensorFree");
    }
}

Application.Run(new TrayApp(args.Contains("--demo")));
