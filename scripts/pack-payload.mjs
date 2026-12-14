import { execFileSync } from "node:child_process";
import { promises as fs } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const build = path.join(root, "build");
const staging = path.join(build, ".payload-staging");
const target = path.join(root, "src", "desktop", "resources", "payload.zip");

for (const required of [
  path.join(build, "server", "douban-server.jar"),
  path.join(build, "server", "lib", "jsoup.jar"),
  path.join(build, "runtime", "bin", "java.exe")
]) {
  if (!(await fs.stat(required).catch(() => null))) {
    throw new Error("打包所需文件不存在: " + required);
  }
}

await fs.rm(staging, { recursive: true, force: true });
await fs.mkdir(staging, { recursive: true });
await fs.cp(path.join(build, "server"), path.join(staging, "server"), { recursive: true });
await fs.cp(path.join(build, "runtime"), path.join(staging, "runtime"), { recursive: true });
await fs.rm(target, { force: true });
execFileSync("C:\\Windows\\System32\\tar.exe", [
  "-a", "-c", "-f", target, "-C", staging, "."
], { cwd: root, stdio: "inherit" });
const sizeMb = (await fs.stat(target)).size / 1024 / 1024;
console.log("桌面端资源包已生成: " + target + " (" + sizeMb.toFixed(1) + " MB)");
