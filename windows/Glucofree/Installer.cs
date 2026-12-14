using System.Diagnostics;
using Microsoft.Win32;

namespace Glucofree;

/// <summary>Instalación para el usuario actual, sin permisos de administrador.</summary>
static class Installer
{
    public const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
    const string UninstallKey = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\Glucofree";

    static readonly string Folder = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs", "Glucofree");
    public static readonly string Target = Path.Combine(Folder, "Glucofree.exe");
    static readonly string Shortcut = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.Programs), "Glucofree.lnk");

    // Solo se instala el ejecutable publicado (sin .dll al lado), no las compilaciones de desarrollo.
    public static bool ShouldInstall =>
        Environment.ProcessPath is { } path
        && !string.Equals(path, Target, StringComparison.OrdinalIgnoreCase)
        && !File.Exists(Path.ChangeExtension(path, ".dll"));

    /// <summary>Cierra la copia instalada que esté abierta, para poder sustituirla o borrarla.</summary>
    public static void StopRunning()
    {
        foreach (var p in Process.GetProcessesByName("Glucofree"))
        {
            try
            {
                if (p.Id != Environment.ProcessId
                    && string.Equals(p.MainModule?.FileName, Target, StringComparison.OrdinalIgnoreCase))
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
        using (var installed = Registry.CurrentUser.OpenSubKey(UninstallKey))
            if (installed is null)
            {
                using var run = Registry.CurrentUser.CreateSubKey(RunKey);
                run.SetValue("Glucofree", $"\"{Target}\"");
            }

        using var key = Registry.CurrentUser.CreateSubKey(UninstallKey);
        key.SetValue("DisplayName", "Glucofree");
        key.SetValue("DisplayVersion", L.Version);
        key.SetValue("Publisher", "Glucofree");
        key.SetValue("DisplayIcon", Target);
        key.SetValue("InstallLocation", Folder);
        key.SetValue("UninstallString", $"\"{Target}\" --uninstall");
        key.SetValue("NoModify", 1);
        key.SetValue("NoRepair", 1);
    }

    public static void Uninstall()
    {
        if (MessageBox.Show(L.t("¿Desinstalar Glucofree y borrar su configuración e historial?", "Uninstall Glucofree and delete its settings and history?"),
                "Glucofree", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return;

        StopRunning();
        using (var run = Registry.CurrentUser.CreateSubKey(RunKey)) run.DeleteValue("Glucofree", false);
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
