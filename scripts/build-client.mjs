import { promises as fs } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const projectRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const clientRoot = path.join(projectRoot, "src", "client");
const sourcePath = path.join(clientRoot, "src", "App.vue");
const stylePath = path.join(clientRoot, "src", "styles.css");
const vueRuntime = path.join(projectRoot, "node_modules", "vue", "dist", "vue.global.prod.js");
const output = path.join(clientRoot, "dist");

const source = await fs.readFile(sourcePath, "utf8");
const scriptMatch = source.match(/<script setup>([\s\S]*?)<\/script>/);
const templateMatch = source.match(/<template>([\s\S]*?)<\/template>/);
if (!scriptMatch || !templateMatch) {
  throw new Error("App.vue 缺少 script setup 或 template 区块。");
}

const script = scriptMatch[1].replace(/^\s*import[^;]+;\s*/m, "");
const template = templateMatch[1];
const exposed = [
  "cities", "selectedCity", "movies", "loading", "refreshing", "errorMessage",
  "dataSource", "serverMessage", "updatedAt", "query", "searchInput",
  "detailOpen", "detailLoading", "detailError", "selectedMovie", "activeMovieId",
  "filteredMovies", "currentCityName", "todayLabel", "updatedLabel", "resultLabel",
  "requestJson", "loadCities", "loadMovies", "refreshMovies", "openDetail",
  "closeDetail", "focusSearch", "handleKeydown", "openDouban", "posterStyle",
  "scoreLabel", "fallbackText"
];

const appSource = [
  "const { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } = Vue;",
  `const __template = ${JSON.stringify(template)};`,
  "Vue.createApp({",
  "  setup() {",
  script.split("\n").map((line) => "    " + line).join("\n"),
  `    return { ${exposed.join(", ")} };`,
  "  },",
  "  template: __template",
  "}).mount(\"#app\");",
  ""
].join("\n\n");

await fs.rm(output, { recursive: true, force: true });
await fs.mkdir(path.join(output, "vendor"), { recursive: true });
await fs.mkdir(path.join(output, "assets"), { recursive: true });
await fs.copyFile(vueRuntime, path.join(output, "vendor", "vue.global.prod.js"));
await fs.copyFile(stylePath, path.join(output, "assets", "styles.css"));
await fs.copyFile(path.join(projectRoot, "src", "desktop", "resources", "app.ico"), path.join(output, "favicon.ico"));
await fs.writeFile(path.join(output, "app.js"), appSource, "utf8");
await fs.writeFile(
  path.join(output, "index.html"),
  `<!doctype html>
<html lang="zh-CN">
  <head>
    <meta charset="UTF-8" />
    <meta name="viewport" content="width=device-width, initial-scale=1.0" />
    <meta name="theme-color" content="#101114" />
    <meta name="description" content="按城市浏览豆瓣正在热映电影，查看评分、简介和演员信息。" />
    <title>豆瓣热映</title>
    <link rel="icon" href="/favicon.ico" />
    <link rel="stylesheet" href="/assets/styles.css" />
  </head>
  <body>
    <div id="app"></div>
    <script src="/vendor/vue.global.prod.js"></script>
    <script src="/app.js"></script>
  </body>
</html>
`,
  "utf8"
);

console.log(`前端静态资源已生成: ${output}`);
