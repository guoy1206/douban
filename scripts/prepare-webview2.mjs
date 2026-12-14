import { execFileSync } from "node:child_process";
import { promises as fs } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const cacheRoot = path.join(root, "work", "webview2");
const packageFile = path.join(root, "work", "webview2.nupkg");
const expected = path.join(cacheRoot, "lib", "net462", "Microsoft.Web.WebView2.WinForms.dll");

try {
  await fs.access(expected);
  console.log("WebView2 SDK 已存在。");
  process.exit(0);
} catch {
  // Download the SDK below.
}

const packageUrl =
  "https://api.nuget.org/v3-flatcontainer/microsoft.web.webview2/1.0.2903.40/microsoft.web.webview2.1.0.2903.40.nupkg";
console.log("正在下载 WebView2 SDK…");
const response = await fetch(packageUrl);
if (!response.ok) {
  throw new Error("WebView2 SDK 下载失败: HTTP " + response.status);
}
await fs.mkdir(path.join(root, "work"), { recursive: true });
await fs.writeFile(packageFile, Buffer.from(await response.arrayBuffer()));
await fs.rm(cacheRoot, { recursive: true, force: true });
await fs.mkdir(cacheRoot, { recursive: true });
execFileSync("C:\\Windows\\System32\\tar.exe", [
  "-xf", packageFile, "-C", cacheRoot
], { stdio: "inherit" });
console.log("WebView2 SDK 已准备完成。");
