using System.Drawing.Imaging;
using Glucofree;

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
    var view = new GraphWindow { CursorUtc = DateTime.UtcNow.AddHours(-4) };
    Save("panel.png", Draw.PanelSize, g => Draw.Panel(g, 2, s, snap, snap.History, view, null, DateTime.UtcNow));
    var history = new HistoryStore(null);
    history.Add(snap.History);
    var week = history.Between(DateTime.UtcNow.AddDays(-7), DateTime.UtcNow);
    var stats = Stats.Compute(week, 7);
    var analysis = Analysis.Compute(week, history.Between(DateTime.UtcNow.AddDays(-14), DateTime.UtcNow.AddDays(-7)), 7, s);
    Save("stats.png", new Size(StatsPainter.Width, StatsPainter.Height(stats, analysis)), g =>
    {
        g.Clear(Draw.Background);
        g.ScaleTransform(2, 2);
        StatsPainter.Paint(g, s, stats, analysis, "Sensor: demo", 14);
    });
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
    // La ventana real, para comprobar que se abre y se pinta.
    using var form = new MainForm(s, () => history, () => (snap, null), () => "Sensor: demo", () => { });
    form.Show();
    Application.DoEvents();
    using (var shot = new Bitmap(form.Width, form.Height))
    {
        form.DrawToBitmap(shot, new Rectangle(Point.Empty, form.Size));
        shot.Save(Path.Combine(folder, "mainform.png"), ImageFormat.Png);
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

using var mutex = new Mutex(true, "Glucofree.SingleInstance", out bool first);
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
        MessageBox.Show(L.t("No se pudo instalar: ", "Could not install: ") + e.Message, "Glucofree");
    }
}

Application.Run(new TrayApp(args.Contains("--demo")));
