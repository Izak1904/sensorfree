namespace SensorFree;

/// <summary>Aviso legal que hay que aceptar antes del primer uso.</summary>
sealed class TermsForm : Form
{
    public TermsForm()
    {
        Text = L.t("SensorFree - Aviso legal", "SensorFree - Legal notice");
        Font = new Font("Segoe UI", 10f);
        AutoScaleDimensions = new SizeF(96, 96);
        AutoScaleMode = AutoScaleMode.Dpi;
        ClientSize = new Size(560, 480);
        StartPosition = FormStartPosition.CenterScreen;
        MinimizeBox = MaximizeBox = false;
        TopMost = true;

        var text = new TextBox
        {
            Multiline = true,
            ReadOnly = true,
            ScrollBars = ScrollBars.Vertical,
            Dock = DockStyle.Fill,
            TabStop = false,
            Text = L.Legal.Replace("\n", Environment.NewLine),
        };
        var accept = new Button { Text = L.t("Acepto", "I accept"), AutoSize = true, DialogResult = DialogResult.OK };
        var reject = new Button { Text = L.t("No acepto", "I do not accept"), AutoSize = true, DialogResult = DialogResult.Cancel };
        var buttons = new FlowLayoutPanel { Dock = DockStyle.Bottom, AutoSize = true, FlowDirection = FlowDirection.RightToLeft, Padding = new Padding(8) };
        buttons.Controls.AddRange([reject, accept]);
        Controls.Add(text);
        Controls.Add(buttons);
        CancelButton = reject;
    }
}
