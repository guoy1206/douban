import { execFileSync } from "node:child_process";
import { promises as fs } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const release = path.join(root, "release");
const framework = "C:\\Windows\\Microsoft.NET\\Framework64\\v4.0.30319";
const webviewRoot = path.join(root, "work", "webview2");
const coreDll = path.join(webviewRoot, "lib", "net462", "Microsoft.Web.WebView2.Core.dll");
const formsDll = path.join(webviewRoot, "lib", "net462", "Microsoft.Web.WebView2.WinForms.dll");
const loaderDll = path.join(webviewRoot, "runtimes", "win-x64", "native", "WebView2Loader.dll");
const payload = path.join(root, "src", "desktop", "resources", "payload.zip");
const icon = path.join(root, "src", "desktop", "resources", "app.ico");

try {
  await fs.access(formsDll);
} catch {
  execFileSync(process.execPath, [path.join(root, "scripts", "prepare-webview2.mjs")], {
    cwd: root,
    stdio: "inherit"
  });
}

const sdkRoot = "C:\\Program Files\\dotnet\\sdk";
const sdkVersions = (await fs.readdir(sdkRoot, { withFileTypes: true }))
  .filter((entry) => entry.isDirectory())
  .map((entry) => entry.name)
  .sort((left, right) => right.localeCompare(left, undefined, { numeric: true }));
const csc = path.join(sdkRoot, sdkVersions[0], "Roslyn", "bincore", "csc.exe");
if (!(await fs.stat(csc).catch(() => null))) {
  throw new Error("未找到 Roslyn 编译器，请安装 .NET SDK 8 或更高版本。");
}

await fs.rm(release, { recursive: true, force: true });
await fs.mkdir(release, { recursive: true });

const frameworkAssemblies = [
  "mscorlib.dll", "System.dll", "System.Core.dll", "System.Drawing.dll",
  "System.Windows.Forms.dll", "System.Net.Http.dll", "System.IO.Compression.dll",
  "System.IO.Compression.FileSystem.dll"
];
const references = [
  ...frameworkAssemblies.map((name) => "/reference:" + path.join(framework, name)),
  "/reference:" + coreDll,
  "/reference:" + formsDll
];
const outputExe = path.join(release, "豆瓣热映.exe");
const args = [
  "/nologo", "/target:winexe", "/platform:x64", "/langversion:latest",
  "/nullable:enable", "/optimize+", "/nostdlib+",
  "/out:" + outputExe,
  "/win32manifest:" + path.join(root, "src", "desktop", "app.manifest"),
  "/win32icon:" + icon,
  "/resource:" + payload + ",DoubanNowPlaying.payload.zip",
  "/resource:" + coreDll + ",Microsoft.Web.WebView2.Core.dll",
  "/resource:" + formsDll + ",Microsoft.Web.WebView2.WinForms.dll",
  "/resource:" + loaderDll + ",WebView2Loader.dll",
  "/debug-", ...references,
  path.join(root, "src", "desktop-framework", "Program.cs")
];

execFileSync(csc, args, { cwd: root, stdio: "inherit" });
const sizeMb = (await fs.stat(outputExe)).size / 1024 / 1024;
console.log("Windows 应用已生成: " + outputExe + " (" + sizeMb.toFixed(1) + " MB)");
