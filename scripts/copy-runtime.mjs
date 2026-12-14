import { promises as fs } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const candidates = [
  process.env.DOUBAN_JAVA_RUNTIME,
  "C:\\Program Files\\Android\\Android Studio\\jbr",
  "D:\\Hbuilder X\\plugins\\amazon-corretto",
  "D:\\java\\IntelliJ IDEA 2026.3.1\\jbr",
  process.env.JAVA_HOME
].filter(Boolean);
let source = null;
for (const candidate of candidates) {
  if (await fs.stat(path.join(candidate, "bin", "java.exe")).catch(() => null)) {
    source = candidate;
    break;
  }
}
if (!source) throw new Error("未找到可分发的 Java 运行时。");
const destination = path.join(root, "build", "runtime");
await fs.rm(destination, { recursive: true, force: true });
await fs.cp(source, destination, { recursive: true });
console.log("Java 运行时已复制: " + source + " -> " + destination);
