using System.Diagnostics;
using Microsoft.Win32;

namespace SensorFree;

/// <summary>Instalación para el usuario actual, sin permisos de administrador.</summary>
static class Installer
{
    public const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
    const string UninstallKey = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\SensorFree";

    static readonly string Folder = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs", "SensorFree");
    public static readonly string Target = Path.Combine(Folder, "SensorFree.exe");

    // La app se llamaba Glucofree: al instalarse, la sustituye y conserva si arrancaba con Windows.
    const string OldName = "Glucofree";
    static readonly string OldFolder = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs", OldName);
    static readonly string OldTarget = Path.Combine(OldFolder, OldName + ".exe");
    static readonly string OldShortcut = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.Programs), OldName + ".lnk");
    const string OldUninstallKey = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\" + OldName;
    static readonly string Shortcut = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.Programs), "SensorFree.lnk");

    // Solo se instala el ejecutable publicado (sin .dll al lado), no las compilaciones de desarrollo.
    public static bool ShouldInstall =>
        Environment.ProcessPath is { } path
        && !string.Equals(path, Target, StringComparison.OrdinalIgnoreCase)
        && !File.Exists(Path.ChangeExtension(path, ".dll"));

    /// <summary>Cierra la copia instalada que esté abierta, para poder sustituirla o borrarla.</summary>
    public static void StopRunning()
    {
        foreach (var (name, path) in new[] { ("SensorFree", Target), (OldName, OldTarget) })
            foreach (var p in Process.GetProcessesByName(name))
            {
                try
                {
                    if (p.Id != Environment.ProcessId
                        && string.Equals(p.MainModule?.FileName, path, StringComparison.OrdinalIgnoreCase))
                    {
                        p.Kill();
                        p.WaitForExit(5000);
                    }
                }
                catch (Exception e) when (e is System.ComponentModel.Win32Exception or InvalidOperationException) { }
            }
    }

    public static void Install()
    {
        Directory.CreateDirectory(Folder);
        File.Copy(Environment.ProcessPath!, Target, true);

        dynamic shell = Activator.CreateInstance(Type.GetTypeFromProgID("WScript.Shell")!)!;
        dynamic link = shell.CreateShortcut(Shortcut);
        link.TargetPath = Target;
        link.WorkingDirectory = Folder;
        link.Save();

        // Solo en la primera instalación: al actualizar se respeta lo que elegiste.
        // Si venía de Glucofree, se conserva lo que tuvieras elegido allí.
        bool hadOld;
        using (var key0 = Registry.CurrentUser.OpenSubKey(OldUninstallKey)) hadOld = key0 is not null;
        bool oldAutostart;
        using (var run = Registry.CurrentUser.OpenSubKey(RunKey)) oldAutostart = run?.GetValue(OldName) is not null;
        using (var installed = Registry.CurrentUser.OpenSubKey(UninstallKey))
            if (installed is null && (!hadOld || oldAutostart))
            {
                using var run = Registry.CurrentUser.CreateSubKey(RunKey);
                run.SetValue("SensorFree", $"\"{Target}\"");
            }
        RemoveOldInstall();

        using var key = Registry.CurrentUser.CreateSubKey(UninstallKey);
        key.SetValue("DisplayName", "SensorFree");
        key.SetValue("DisplayVersion", L.Version);
        key.SetValue("Publisher", "SensorFree");
        key.SetValue("DisplayIcon", Target);
        key.SetValue("InstallLocation", Folder);
        key.SetValue("UninstallString", $"\"{Target}\" --uninstall");
        key.SetValue("NoModify", 1);
        key.SetValue("NoRepair", 1);
    }

    static void RemoveOldInstall()
    {
        using (var run = Registry.CurrentUser.CreateSubKey(RunKey)) run.DeleteValue(OldName, false);
        Registry.CurrentUser.DeleteSubKeyTree(OldUninstallKey, false);
        try
        {
            File.Delete(OldShortcut);
            if (Directory.Exists(OldFolder)) Directory.Delete(OldFolder, true);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
    }

    public static void Uninstall()
    {
        if (MessageBox.Show(L.t("¿Desinstalar SensorFree y borrar su configuración e historial?", "Uninstall SensorFree and delete its settings and history?"),
                "SensorFree", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return;

        StopRunning();
        using (var run = Registry.CurrentUser.CreateSubKey(RunKey)) run.DeleteValue("SensorFree", false);
        Registry.CurrentUser.DeleteSubKeyTree(UninstallKey, false);
        File.Delete(Shortcut);
        if (Directory.Exists(Settings.Folder)) Directory.Delete(Settings.Folder, true);

        // El ejecutable no puede borrarse a sí mismo: lo hace cmd un momento después de salir.
        if (string.Equals(Environment.ProcessPath, Target, StringComparison.OrdinalIgnoreCase))
            Process.Start(new ProcessStartInfo("cmd.exe", $"/c ping -n 4 127.0.0.1 >nul & rmdir /s /q \"{Folder}\"")
            {
                CreateNoWindow = true,
                UseShellExecute = false,
                WorkingDirectory = Path.GetTempPath(),
            });
    }
}
