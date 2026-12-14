using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Net;
using System.Net.Http;
using System.Net.Sockets;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace DoubanNowPlaying
{
    internal static class Program
    {
        [STAThread]
        private static void Main()
        {
            EmbeddedRuntime.Prepare();
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new MainForm());
        }
    }

    internal static class EmbeddedRuntime
    {
        private static readonly string[] ManagedResources =
        {
            "Microsoft.Web.WebView2.Core.dll",
            "Microsoft.Web.WebView2.WinForms.dll"
        };

        private static string runtimeDirectory = string.Empty;

        public static void Prepare()
        {
            runtimeDirectory = Environment.GetEnvironmentVariable("DOUBAN_DESKTOP_BIN_DIR");
            if (string.IsNullOrWhiteSpace(runtimeDirectory))
            {
                runtimeDirectory = Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                    "DoubanNowPlaying",
                    "bin-1.0.0"
                );
            }
            Directory.CreateDirectory(runtimeDirectory);

            foreach (string resourceName in ManagedResources)
            {
                ExtractResource(resourceName, Path.Combine(runtimeDirectory, resourceName));
            }
            ExtractResource("WebView2Loader.dll", Path.Combine(runtimeDirectory, "WebView2Loader.dll"));

            NativeMethods.SetDllDirectory(runtimeDirectory);
            string path = Environment.GetEnvironmentVariable("PATH") ?? string.Empty;
            Environment.SetEnvironmentVariable("PATH", runtimeDirectory + ";" + path);
            AppDomain.CurrentDomain.AssemblyResolve += ResolveAssembly;
        }

        private static void ExtractResource(string resourceName, string destination)
        {
            using (Stream resource = Assembly.GetExecutingAssembly().GetManifestResourceStream(resourceName))
            {
                if (resource == null)
                {
                    throw new InvalidOperationException("桌面运行库资源缺失: " + resourceName);
                }
                using (FileStream output = File.Create(destination))
                {
                    resource.CopyTo(output);
                }
            }
        }

        private static Assembly? ResolveAssembly(object? sender, ResolveEventArgs args)
        {
            string simpleName = new AssemblyName(args.Name).Name;
            using (Stream resource = Assembly.GetExecutingAssembly().GetManifestResourceStream(simpleName + ".dll"))
            {
                if (resource == null)
                {
                    return null;
                }
                using (MemoryStream buffer = new MemoryStream())
                {
                    resource.CopyTo(buffer);
                    return Assembly.Load(buffer.ToArray());
                }
            }
        }
    }

    internal static class NativeMethods
    {
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        public static extern bool SetDllDirectory(string pathName);
    }

    internal sealed class MainForm : Form
    {
        private readonly WebView2 webView = new WebView2();
        private readonly Label loadingLabel = new Label();
        private readonly Panel loadingPanel = new Panel();
        private Process? serverProcess;
        private int serverPort;

        public MainForm()
        {
            Text = "豆瓣热映";
            Width = 1240;
            Height = 820;
            MinimumSize = new Size(920, 640);
            StartPosition = FormStartPosition.CenterScreen;
            BackColor = Color.FromArgb(16, 17, 20);
            ForeColor = Color.FromArgb(232, 189, 95);

            webView.Dock = DockStyle.Fill;
            webView.DefaultBackgroundColor = Color.FromArgb(16, 17, 20);
            webView.Visible = false;
            Controls.Add(webView);

            loadingPanel.Dock = DockStyle.Fill;
            loadingPanel.BackColor = Color.FromArgb(16, 17, 20);
            Controls.Add(loadingPanel);
            loadingPanel.BringToFront();

            loadingLabel.AutoSize = false;
            loadingLabel.Dock = DockStyle.Fill;
            loadingLabel.TextAlign = ContentAlignment.MiddleCenter;
            loadingLabel.Font = new Font("Microsoft YaHei UI", 12, FontStyle.Regular);
            loadingLabel.ForeColor = Color.FromArgb(184, 169, 133);
            loadingLabel.Text = "正在启动电影服务…";
            loadingPanel.Controls.Add(loadingLabel);

            Shown += OnShown;
            FormClosing += OnFormClosing;
        }

        private async void OnShown(object? sender, EventArgs eventArgs)
        {
            try
            {
                string payload = await PayloadManager.PrepareAsync();
                serverPort = FindFreePort();
                StartServer(payload, serverPort);
                await WaitForServerAsync(serverPort);
                await InitializeWebViewAsync();

                webView.Visible = true;
                loadingPanel.Visible = false;
                webView.Focus();
            }
            catch (Exception error)
            {
                loadingLabel.Text = "启动失败";
                MessageBox.Show(
                    this,
                    "应用启动失败：\n\n" + error.Message + "\n\n请确认当前 Windows 可以运行 WebView2。",
                    "豆瓣热映",
                    MessageBoxButtons.OK,
                    MessageBoxIcon.Error
                );
                Close();
            }
        }

        private async Task InitializeWebViewAsync()
        {
            string userData = Environment.GetEnvironmentVariable("DOUBAN_WEBVIEW_DATA_DIR");
            if (string.IsNullOrWhiteSpace(userData))
            {
                userData = Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                    "DoubanNowPlaying",
                    "WebView2"
                );
            }
            Directory.CreateDirectory(userData);

            CoreWebView2Environment environment =
                await CoreWebView2Environment.CreateAsync(null, userData);
            await webView.EnsureCoreWebView2Async(environment);
            CoreWebView2 core = webView.CoreWebView2;
            core.Settings.AreDefaultContextMenusEnabled = true;
            core.Settings.AreDevToolsEnabled = false;
            core.Settings.IsStatusBarEnabled = false;
            core.Settings.AreBrowserAcceleratorKeysEnabled = true;
            core.NewWindowRequested += delegate (object? sender, CoreWebView2NewWindowRequestedEventArgs args)
            {
                args.Handled = true;
                OpenExternal(args.Uri);
            };
            core.NavigationStarting += delegate (object? sender, CoreWebView2NavigationStartingEventArgs args)
            {
                Uri parsed;
                if (!Uri.TryCreate(args.Uri, UriKind.Absolute, out parsed))
                {
                    return;
                }
                string localPrefix = "http://127.0.0.1:" + serverPort + "/";
                if (!args.Uri.StartsWith(localPrefix, StringComparison.OrdinalIgnoreCase))
                {
                    args.Cancel = true;
                    OpenExternal(args.Uri);
                }
            };
            core.Navigate("http://127.0.0.1:" + serverPort + "/");
        }

        private void StartServer(string payloadDirectory, int port)
        {
            string runtimeJava = Path.Combine(payloadDirectory, "runtime", "bin", "javaw.exe");
            string serverJar = Path.Combine(payloadDirectory, "server", "douban-server.jar");
            string libraryPattern = Path.Combine(payloadDirectory, "server", "lib", "*");

            if (!File.Exists(runtimeJava) || !File.Exists(serverJar))
            {
                throw new FileNotFoundException("应用运行文件不完整，请重新下载。");
            }

            ProcessStartInfo startInfo = new ProcessStartInfo
            {
                FileName = runtimeJava,
                WorkingDirectory = Path.GetDirectoryName(serverJar)!,
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                Arguments = "-Dfile.encoding=UTF-8 -Duser.language=zh -cp "
                    + Quote(serverJar + ";" + libraryPattern)
                    + " com.mengxu.douban.Main"
            };
            startInfo.EnvironmentVariables["DOUBAN_TOOL_PORT"] = port.ToString();

            serverProcess = Process.Start(startInfo);
            if (serverProcess == null)
            {
                throw new InvalidOperationException("Java 服务进程无法启动。");
            }
            serverProcess.OutputDataReceived += delegate (object? sender, DataReceivedEventArgs args)
            {
                if (!string.IsNullOrWhiteSpace(args.Data))
                {
                    Debug.WriteLine("[java] " + args.Data);
                }
            };
            serverProcess.ErrorDataReceived += delegate (object? sender, DataReceivedEventArgs args)
            {
                if (!string.IsNullOrWhiteSpace(args.Data))
                {
                    Debug.WriteLine("[java:error] " + args.Data);
                }
            };
            serverProcess.BeginOutputReadLine();
            serverProcess.BeginErrorReadLine();
        }

        private static async Task WaitForServerAsync(int port)
        {
            using (HttpClient client = new HttpClient())
            {
                client.Timeout = TimeSpan.FromMilliseconds(900);
                string healthUrl = "http://127.0.0.1:" + port + "/api/health";
                for (int attempt = 0; attempt < 80; attempt++)
                {
                    try
                    {
                        using (HttpResponseMessage response = await client.GetAsync(healthUrl))
                        {
                            if (response.IsSuccessStatusCode)
                            {
                                return;
                            }
                        }
                    }
                    catch (HttpRequestException)
                    {
                        // Java is still starting.
                    }
                    catch (TaskCanceledException)
                    {
                        // Health probe timeout; retry until the startup budget is exhausted.
                    }

                    await Task.Delay(250);
                }
            }
            throw new TimeoutException("等待本地电影服务启动超时。");
        }

        private void OnFormClosing(object? sender, FormClosingEventArgs args)
        {
            try
            {
                if (serverProcess != null && !serverProcess.HasExited)
                {
                    serverProcess.Kill();
                    serverProcess.WaitForExit(1500);
                }
            }
            catch
            {
                // Shutdown should never block the window from closing.
            }
            finally
            {
                if (serverProcess != null)
                {
                    serverProcess.Dispose();
                    serverProcess = null;
                }
            }
        }

        private static int FindFreePort()
        {
            TcpListener? listener = null;
            try
            {
                listener = new TcpListener(IPAddress.Loopback, 17861);
                listener.Start();
            }
            catch (SocketException)
            {
                listener = null;
            }

            if (listener != null)
            {
                listener.Stop();
                return 17861;
            }

            listener = new TcpListener(IPAddress.Loopback, 0);
            listener.Start();
            try
            {
                return ((IPEndPoint)listener.LocalEndpoint).Port;
            }
            finally
            {
                listener.Stop();
            }
        }

        private static void OpenExternal(string url)
        {
            Uri uri;
            if (!Uri.TryCreate(url, UriKind.Absolute, out uri))
            {
                return;
            }
            if (uri.Scheme != "http" && uri.Scheme != "https")
            {
                return;
            }
            Process.Start(new ProcessStartInfo
            {
                FileName = uri.AbsoluteUri,
                UseShellExecute = true
            });
        }

        private static string Quote(string value)
        {
            return "\"" + value.Replace("\"", "\\\"") + "\"";
        }
    }

    internal static class PayloadManager
    {
        private const string ResourceName = "DoubanNowPlaying.payload.zip";

        public static async Task<string> PrepareAsync()
        {
            string developmentRoot = Environment.GetEnvironmentVariable("DOUBAN_DESKTOP_DEV_ROOT");
            if (!string.IsNullOrWhiteSpace(developmentRoot))
            {
                string buildDirectory = Path.Combine(developmentRoot, "build");
                if (Directory.Exists(buildDirectory))
                {
                    return buildDirectory;
                }
            }

            string targetRoot = Environment.GetEnvironmentVariable("DOUBAN_PAYLOAD_DIR");
            if (string.IsNullOrWhiteSpace(targetRoot))
            {
                targetRoot = Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                    "DoubanNowPlaying",
                    "payload-" + ProgramVersion()
                );
            }
            string readyMarker = Path.Combine(targetRoot, ".ready");
            if (File.Exists(readyMarker))
            {
                return targetRoot;
            }

            await Task.Run(delegate
            {
                Directory.CreateDirectory(targetRoot);
                using (Stream resource = Assembly.GetExecutingAssembly().GetManifestResourceStream(ResourceName))
                {
                    if (resource == null)
                    {
                        throw new InvalidOperationException("安装包资源缺失。");
                    }
                    using (ZipArchive archive = new ZipArchive(resource, ZipArchiveMode.Read, false))
                    {
                        foreach (ZipArchiveEntry entry in archive.Entries)
                        {
                            string relativePath = entry.FullName.Replace('/', Path.DirectorySeparatorChar);
                            string destination = Path.GetFullPath(Path.Combine(targetRoot, relativePath));
                            string safeRoot = Path.GetFullPath(targetRoot) + Path.DirectorySeparatorChar;
                            if (!destination.StartsWith(safeRoot, StringComparison.OrdinalIgnoreCase))
                            {
                                throw new InvalidDataException("安装资源包含非法路径。");
                            }

                            if (string.IsNullOrEmpty(entry.Name))
                            {
                                Directory.CreateDirectory(destination);
                                continue;
                            }

                            Directory.CreateDirectory(Path.GetDirectoryName(destination)!);
                            entry.ExtractToFile(destination, true);
                        }
                    }
                }
                File.WriteAllText(readyMarker, DateTime.UtcNow.ToString("O"), Encoding.UTF8);
            });

            return targetRoot;
        }

        private static string ProgramVersion()
        {
            Version version = Assembly.GetExecutingAssembly().GetName().Version;
            return version == null ? "1.0.0" : version.ToString(3);
        }
    }
}
