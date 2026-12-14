<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from "vue";

const defaultCities = [
  { code: "beijing", name: "北京" },
  { code: "shanghai", name: "上海" },
  { code: "guangzhou", name: "广州" },
  { code: "shenzhen", name: "深圳" },
  { code: "chengdu", name: "成都" },
  { code: "hangzhou", name: "杭州" },
  { code: "wuhan", name: "武汉" },
  { code: "nanjing", name: "南京" },
  { code: "xian", name: "西安" },
  { code: "chongqing", name: "重庆" }
];

const cities = ref(defaultCities);
const selectedCity = ref(localStorage.getItem("douban-city") || "beijing");
const movies = ref([]);
const loading = ref(true);
const refreshing = ref(false);
const errorMessage = ref("");
const dataSource = ref("live");
const serverMessage = ref("");
const updatedAt = ref("");
const query = ref("");
const searchInput = ref(null);
const detailOpen = ref(false);
const detailLoading = ref(false);
const detailError = ref("");
const selectedMovie = ref(null);
const activeMovieId = ref("");

const filteredMovies = computed(() => {
  const keyword = query.value.trim().toLocaleLowerCase("zh-CN");
  if (!keyword) return movies.value;

  return movies.value.filter((movie) =>
    [movie.title, movie.director, movie.actors, movie.genres, movie.region]
      .filter(Boolean)
      .join(" ")
      .toLocaleLowerCase("zh-CN")
      .includes(keyword)
  );
});

const currentCityName = computed(
  () => cities.value.find((city) => city.code === selectedCity.value)?.name || "当前城市"
);

const todayLabel = computed(() =>
  new Intl.DateTimeFormat("zh-CN", {
    month: "long",
    day: "numeric",
    weekday: "long"
  }).format(new Date())
);

const updatedLabel = computed(() => {
  if (!updatedAt.value) return "等待数据";
  const time = new Date(updatedAt.value);
  if (Number.isNaN(time.getTime())) return "刚刚更新";
  return new Intl.DateTimeFormat("zh-CN", {
    hour: "2-digit",
    minute: "2-digit"
  }).format(time);
});

const resultLabel = computed(() => {
  if (query.value.trim()) {
    return `找到 ${filteredMovies.value.length} 部相关影片`;
  }
  return `${currentCityName.value} · ${filteredMovies.value.length} 部正在热映`;
});

async function requestJson(url, options = {}) {
  const response = await fetch(url, {
    headers: { Accept: "application/json" },
    ...options,
    signal: AbortSignal.timeout(15000)
  });

  if (!response.ok) {
    const payload = await response.json().catch(() => null);
    throw new Error(payload?.message || `请求失败 (${response.status})`);
  }

  return response.json();
}

async function loadCities() {
  try {
    const payload = await requestJson("/api/cities");
    if (Array.isArray(payload.cities) && payload.cities.length) {
      cities.value = payload.cities;
      if (!payload.cities.some((city) => city.code === selectedCity.value)) {
        selectedCity.value = payload.cities[0].code;
      }
    }
  } catch {
    cities.value = defaultCities;
  }
}

async function loadMovies({ preserveCards = false, force = false } = {}) {
  errorMessage.value = "";
  if (preserveCards) {
    refreshing.value = true;
  } else {
    loading.value = true;
  }

  try {
    const payload = await requestJson(
      `/api/movies?city=${encodeURIComponent(selectedCity.value)}${force ? "&refresh=1" : ""}`
    );
    movies.value = payload.movies || [];
    dataSource.value = payload.source || "live";
    serverMessage.value = payload.message || "";
    updatedAt.value = payload.updatedAt || new Date().toISOString();
    localStorage.setItem("douban-city", selectedCity.value);
  } catch (error) {
    movies.value = [];
    errorMessage.value = error.message || "无法获取电影数据";
  } finally {
    loading.value = false;
    refreshing.value = false;
  }
}

async function refreshMovies() {
  if (refreshing.value) return;
  await loadMovies({ preserveCards: movies.value.length > 0, force: true });
}

async function openDetail(movie) {
  selectedMovie.value = movie;
  activeMovieId.value = movie.id;
  detailOpen.value = true;
  detailLoading.value = true;
  detailError.value = "";

  try {
    const payload = await requestJson(
      `/api/movies/${encodeURIComponent(movie.id)}?city=${encodeURIComponent(selectedCity.value)}`
    );
    selectedMovie.value = { ...movie, ...payload };
  } catch (error) {
    detailError.value = error.message || "详情加载失败";
  } finally {
    detailLoading.value = false;
  }
}

function closeDetail() {
  detailOpen.value = false;
  activeMovieId.value = "";
}

function focusSearch() {
  nextTick(() => searchInput.value?.focus());
}

function handleKeydown(event) {
  if (event.key === "Escape" && detailOpen.value) {
    closeDetail();
  }
  if ((event.ctrlKey || event.metaKey) && event.key.toLocaleLowerCase() === "k") {
    event.preventDefault();
    focusSearch();
  }
}

function openDouban(url) {
  if (url) window.open(url, "_blank", "noopener,noreferrer");
}

function posterStyle(movie, index = 0) {
  if (movie.poster) {
    return {
      backgroundImage: `url("${movie.poster.replaceAll('"', "%22")}")`
    };
  }

  const palettes = [
    ["#6f5b45", "#19191c"],
    ["#4b5c66", "#171b1f"],
    ["#6c4d50", "#211719"],
    ["#4f6355", "#161d18"],
    ["#665b3d", "#201d14"],
    ["#50506f", "#181821"]
  ];
  const seed = [...String(movie.id || movie.title || index)].reduce(
    (sum, char) => sum + char.charCodeAt(0),
    index
  );
  const palette = palettes[seed % palettes.length];
  return {
    background: `radial-gradient(circle at 72% 18%, ${palette[0]} 0, transparent 35%), linear-gradient(145deg, ${palette[0]} 0%, ${palette[1]} 82%)`
  };
}

function scoreLabel(score) {
  const value = Number(score);
  return Number.isFinite(value) && value > 0 ? value.toFixed(1) : "暂无";
}

function fallbackText(movie) {
  return movie.title?.slice(0, 8) || "电影";
}

watch(selectedCity, () => {
  query.value = "";
  loadMovies();
});

onMounted(async () => {
  window.addEventListener("keydown", handleKeydown);
  await Promise.all([loadCities(), loadMovies()]);
});

onBeforeUnmount(() => {
  window.removeEventListener("keydown", handleKeydown);
});
</script>

<template>
  <div class="app-shell">
    <header class="titlebar">
      <div class="brand-mark" aria-hidden="true">
        <span></span>
      </div>
      <div class="brand-copy">
        <strong>豆瓣热映</strong>
        <span>NOW PLAYING</span>
      </div>
      <div class="titlebar-spacer"></div>
      <button
        class="shortcut-button no-drag"
        type="button"
        title="搜索影片"
        @click="focusSearch"
      >
        <span>快速搜索</span>
        <kbd>Ctrl K</kbd>
      </button>
    </header>

    <main>
      <section class="hero">
        <div class="hero-eyebrow">
          <span class="live-dot"></span>
          院线观察 · {{ todayLabel }}
        </div>
        <div class="hero-layout">
          <div>
            <h1>今天，去电影院<br /><em>看一场好电影。</em></h1>
            <p class="hero-description">
              聚合豆瓣城市正在热映片单，快速发现评分、演职人员与剧情简介。
            </p>
          </div>

          <div class="hero-panel">
            <span class="panel-label">当前城市</span>
            <label class="city-select">
              <span class="pin-icon" aria-hidden="true">
                <svg viewBox="0 0 24 24">
                  <path
                    d="M12 21s7-5.2 7-12a7 7 0 1 0-14 0c0 6.8 7 12 7 12Z"
                  />
                  <circle cx="12" cy="9" r="2.5" />
                </svg>
              </span>
              <select v-model="selectedCity" aria-label="切换城市">
                <option v-for="city in cities" :key="city.code" :value="city.code">
                  {{ city.name }}
                </option>
              </select>
            </label>
            <div class="panel-meta">
              <span>豆瓣实时片单</span>
              <span>{{ updatedLabel }} 更新</span>
            </div>
          </div>
        </div>
      </section>

      <section class="content">
        <div class="toolbar">
          <label class="search-box">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <circle cx="11" cy="11" r="7" />
              <path d="m16.2 16.2 4 4" />
            </svg>
            <input
              ref="searchInput"
              v-model="query"
              type="search"
              placeholder="搜索当前城市的电影、导演或演员"
              autocomplete="off"
            />
            <button
              v-if="query"
              type="button"
              class="clear-search"
              aria-label="清空搜索"
              @click="query = ''"
            >
              ×
            </button>
          </label>

          <div class="toolbar-actions">
            <span class="result-count">{{ resultLabel }}</span>
            <button
              class="refresh-button"
              type="button"
              :disabled="refreshing"
              @click="refreshMovies"
            >
              <svg
                :class="{ spinning: refreshing }"
                viewBox="0 0 24 24"
                aria-hidden="true"
              >
                <path d="M20 11a8 8 0 1 0-2.3 5.7" />
                <path d="M20 4v7h-7" />
              </svg>
              <span>{{ refreshing ? "更新中" : "刷新" }}</span>
            </button>
          </div>
        </div>

        <div v-if="dataSource !== 'live'" class="notice-banner">
          <span class="notice-icon">i</span>
          <div>
            <strong>当前展示离线演示片单</strong>
            <p>{{ serverMessage || "豆瓣暂时不可访问，恢复网络后可点击刷新重试。" }}</p>
          </div>
          <button type="button" @click="refreshMovies">重新连接</button>
        </div>

        <div v-if="loading" class="movie-grid skeleton-grid" aria-label="正在加载">
          <article v-for="index in 10" :key="index" class="movie-card skeleton-card">
            <div class="skeleton skeleton-poster"></div>
            <div class="skeleton skeleton-line wide"></div>
            <div class="skeleton skeleton-line short"></div>
          </article>
        </div>

        <div v-else-if="errorMessage" class="state-card error-state">
          <div class="state-symbol">!</div>
          <h2>暂时无法连接电影服务</h2>
          <p>{{ errorMessage }}</p>
          <button type="button" @click="loadMovies()">再试一次</button>
        </div>

        <div v-else-if="filteredMovies.length === 0" class="state-card empty-state">
          <div class="state-symbol">∅</div>
          <h2>{{ query ? "没有找到相关影片" : "这个城市暂无热映片单" }}</h2>
          <p>
            {{
              query
                ? "换个关键词试试，也可以按导演或演员姓名搜索。"
                : "可以切换其他城市，或稍后刷新重试。"
            }}
          </p>
          <button v-if="query" type="button" @click="query = ''">查看全部影片</button>
        </div>

        <div v-else class="movie-grid">
          <button
            v-for="(movie, index) in filteredMovies"
            :key="movie.id"
            class="movie-card"
            :class="{ active: activeMovieId === movie.id && detailOpen }"
            type="button"
            :aria-label="`查看《${movie.title}》详情`"
            @click="openDetail(movie)"
          >
            <div class="poster" :style="posterStyle(movie, index)">
              <img
                v-if="movie.poster"
                :src="movie.poster"
                :alt="`${movie.title}海报`"
                loading="lazy"
                referrerpolicy="no-referrer"
                @error="movie.poster = ''"
              />
              <div v-else class="poster-placeholder">
                <span class="poster-index">{{ String(index + 1).padStart(2, "0") }}</span>
                <strong>{{ fallbackText(movie) }}</strong>
                <small>NOW SHOWING</small>
              </div>
              <span
                class="score-badge"
                :class="{ muted: !Number(movie.score) }"
              >
                <span>{{ scoreLabel(movie.score) }}</span>
              </span>
              <span class="poster-shade"></span>
              <span class="quick-view">查看详情 ↗</span>
            </div>
            <div class="movie-copy">
              <h3>{{ movie.title }}</h3>
              <p>
                <span v-if="movie.year">{{ movie.year }}</span>
                <span v-if="movie.region">{{ movie.region }}</span>
                <span v-if="movie.duration">{{ movie.duration }}</span>
              </p>
              <div v-if="movie.director" class="director-line">
                {{ movie.director }} 导演
              </div>
              <div v-else class="director-line">豆瓣正在热映</div>
            </div>
          </button>
        </div>

        <footer class="app-footer">
          <span>数据来源：豆瓣电影公开页面</span>
          <span class="footer-divider">/</span>
          <span>评分与排片请以官方信息为准</span>
          <span class="footer-spacer"></span>
          <span>Vue 3 · Java 17 · WebView2</span>
        </footer>
      </section>
    </main>

    <Transition name="fade">
      <div
        v-if="detailOpen"
        class="detail-overlay"
        role="presentation"
        @mousedown.self="closeDetail"
      >
        <article
          class="detail-dialog"
          role="dialog"
          aria-modal="true"
          :aria-label="`${selectedMovie?.title || '电影'}详情`"
        >
          <button
            class="detail-close"
            type="button"
            aria-label="关闭详情"
            @click="closeDetail"
          >
            ×
          </button>

          <div
            class="detail-poster"
            :style="posterStyle(selectedMovie || {}, 0)"
          >
            <img
              v-if="selectedMovie?.poster"
              :src="selectedMovie.poster"
              :alt="`${selectedMovie.title}海报`"
              referrerpolicy="no-referrer"
              @error="selectedMovie.poster = ''"
            />
            <div v-else class="poster-placeholder detail-placeholder">
              <strong>{{ fallbackText(selectedMovie || {}) }}</strong>
              <small>NOW SHOWING</small>
            </div>
          </div>

          <div class="detail-content">
            <div class="detail-kicker">
              <span>{{ currentCityName }}正在热映</span>
              <span v-if="dataSource !== 'live'">
                {{ dataSource === "cache" ? "缓存数据" : "演示数据" }}
              </span>
            </div>
            <h2>{{ selectedMovie?.title }}</h2>
            <div class="detail-subline">
              <span v-if="selectedMovie?.year">{{ selectedMovie.year }}</span>
              <span v-if="selectedMovie?.region">{{ selectedMovie.region }}</span>
              <span v-if="selectedMovie?.duration">{{ selectedMovie.duration }}</span>
              <span v-if="selectedMovie?.genres">{{ selectedMovie.genres }}</span>
            </div>

            <div class="rating-block">
              <strong
                :class="{ unrated: !Number(selectedMovie?.score) }"
              >
                {{ scoreLabel(selectedMovie?.score) }}
              </strong>
              <div>
                <span>豆瓣评分</span>
                <small v-if="selectedMovie?.votes">
                  {{ Number(selectedMovie.votes).toLocaleString("zh-CN") }} 人评价
                </small>
                <small v-else>暂无足够评分</small>
              </div>
            </div>

            <div v-if="detailLoading" class="detail-loading">
              <span></span>正在读取影片详情…
            </div>
            <p v-else-if="detailError" class="detail-error">
              {{ detailError }}，当前先展示片单基础信息。
            </p>

            <div class="detail-info-grid">
              <div>
                <span>导演</span>
                <strong>{{ selectedMovie?.director || "暂无信息" }}</strong>
              </div>
              <div>
                <span>主演</span>
                <strong>{{ selectedMovie?.actors || "暂无信息" }}</strong>
              </div>
              <div v-if="selectedMovie?.releaseDate">
                <span>上映日期</span>
                <strong>{{ selectedMovie.releaseDate }}</strong>
              </div>
            </div>

            <section class="synopsis">
              <h3>剧情简介</h3>
              <p>
                {{
                  selectedMovie?.summary ||
                  "暂时没有获取到简介，请稍后重试或前往豆瓣查看。"
                }}
              </p>
            </section>

            <div class="detail-actions">
              <button
                v-if="selectedMovie?.subjectUrl"
                class="primary-action"
                type="button"
                @click="openDouban(selectedMovie.subjectUrl)"
              >
                在豆瓣查看
                <span>↗</span>
              </button>
              <button
                v-if="selectedMovie?.ticketUrl"
                class="secondary-action"
                type="button"
                @click="openDouban(selectedMovie.ticketUrl)"
              >
                购票信息
              </button>
              <button class="text-action" type="button" @click="closeDetail">
                返回片单
              </button>
            </div>
          </div>
        </article>
      </div>
    </Transition>
  </div>
</template>
