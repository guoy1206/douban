import { execFileSync } from "node:child_process";
import { promises as fs } from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const serverRoot = path.join(root, "src", "server");
const clientDist = path.join(root, "src", "client", "dist");
const dependencyDir = path.join(root, "work", "dependencies");
const buildRoot = path.join(root, "build", "server");
const classesDir = path.join(serverRoot, "target", "classes");

const candidates = [
  process.env.DOUBAN_JAVA_HOME,
  "D:\\Hbuilder X\\plugins\\amazon-corretto",
  "C:\\Program Files\\Android\\Android Studio\\jbr",
  "D:\\java\\IntelliJ IDEA 2026.3.1\\jbr",
  process.env.JAVA_HOME
].filter(Boolean);
let javaHome = null;
for (const candidate of candidates) {
  const javac = await fs.stat(path.join(candidate, "bin", "javac.exe")).catch(() => null);
  const jar = await fs.stat(path.join(candidate, "bin", "jar.exe")).catch(() => null);
  if (javac && jar) { javaHome = candidate; break; }
}
if (!javaHome) throw new Error("未找到同时包含 javac 和 jar 的 JDK 17+。");

await fs.mkdir(dependencyDir, { recursive: true });
const cachedJsoup = path.join(dependencyDir, "jsoup.jar");
let jsoup = cachedJsoup;
if (!(await fs.stat(jsoup).catch(() => null))) {
  const repository = path.join(os.homedir(), ".m2", "repository", "org", "jsoup", "jsoup");
  let versions = [];
  try { versions = await fs.readdir(repository); } catch { versions = []; }
  let found = null;
  for (const version of versions.sort().reverse()) {
    const candidate = path.join(repository, version, "jsoup-" + version + ".jar");
    if (await fs.stat(candidate).catch(() => null)) { found = candidate; break; }
  }
  if (!found) throw new Error("缺少 Jsoup。请先运行 mvn -f src/server/pom.xml dependency:copy-dependencies -DoutputDirectory=work/dependencies");
  await fs.copyFile(found, cachedJsoup);
}
if (!(await fs.stat(path.join(clientDist, "index.html")).catch(() => null))) {
  throw new Error("前端尚未构建，请先运行 node scripts/build-client.mjs。");
}

await fs.rm(classesDir, { recursive: true, force: true });
await fs.rm(buildRoot, { recursive: true, force: true });
await fs.mkdir(classesDir, { recursive: true });
await fs.mkdir(path.join(buildRoot, "lib"), { recursive: true });
await fs.cp(clientDist, path.join(classesDir, "static"), { recursive: true });

async function javaFiles(directory) {
  const result = [];
  for (const entry of await fs.readdir(directory, { withFileTypes: true })) {
    const fullPath = path.join(directory, entry.name);
    if (entry.isDirectory()) result.push(...await javaFiles(fullPath));
    else if (entry.name.endsWith(".java")) result.push(fullPath);
  }
  return result;
}

const sources = await javaFiles(path.join(serverRoot, "src", "main", "java"));
execFileSync(path.join(javaHome, "bin", "javac.exe"), [
  "--release", "17", "-encoding", "UTF-8", "-cp", jsoup, "-d", classesDir, ...sources
], { cwd: root, stdio: "inherit" });
const serverJar = path.join(buildRoot, "douban-server.jar");
execFileSync(path.join(javaHome, "bin", "jar.exe"), [
  "--create", "--file", serverJar, "--main-class", "com.mengxu.douban.Main",
  "-C", classesDir, "."
], { cwd: root, stdio: "inherit" });
await fs.copyFile(jsoup, path.join(buildRoot, "lib", "jsoup.jar"));
console.log("后端构建完成: " + serverJar);
