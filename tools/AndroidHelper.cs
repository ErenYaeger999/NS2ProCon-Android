using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Net;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

[assembly: AssemblyTitle("NS2ProCon 安卓手柄助手")]
[assembly: AssemblyVersion("0.4.0.0")]

internal sealed class AndroidHelper : Form
{
    private const string Manager = "moe.shizuku.privileged.api";
    private const string PackageHash = "6E273AB0E991C4E79BC8B1BBB9B9DD739CCAC1A8712A541A214078886B7B790F";
    private const string ToolsHash = "89D108360A3BF2924D3BEA837239EDACCC22FD6FF5BEFD3787C4348A9FE4F09D";
    private const string ToolsUrl = "https://dl.google.com/android/repository/platform-tools_r37.0.3-win.zip";
    private static readonly string Folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"NS2ProCon","AndroidHelper");
    private static readonly string[] Names = { "adb.exe","AdbWinApi.dll","AdbWinUsbApi.dll" };
    private static readonly string[] Checksums = {
        "BAE5CE98846B19CAA74A34900850CAA8B21D01976932B2AD83BAEB5DE5651AEE",
        "ED20ABFB8B423029A2278D3947C1A1235774AFD1B0E0E08405591E6F1D237A49",
        "AC658211AC7991CE581F4F2EFFF86358ABDCA8EB1BC0F38D7686CBF4215F7C1F"
    };
    private string adb;
    private string target = "-d ";
    private readonly Label info = new Label();
    private readonly Button go = new Button();
    private readonly LinkLabel terms = new LinkLabel();
    private readonly bool checkOnly;

    [STAThread]
    static int Main(string[] args) {
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        if (args.Length == 1 && args[0] == "--check") {
            try {
                using (var app = new AndroidHelper(true)) app.Run();
                return 0;
            } catch { return 1; }
        }
        Application.Run(new AndroidHelper(false));
        return 0;
    }

    public AndroidHelper(bool check) {
        checkOnly = check;
        Text = "NS2ProCon  ·  安卓手柄助手";
        Font = new Font("Microsoft YaHei UI",10F);
        AutoScaleDimensions = new SizeF(96,96);
        AutoScaleMode = AutoScaleMode.Dpi;
        ClientSize = new Size(520,310);
        FormBorderStyle = FormBorderStyle.FixedDialog;
        BackColor = Color.White;
        MaximizeBox = false;
        StartPosition = FormStartPosition.CenterScreen;
        Controls.Add(new Label { Text="让安卓游戏识别手柄",Font=new Font(Font.FontFamily,16F,FontStyle.Bold),
            Location=new Point(28,22), Size=new Size(468,43) });
        info.SetBounds(30,76,460,106);
        info.Text = "用 USB 数据线连接一台手机或平板，打开开发者选项里的 USB 调试，并在设备上允许这台电脑。助手会检查、安装并启动 RikkaApps 的官方 Shizuku。";
        Controls.Add(info);
        terms.SetBounds(30,182,464,37);
        terms.Text = "如需下载 Google 平台工具，请先阅读 SDK 许可协议";
        terms.LinkClicked += delegate { Process.Start("https://developer.android.com/studio/terms"); };
        Controls.Add(terms);
        go.SetBounds(30,232,460,48);
        go.FlatStyle = FlatStyle.Flat;
        go.FlatAppearance.BorderSize = 0;
        go.BackColor = Color.FromArgb(217,0,20);
        go.ForeColor = Color.White;
        go.Text = "一键准备 Shizuku";
        go.Click += async delegate {
            go.Enabled = false;
            try {
                await Task.Run((Action)Run);
                info.Text = "已准备好。回到安卓连接器，连接手柄。出现授权提示时允许 NS2ProCon 使用 Shizuku，即可启用游戏手柄。现在可以拔掉 USB 线。";
                go.Text = "重新检查";
            } catch (Exception e) {
                info.Text = e.Message;
                go.Text = "重试";
            } finally { go.Enabled = true; }
        };
        Controls.Add(go);
    }

    private static string Hash(string path) {
        using (var f = File.OpenRead(path))
        using (var hash = SHA256.Create())
            return BitConverter.ToString(hash.ComputeHash(f)).Replace("-","");
    }

    private void Status(string text) {
        if (!checkOnly) Invoke(new Action(delegate { info.Text = text; }));
    }

    private static string VerifiedTools(string dir) {
        for (int i=0; i<Names.Length; i++) {
            var path = Path.Combine(dir,Names[i]);
            if (!File.Exists(path) || Hash(path) != Checksums[i]) return null;
        }
        return Path.Combine(dir,"adb.exe");
    }

    private string FindTools() {
        var local = Path.Combine(Folder,"platform-tools");
        var found = VerifiedTools(local);
        if (found != null) return found;
        foreach (var name in new[] { "ANDROID_HOME", "ANDROID_SDK_ROOT" }) {
            string sdk = Environment.GetEnvironmentVariable(name);
            if (!String.IsNullOrEmpty(sdk) && Path.IsPathRooted(sdk)) {
                var exe = Path.Combine(sdk,"platform-tools","adb.exe");
                if (File.Exists(exe)) return exe;
            }
        }
        var studio = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Android","Sdk","platform-tools","adb.exe");
        if (File.Exists(studio)) return studio;
        if (checkOnly || !(bool)Invoke(new Func<bool>(delegate {
            return MessageBox.Show(this,"未找到 Android SDK。是否已阅读并同意 Google SDK 许可协议，允许从 Google 下载平台工具？",
                Text,MessageBoxButtons.YesNo,MessageBoxIcon.Question,MessageBoxDefaultButton.Button2) == DialogResult.Yes;
        }))) throw new Exception("未下载工具。可以先阅读下方协议，或安装 Android SDK 平台工具。");
        Status("正在从 Google 下载并校验平台工具…");
        Directory.CreateDirectory(local);
        var bundle = Path.Combine(Folder,Guid.NewGuid().ToString("N")+".zip");
        try {
            ServicePointManager.SecurityProtocol = SecurityProtocolType.Tls12;
            using (var client = new WebClient()) client.DownloadFile(ToolsUrl,bundle);
            if (Hash(bundle) != ToolsHash) throw new Exception("下载文件校验失败，已停止。");
            using (var archive = ZipFile.OpenRead(bundle)) {
                foreach (var file in Names) archive.GetEntry("platform-tools/"+file).ExtractToFile(Path.Combine(local,file),true);
                archive.GetEntry("platform-tools/NOTICE.txt").ExtractToFile(Path.Combine(local,"NOTICE.txt"),true);
            }
        } finally { File.Delete(bundle); }
        found = VerifiedTools(local);
        if (found == null) throw new Exception("工具校验失败。请检查网络后重试。");
        return found;
    }

    private string Adb(string args, bool acceptFailure = false) {
        var start = new ProcessStartInfo(adb,target+args) {
            UseShellExecute=false,CreateNoWindow=true,RedirectStandardOutput=true,RedirectStandardError=true,
            WorkingDirectory=Path.GetDirectoryName(adb)
        };
        using (var proc = Process.Start(start)) {
            var output = proc.StandardOutput.ReadToEndAsync();
            var errors = proc.StandardError.ReadToEndAsync();
            if (!proc.WaitForExit(45000)) {
                proc.Kill();
                throw new Exception("等待超时。请检查设备上的 USB 调试或安装确认弹窗。");
            }
            if (proc.ExitCode != 0 && !acceptFailure) {
                if (errors.Result.Contains("unauthorized")) throw new Exception("请解锁安卓设备，在 USB 调试弹窗中点「允许」后重试。");
                throw new Exception("无法完成设备操作。请只连接一台设备，检查 USB 调试授权和系统安装确认。");
            }
            return output.Result.Trim();
        }
    }

    private string PackagePath() {
        string list = Adb("shell pm path "+Manager,true);
        if (list.Length == 0) return null;
        var match = Regex.Match(list,@"^package:(/data/app/(?:~~[a-zA-Z0-9_=-]+/)?moe\.shizuku\.privileged\.api-[a-zA-Z0-9_=-]+)/base\.apk(?:\r?\n|$)");
        if (!match.Success) throw new Exception("无法确认 Shizuku 安装路径，已保留原应用。");
        return match.Groups[1].Value;
    }

    private bool Running() {
        return Regex.IsMatch(Adb("shell pidof shizuku_server",true),@"^\d+( \d+)*$");
    }

    private string Starter(string root) {
        string bin = Adb("shell ls "+root+"/lib/*/libshizuku.so");
        if (!Regex.IsMatch(bin,"^"+Regex.Escape(root)+@"/lib/(arm|arm64|x86|x86_64)/libshizuku\.so$"))
            throw new Exception("找不到官方 Shizuku 启动文件，未执行其他命令。");
        return bin;
    }

    private void Run() {
        Status("正在检查电脑和 USB 调试授权…");
        adb = FindTools();
        string serial = Adb("get-serialno");
        if (!Regex.IsMatch(serial,@"^[A-Za-z0-9_.-]{2,100}$") || serial == "unknown") throw new Exception("请只连接一台已授权 USB 调试的安卓设备。");
        target = "-s "+serial+" ";
        string root = PackagePath();
        if (root == null) {
            if (checkOnly) throw new Exception("未安装");
            Status("正在安装官方 Shizuku。如设备询问是否安装，请确认应用名称。");
            Directory.CreateDirectory(Folder);
            var apk = Path.Combine(Folder,Guid.NewGuid().ToString("N")+".apk");
            try {
                using (var source = Assembly.GetExecutingAssembly().GetManifestResourceStream("shizuku.apk"))
                using (var local = new FileStream(apk,FileMode.CreateNew,FileAccess.Write)) source.CopyTo(local);
                if (Hash(apk) != PackageHash) throw new Exception("内置安装包校验失败，已停止。");
                if (!Adb("install \""+apk+"\"").Contains("Success")) throw new Exception("未完成安装。请在安卓设备上确认安装并重试。");
            } finally { File.Delete(apk); }
            root = PackagePath();
            if (root == null) throw new Exception("安装后无法检测到 Shizuku。");
        }
        bool running = Running();
        if (!running || checkOnly) {
            Status("正在核对设备上的 Shizuku 安装包…");
            if (!Adb("shell sha256sum "+root+"/base.apk").StartsWith(PackageHash+" ",StringComparison.OrdinalIgnoreCase))
                throw new Exception("已安装的 Shizuku 与助手支持的版本不同。已保留现有版本，请用原应用启动。");
        }
        if (checkOnly) {
            using (var source = Assembly.GetExecutingAssembly().GetManifestResourceStream("shizuku.apk"))
            using (var sha = SHA256.Create()) {
                if (source == null || BitConverter.ToString(sha.ComputeHash(source)).Replace("-","") != PackageHash)
                    throw new Exception("内置安装包校验失败。");
            }
            Starter(root);
            if (!running) throw new Exception("未启动");
            return;
        }

        Status("正在检查并启动 Shizuku 服务…");
        Adb("shell am start -n "+Manager+"/moe.shizuku.manager.MainActivity");
        if (!running && !Running()) {
            Adb("shell "+Starter(root));
        }
        for (int i=0; i<12 && !Running(); i++) Thread.Sleep(500);
        if (!Running()) throw new Exception("未确认服务已启动。请检查安卓设备上的 Shizuku 服务提示。");
        Thread.Sleep(650);
        if (Adb("shell pm path io.github.ns2pro.android",true).StartsWith("package:"))
            Adb("shell am start --activity-clear-top -n io.github.ns2pro.android/.MainActivity");
    }
}
