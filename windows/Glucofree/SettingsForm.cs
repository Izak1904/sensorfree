namespace Glucofree;

/// <summary>Los umbrales se escriben siempre en mg/dL.</summary>
sealed class SettingsForm : Form
{
    public SettingsForm(Settings s)
    {
        Text = L.t("Glucofree - Configuración", "Glucofree - Settings");
        Font = new Font("Segoe UI", 9.5f);
        AutoScaleMode = AutoScaleMode.Dpi;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = MinimizeBox = false;
        StartPosition = FormStartPosition.CenterScreen;
        AutoSize = true;
        AutoSizeMode = AutoSizeMode.GrowAndShrink;

        var table = new TableLayoutPanel { ColumnCount = 2, AutoSize = true, Padding = new Padding(16) };
        Controls.Add(table);

        T Row<T>(string label, T control) where T : Control
        {
            table.Controls.Add(new Label { Text = label, AutoSize = true, Anchor = AnchorStyles.Left });
            control.Width = 220;
            table.Controls.Add(control);
            return control;
        }
        CheckBox Check(string label, bool value)
        {
            var box = new CheckBox { Text = label, Checked = value, AutoSize = true };
            table.Controls.Add(box);
            table.SetColumnSpan(box, 2);
            return box;
        }
        NumericUpDown Number(string label, int value, int min, int max) =>
            Row(label, new NumericUpDown { Minimum = min, Maximum = max, Value = Math.Clamp(value, min, max) });

        var email = Row(L.t("Correo LibreLinkUp", "LibreLinkUp email"), new TextBox { Text = s.Email });
        var password = Row(L.t("Contraseña", "Password"), new TextBox
        {
            UseSystemPasswordChar = true,
            PlaceholderText = s.ProtectedPassword.Length > 0 ? L.t("(guardada)", "(saved)") : "",
        });
        var unit = Row(L.t("Unidad", "Unit"), new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList });
        unit.Items.AddRange(["mg/dL", "mmol/L"]);
        unit.SelectedIndex = s.Mmol ? 1 : 0;
        var urgent = Number(L.t("Muy baja (mg/dL)", "Very low (mg/dL)"), s.UrgentLow, 40, 80);
        var low = Number(L.t("Baja (mg/dL)", "Low (mg/dL)"), s.Low, 60, 120);
        var high = Number(L.t("Alta (mg/dL)", "High (mg/dL)"), s.High, 120, 400);
        var stale = Number(L.t("Sin datos tras (min)", "No data after (min)"), s.StaleMinutes, 5, 60);
        var repeat = Number(L.t("Repetir alerta cada (min)", "Repeat alert every (min)"), s.RepeatMinutes, 5, 120);
        var delta = Number(L.t("Avisar si cambia más de (mg/dL)", "Notify if it changes more than (mg/dL)"), s.ChangeDelta, 5, 100);
        var changes = Check(L.t("Avisar cuando el valor cambie", "Notify when the value changes"), s.ChangeAlerts);
        var alerts = Check(L.t("Mostrar alertas", "Show alerts"), s.Alerts);
        var sound = Check(L.t("Alertas con sonido", "Alert sounds"), s.Sound);
        var widget = Check(L.t("Widget flotante siempre visible", "Always-on-top floating widget"), s.Widget);
        var demo = Check(L.t("Modo demostración (datos inventados)", "Demo mode (made-up data)"), s.Demo);

        var updates = Check(L.t("Buscar actualizaciones automáticamente", "Check for updates automatically"), s.CheckUpdates);

        var language = Row("Idioma / Language", new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList });
        language.Items.AddRange(["Auto", "Español", "English"]);
        language.SelectedIndex = s.Language == "es" ? 1 : s.Language == "en" ? 2 : 0;

        var ok = new Button { Text = L.t("Guardar", "Save"), AutoSize = true, DialogResult = DialogResult.OK };
        var cancel = new Button { Text = L.t("Cancelar", "Cancel"), AutoSize = true, DialogResult = DialogResult.Cancel };
        var buttons = new FlowLayoutPanel { AutoSize = true, FlowDirection = FlowDirection.RightToLeft, Anchor = AnchorStyles.Right };
        buttons.Controls.AddRange([cancel, ok]);
        table.Controls.Add(buttons);
        table.SetColumnSpan(buttons, 2);
        AcceptButton = ok;
        CancelButton = cancel;

        FormClosing += (_, e) =>
        {
            if (DialogResult != DialogResult.OK) return;
            if (urgent.Value >= low.Value || low.Value >= high.Value)
            {
                MessageBox.Show(this, L.t("Debe cumplirse: muy baja < baja < alta.", "Required: very low < low < high."), Text);
                e.Cancel = true;
                return;
            }
            s.Language = language.SelectedIndex switch { 1 => "es", 2 => "en", _ => "auto" };
            s.CheckUpdates = updates.Checked;
            (s.ChangeAlerts, s.ChangeDelta) = (changes.Checked, (int)delta.Value);
            s.Email = email.Text.Trim();
            if (password.Text.Length > 0) s.SetPassword(password.Text);
            s.Mmol = unit.SelectedIndex == 1;
            (s.UrgentLow, s.Low, s.High) = ((int)urgent.Value, (int)low.Value, (int)high.Value);
            (s.StaleMinutes, s.RepeatMinutes) = ((int)stale.Value, (int)repeat.Value);
            (s.Alerts, s.Sound, s.Widget, s.Demo) = (alerts.Checked, sound.Checked, widget.Checked, demo.Checked);
        };
    }
}
