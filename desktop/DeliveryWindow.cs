using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Text;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

internal sealed class DeliveryWindow : Form
{
    private readonly string project;
    private readonly string database;
    private readonly WebView2 view = new WebView2 { Dock = DockStyle.Fill };
    private readonly StringBuilder serverErrors = new StringBuilder();
    private Process server;

    private DeliveryWindow(string project, string database)
    {
        this.project = project;
        this.database = database;
        Text = "校园点餐配送管理系统";
        ClientSize = new Size(520, 840);
        MinimumSize = new Size(420, 560);
        StartPosition = FormStartPosition.CenterScreen;
        Controls.Add(view);
        Shown += OpenApplication;
    }

    [STAThread]
    private static void Main(string[] arguments)
    {
        string project = Path.GetFullPath(Path.Combine(AppDomain.CurrentDomain.BaseDirectory, @"..\.."));
        string database = arguments.Length > 0 ? arguments[0] : Path.Combine(project, @"data\campus.db");
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        using (var window = new DeliveryWindow(project, Path.GetFullPath(database)))
        {
            try
            {
                Application.Run(window);
            }
            finally
            {
                window.StopServer();
            }
        }
    }

    private async void OpenApplication(object sender, EventArgs args)
    {
        try
        {
            var profile = Path.Combine(project, "out", "webview2");
            var browser = await CoreWebView2Environment.CreateAsync(userDataFolder: profile);
            if (IsDisposed) return;
            await view.EnsureCoreWebView2Async(browser);
            if (IsDisposed) return;
            Uri address = await StartServer();
            if (!IsDisposed) view.Source = address;
        }
        catch (Exception error)
        {
            if (IsDisposed) return;
            MessageBox.Show(this, error.Message, Text, MessageBoxButtons.OK, MessageBoxIcon.Error);
            Close();
        }
    }

    private async Task<Uri> StartServer()
    {
        string jar = Path.Combine(project, "out", "campus-delivery.jar");
        var start = new ProcessStartInfo("java", "-jar \"" + jar + "\" 0 \"" + database + "\" --desktop")
        {
            WorkingDirectory = project,
            UseShellExecute = false,
            CreateNoWindow = true,
            RedirectStandardInput = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true
        };
        server = Process.Start(start);
        server.ErrorDataReceived += (_, value) =>
        {
            lock (serverErrors) serverErrors.AppendLine(value.Data);
        };
        server.BeginErrorReadLine();

        const string prefix = "Campus Delivery: ";
        var nextLine = server.StandardOutput.ReadLineAsync();
        while (await Task.WhenAny(nextLine, Task.Delay(TimeSpan.FromSeconds(15))) == nextLine)
        {
            string line = await nextLine;
            if (line == null)
            {
                server.WaitForExit();
                lock (serverErrors)
                {
                    throw new InvalidOperationException("Java 服务启动失败。\n" + serverErrors);
                }
            }
            if (line.StartsWith(prefix, StringComparison.Ordinal))
            {
                return new Uri(line.Substring(prefix.Length));
            }
            nextLine = server.StandardOutput.ReadLineAsync();
        }
        throw new TimeoutException("等待 Java 服务启动超时。");
    }

    private void StopServer()
    {
        if (server == null) return;
        using (server)
        {
            if (server.HasExited) return;
            server.StandardInput.Close();
            if (!server.WaitForExit(3000))
            {
                server.Kill();
                server.WaitForExit(3000);
            }
        }
    }
}
