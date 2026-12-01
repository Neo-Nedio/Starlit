(function () {
  "use strict";

  const STORAGE_KEY = "qingfeng-valley-save-v1";
  const TILE = 32;
  const MAPS = {
    farm: { name: "晴风农场", hint: "点击地面走过去；傍晚回农舍门口睡觉", width: 36, height: 28 },
    village: { name: "柳溪小镇", hint: "杂货铺 08:00–18:00 营业，和居民聊聊天", width: 36, height: 28 },
    forest: { name: "萤火森林", hint: "河边可以钓鱼，草丛里藏着野果和纤维", width: 36, height: 28 },
    mine: { name: "旧矿洞", hint: "用镐子敲开矿石；黏团会追来，留意生命值", width: 26, height: 22 }
  };
  const SEASONS = ["春", "夏", "秋", "冬"];
  const SEASON_LABELS = ["春日农场", "夏日农场", "秋日农场", "冬日农场"];
  const CROP_DATA = {
    turnip: { name: "芜菁", seed: "turnipSeed", days: 2, price: 22, icon: "turnip", colors: ["#93bd5e", "#eee1bd"], seasons: [0, 1, 2] },
    carrot: { name: "胡萝卜", seed: "carrotSeed", days: 3, price: 34, icon: "carrot", colors: ["#679752", "#ee9c4c"], seasons: [0, 1, 2] },
    potato: { name: "土豆", seed: "potatoSeed", days: 4, price: 48, icon: "potato", colors: ["#75974f", "#c89c64"], seasons: [0, 1] },
    strawberry: { name: "草莓", seed: "strawberrySeed", days: 4, price: 58, icon: "strawberry", colors: ["#63924d", "#d95355"], seasons: [0], repeatDays: 2, yield: 2 },
    corn: { name: "甜玉米", seed: "cornSeed", days: 4, price: 52, icon: "corn", colors: ["#719b51", "#e6ca59"], seasons: [1], repeatDays: 2 },
    pumpkin: { name: "南瓜", seed: "pumpkinSeed", days: 5, price: 78, icon: "pumpkin", colors: ["#68944f", "#e78b40"], seasons: [2] }
  };
  const ITEM_DATA = {
    turnipSeed: { name: "芜菁种子", icon: "turnip", price: 8, group: "seed" },
    carrotSeed: { name: "胡萝卜种子", icon: "carrot", price: 12, group: "seed" },
    potatoSeed: { name: "土豆种子", icon: "potato", price: 18, group: "seed" },
    strawberrySeed: { name: "草莓种子", icon: "strawberry", price: 22, group: "seed" },
    cornSeed: { name: "甜玉米种子", icon: "corn", price: 17, group: "seed" },
    pumpkinSeed: { name: "南瓜种子", icon: "pumpkin", price: 26, group: "seed" },
    turnip: { name: "芜菁", icon: "turnip", price: 22, group: "crop" },
    carrot: { name: "胡萝卜", icon: "carrot", price: 34, group: "crop" },
    potato: { name: "土豆", icon: "potato", price: 48, group: "crop" },
    strawberry: { name: "草莓", icon: "strawberry", price: 58, group: "crop" },
    corn: { name: "甜玉米", icon: "corn", price: 52, group: "crop" },
    pumpkin: { name: "南瓜", icon: "pumpkin", price: 78, group: "crop" },
    berry: { name: "野莓", icon: "berry", price: 14, group: "forage" },
    wood: { name: "木材", icon: "wood", price: 3, group: "material" },
    stone: { name: "石头", icon: "stone", price: 3, group: "material" },
    fiber: { name: "纤维", icon: "fiber", price: 2, group: "material" },
    ore: { name: "铜矿", icon: "ore", price: 16, group: "material" },
    fish: { name: "溪鱼", icon: "fish", price: 26, group: "food" },
    trout: { name: "虹鳟", icon: "fish", price: 42, group: "food" },
    carp: { name: "鲤鱼", icon: "fish", price: 31, group: "food" },
    bluefish: { name: "蓝鳃鱼", icon: "fish", price: 36, group: "food" },
    egg: { name: "鸡蛋", icon: "egg", price: 18, group: "food" },
    hay: { name: "干草", icon: "hay", price: 5, group: "feed" },
    fertilizer: { name: "基础肥料", icon: "fertilizer", price: 0, group: "craft" },
    fence: { name: "木栅栏", icon: "fence", price: 0, group: "craft" },
    sprinkler: { name: "洒水器", icon: "sprinkler", price: 0, group: "craft" },
    meal: { name: "蔬菜炖汤", icon: "meal", price: 38, group: "food" }
  };
  const TOOLS = {
    hoe: { name: "锄头" },
    seeds: { name: "种子" },
    water: { name: "水壶" },
    sickle: { name: "镰刀" },
    axe: { name: "斧头" },
    rod: { name: "鱼竿" },
    pickaxe: { name: "镐子" },
    sword: { name: "木剑" },
    fertilizer: { name: "基础肥料" },
    fence: { name: "木栅栏" },
    sprinkler: { name: "洒水器" }
  };
  const NPCS = [
    { id: "mei", name: "小梅", zone: "village", x: 18, y: 9, color: "#d98973", hair: "#594239", job: "杂货店老板", lines: ["春天最适合种芜菁，长得快，也好照料。", "有空来店里看看吧，种子每天都备着。", "我把窗台那盆草莓养了三年，结的果子总带着太阳味。"], likes: "turnip", schedule: [{ start: 6, end: 18, zone: "village", x: 18, y: 9 }, { start: 18, end: 22, zone: "farm", x: 6, y: 15 }] },
    { id: "ren", name: "阿岚", zone: "forest", x: 13, y: 14, color: "#7698a5", hair: "#53493e", job: "河边钓手", lines: ["河水暖起来的时候，鱼就爱往浅滩游。", "听水声慢慢等一等，咬钩时记得收线。", "我小时候第一次钓到鱼，爷爷说那是河神送的礼物。"], likes: "trout", schedule: [{ start: 6, end: 12, zone: "forest", x: 13, y: 14 }, { start: 12, end: 17, zone: "village", x: 18, y: 16 }, { start: 17, end: 22, zone: "forest", x: 16, y: 18 }] },
    { id: "lina", name: "林婶", zone: "farm", x: 8, y: 11, color: "#a277ab", hair: "#704b3a", job: "农场邻居", lines: ["新开垦的地要常浇水，睡一觉作物就会长大。", "秋天的南瓜最好看，等你把农场收拾得更漂亮。", "我家院子里还留着你小时候的风筝呢。"], likes: "carrot", schedule: [{ start: 6, end: 10, zone: "farm", x: 8, y: 11 }, { start: 10, end: 15, zone: "village", x: 8, y: 15 }, { start: 15, end: 22, zone: "farm", x: 9, y: 12 }] },
    { id: "toma", name: "拓也", zone: "village", x: 25, y: 10, color: "#6e9e69", hair: "#3e4334", job: "木匠学徒", lines: ["木头和石头都留一点，做栅栏和洒水器会用上。", "矿洞入口在森林深处，带上镐子再进去。", "我想做一架能听见风声的木风车。等攒够材料就试试。"], likes: "berry", schedule: [{ start: 6, end: 9, zone: "forest", x: 18, y: 17 }, { start: 9, end: 18, zone: "village", x: 25, y: 10 }, { start: 18, end: 22, zone: "village", x: 24, y: 16 }] },
    { id: "fei", name: "小菲", zone: "village", x: 9, y: 16, color: "#e4ad68", hair: "#704b3a", job: "花房帮手", lines: ["花开的时候，整条小路都像铺了彩色的毯子。", "我在河边找到了几朵蓝色的小花。", "等你来，我想把农场门口也种满花。"], likes: "strawberry", schedule: [{ start: 7, end: 12, zone: "village", x: 9, y: 16 }, { start: 12, end: 17, zone: "forest", x: 12, y: 18 }, { start: 17, end: 21, zone: "village", x: 9, y: 16 }] },
    { id: "an", name: "安叔", zone: "village", x: 28, y: 13, color: "#7c8fa2", hair: "#4d493f", job: "镇上医生", lines: ["忙一天记得吃点东西，别把自己累坏了。", "雪天路滑，去矿洞时慢一点。", "健康的土壤和健康的人一样，都需要好好休息。"], likes: "meal", schedule: [{ start: 6, end: 12, zone: "village", x: 28, y: 13 }, { start: 12, end: 17, zone: "forest", x: 20, y: 13 }, { start: 17, end: 21, zone: "village", x: 28, y: 13 }] }
  ];
  const QUEST_LIST = [
    { key: "firstSeed", title: "种下第一颗种子", detail: "在一块耕地里播种。", reward: 20 },
    { key: "firstHarvest", title: "收获第一份作物", detail: "用镰刀收割成熟的作物。", reward: 35 },
    { key: "firstSale", title: "让农场有第一笔收入", detail: "出货并睡觉完成当天结算。", reward: 30 },
    { key: "firstFish", title: "从林河钓起一条鱼", detail: "到河边抛竿，等浮标沉下再收线。", reward: 25 },
    { key: "firstFed", title: "照料好小母鸡", detail: "带干草来农场喂鸡。", reward: 20 },
    { key: "firstBuild", title: "安置第一件农场设施", detail: "制作并放置一段栅栏或洒水器。", reward: 30 }
  ];
  const TREES = {
    farm: [[4, 5], [7, 8], [23, 13], [29, 6], [28, 19]],
    village: [[4, 5], [7, 20], [29, 6], [31, 21]],
    forest: [[4, 5], [7, 9], [10, 20], [17, 5], [19, 17], [31, 9], [32, 21]],
    mine: []
  };
  const BERRIES = { "forest-8-16": true, "forest-15-11": true, "forest-29-12": true };
  const GRASS_PATCHES = { "farm-10-16": true, "farm-14-14": true, "farm-19-18": true, "forest-9-18": true, "forest-18-12": true };
  const ROCKS = { "mine-7-8": "stone", "mine-10-14": "ore", "mine-16-7": "stone", "mine-18-15": "ore", "mine-21-10": "stone" };
  const INVENTORY_ORDER = ["turnipSeed", "carrotSeed", "potatoSeed", "strawberrySeed", "cornSeed", "pumpkinSeed", "turnip", "carrot", "potato", "strawberry", "corn", "pumpkin", "berry", "wood", "stone", "fiber", "ore", "fish", "trout", "carp", "bluefish", "egg", "hay", "fertilizer", "fence", "sprinkler", "meal"];
  const areaCaption = document.getElementById("area-caption");
  const titleScreen = document.getElementById("title-screen");
  const gameScreen = document.getElementById("game-screen");
  const canvas = document.getElementById("game-world");
  const ctx = canvas.getContext("2d", { alpha: false });
  const miniMapCanvas = document.getElementById("mini-map");
  const miniMapCtx = miniMapCanvas ? miniMapCanvas.getContext("2d") : null;
  let miniMapKey = "";
  const groundAtlas = new Image();
  groundAtlas.decoding = "async";
  groundAtlas.addEventListener("load", drawNow);
  const uiAssetBase = document.currentScript && document.currentScript.src
    ? new URL("../assets/ui/", document.currentScript.src)
    : null;
  function loadSceneUiSprite(file) {
    const image = new Image();
    image.decoding = "async";
    image.addEventListener("load", drawNow);
    if (uiAssetBase) image.src = new URL(file, uiAssetBase).href;
    return image;
  }
  const sceneUiSprites = {
    nameplate: loadSceneUiSprite("world-nameplate.svg"),
    statusGreen: loadSceneUiSprite("world-status-green.svg"),
    statusAmber: loadSceneUiSprite("world-status-amber.svg"),
    statusRed: loadSceneUiSprite("world-status-red.svg"),
    sign: loadSceneUiSprite("world-sign.svg"),
    target: loadSceneUiSprite("world-target.svg"),
    frameCorner: loadSceneUiSprite("world-frame-corner.svg")
  };
  if (document.currentScript && document.currentScript.src) {
    groundAtlas.src = new URL("../assets/ground-tiles.svg", document.currentScript.src).href;
  }
  const modalRoot = document.getElementById("modal-root");
  const toastRoot = document.getElementById("toast-root");
  const seedCountEl = document.getElementById("seed-count");
  let state = null;
  let activeTool = "hoe";
  let activeSeed = "turnipSeed";
  let toastTimer = 0;
  let canvasWidth = 0;
  let canvasHeight = 0;
  let pixelRatio = 1;
  let camera = { x: 0, y: 0 };
  let pathSteps = [];
  let walkInteraction = null;
  let pathTimer = 0;
  let fishingTimer = 0;
  let fishingReady = false;
  let walkingAnimationUntil = 0;
  let toolAnimationUntil = 0;
  let lastSlimeMove = 0;
  let lastSlimeHit = 0;
  let audioContext = null;
  let ambientInterval = 0;
  let musicStep = 0;
  let animationFrame = 0;
  let lastFrameTime = 0;
  let weatherParticles = [];
  let saveBackend = "browser";

  function emptyPlot() {
    return { tilled: true, watered: false, crop: "", growth: 0 };
  }

  function newGameState() {
    return {
      version: 1,
      day: 1,
      season: 0,
      minute: 360,
      coins: 180,
      energy: 100,
      health: 100,
      settings: { audio: true, volume: 0.28 },
      zone: "farm",
      player: { x: 14, y: 17, facing: "down" },
      inventory: {
        turnipSeed: 8, carrotSeed: 4, potatoSeed: 2,
        turnip: 0, carrot: 0, potato: 0, strawberry: 0, corn: 0, pumpkin: 0, berry: 0,
        wood: 5, stone: 4, fiber: 0, ore: 0, fish: 0, trout: 0, carp: 0, bluefish: 0, egg: 0, hay: 4
      },
      quickbar: { turnipSeed: 8, carrotSeed: 4, potatoSeed: 2, wood: 5 },
      plots: { "farm-14-18": emptyPlot() },
      fences: {},
      sprinklers: {},
      storage: {},
      toolLevels: { hoe: 0, water: 0, axe: 0, pickaxe: 0, rod: 0, sickle: 0, sword: 0 },
      friendship: { mei: 0, ren: 0, lina: 0, toma: 0, fei: 0, an: 0 },
      lastTalkedDay: {},
      lastGiftDay: {},
      animal: { type: "chicken", fed: false, eggReady: false, affection: 0 },
      shipping: {},
      shipped: 0,
      stats: { planted: 0, harvested: 0, fishCaught: 0, steps: 0 },
      mined: {},
      chopped: {},
      foraged: {},
      slimeHp: 3,
      slimeX: 13,
      slimeY: 12,
      quests: { firstSeed: false, firstHarvest: false, firstSale: false, firstFish: false, firstFed: false, firstBuild: false, claimed: {} },
      unlocked: { farm: true, village: true, forest: true, mine: false }
    };
  }

  function getStorageBridge() {
    try {
      if (!window.StarlitApp && typeof window.StarlitApp_getToolNames === "function") {
        const names = JSON.parse(window.StarlitApp_getToolNames());
        window.StarlitApp = {};
        names.forEach(function (name) {
          if (window["StarlitApp_" + name]) window.StarlitApp[name] = window["StarlitApp_" + name];
        });
      } else if (window.StarlitApp && typeof window.StarlitApp.getToolNames === "function") {
        const names = JSON.parse(window.StarlitApp.getToolNames());
        names.forEach(function (name) {
          if (window["StarlitApp_" + name]) window.StarlitApp[name] = window["StarlitApp_" + name];
        });
      }
      return window.StarlitApp && window.StarlitApp.storage ? window.StarlitApp.storage : null;
    } catch (_) {
      return null;
    }
  }

  function readSavedState() {
    const bridge = getStorageBridge();
    if (bridge && typeof bridge.storageGet === "function") {
      try {
        const result = JSON.parse(bridge.storageGet(STORAGE_KEY));
        if (result.success && result.data && result.data.exists) {
          const saved = JSON.parse(result.data.valueJson);
          if (saved && saved.version === 1 && saved.player && saved.inventory) {
            saveBackend = "StarlitApp.storage";
            return normalizeSavedState(saved);
          }
        }
      } catch (_) { /* Browser preview remains usable if native storage is unavailable. */ }
    }
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (raw) {
        const saved = JSON.parse(raw);
        if (saved && saved.version === 1 && saved.player && saved.inventory) {
          saveBackend = "browser";
          return normalizeSavedState(saved);
        }
      }
    } catch (_) { /* A corrupt browser save is ignored and can be replaced with a new game. */ }
    return null;
  }

  function normalizeSavedState(saved) {
    const defaults = newGameState();
    saved.inventory = Object.assign({}, defaults.inventory, saved.inventory || {});
    saved.quickbar = normalizeQuickbarData(
      saved.inventory,
      saved.quickbar || defaultQuickbarFor(saved.inventory)
    );
    saved.settings = Object.assign({}, defaults.settings, saved.settings || {});
    saved.storage = Object.assign({}, defaults.storage, saved.storage || {});
    saved.toolLevels = Object.assign({}, defaults.toolLevels, saved.toolLevels || {});
    saved.friendship = Object.assign({}, defaults.friendship, saved.friendship || {});
    saved.lastTalkedDay = Object.assign({}, defaults.lastTalkedDay, saved.lastTalkedDay || {});
    saved.lastGiftDay = Object.assign({}, defaults.lastGiftDay, saved.lastGiftDay || {});
    saved.quests = Object.assign({}, defaults.quests, saved.quests || {});
    saved.quests.claimed = Object.assign({}, defaults.quests.claimed, saved.quests.claimed || {});
    saved.fences = saved.fences || {};
    saved.sprinklers = saved.sprinklers || {};
    if (typeof saved.slimeX !== "number") saved.slimeX = defaults.slimeX;
    if (typeof saved.slimeY !== "number") saved.slimeY = defaults.slimeY;
    return saved;
  }

  function defaultQuickbarFor(inventory) {
    const quickbar = {};
    INVENTORY_ORDER.filter(function (id) { return (inventory[id] || 0) > 0; })
      .slice(0, 4)
      .forEach(function (id) { quickbar[id] = inventory[id]; });
    return quickbar;
  }

  function normalizeQuickbarData(inventory, quickbar) {
    const normalized = {};
    let slotCount = 0;
    INVENTORY_ORDER.forEach(function (id) {
      const total = Math.max(0, Math.floor(Number(inventory[id]) || 0));
      const requested = Math.max(0, Math.floor(Number(quickbar && quickbar[id]) || 0));
      const assigned = Math.min(total, requested);
      if (!assigned || slotCount >= 8) return;
      normalized[id] = assigned;
      slotCount += 1;
    });
    return normalized;
  }

  function normalizeQuickbar() {
    if (!state) return;
    state.quickbar = normalizeQuickbarData(state.inventory, state.quickbar || {});
  }

  function quickbarCount(itemId) {
    if (!state) return 0;
    return Math.min(state.inventory[itemId] || 0, state.quickbar && state.quickbar[itemId] || 0);
  }

  function backpackCount(itemId) {
    return Math.max(0, (state && state.inventory[itemId] || 0) - quickbarCount(itemId));
  }

  function quickbarItemIds() {
    normalizeQuickbar();
    return INVENTORY_ORDER.filter(function (id) { return quickbarCount(id) > 0; });
  }

  function consumeItem(itemId, amount) {
    if (!state) return 0;
    const total = Math.max(0, state.inventory[itemId] || 0);
    const assigned = quickbarCount(itemId);
    const consumed = Math.min(total, Math.max(0, amount));
    state.inventory[itemId] = total - consumed;
    const remainingQuickbar = Math.max(0, assigned - consumed);
    if (remainingQuickbar) state.quickbar[itemId] = remainingQuickbar;
    else delete state.quickbar[itemId];
    normalizeQuickbar();
    return consumed;
  }

  function saveState() {
    if (!state) return;
    const payload = JSON.stringify(state);
    let nativeSaved = false;
    const bridge = getStorageBridge();
    if (bridge && typeof bridge.storageSet === "function") {
      try {
        const result = JSON.parse(bridge.storageSet(STORAGE_KEY, payload));
        if (result.success) {
          saveBackend = "StarlitApp.storage";
          nativeSaved = true;
        }
      } catch (_) { nativeSaved = false; }
    }
    if (!nativeSaved) {
      try {
        localStorage.setItem(STORAGE_KEY, payload);
        saveBackend = "browser";
      } catch (_) {
        saveBackend = "memory";
      }
    } else {
      try { localStorage.setItem(STORAGE_KEY, payload); } catch (_) { /* Optional preview copy. */ }
    }
    document.documentElement.dataset.saveBackend = saveBackend;
  }

  function showTitle() {
    state = readSavedState();
    titleScreen.hidden = false;
    gameScreen.hidden = true;
    document.getElementById("continue-game").hidden = !state;
    if (animationFrame) cancelAnimationFrame(animationFrame);
  }

  function enterGame() {
    titleScreen.hidden = true;
    gameScreen.hidden = false;
    resizeCanvas();
    renderUI();
    startAmbientMusic();
    if (!animationFrame) animationFrame = requestAnimationFrame(frame);
  }

  function beginNewGame() {
    if (state) {
      openConfirm(
        "重新开始农场？",
        "这会用一座新的农场覆盖当前存档。晴风谷会一直在这里等你。",
        "开始新生活",
        function () {
          state = newGameState();
          activeTool = "hoe";
          activeSeed = "turnipSeed";
          saveState();
          enterGame();
          toast("新的一天，从一小块土地开始。");
        }
      );
      return;
    }
    state = newGameState();
    activeTool = "hoe";
    activeSeed = "turnipSeed";
    saveState();
    enterGame();
    toast("欢迎来到晴风谷。先用锄头整理一块土地吧。");
  }

  function continueGame() {
    state = readSavedState() || state;
    if (!state) {
      toast("还没有农场存档，先开始一段新生活吧。");
      return;
    }
    enterGame();
    toast("欢迎回来，" + SEASONS[state.season] + "天的风刚刚好。");
  }

  function weatherFor(day, season) {
    if (day === 1 && season === 0) return "sunny";
    const roll = (day * 13 + season * 17) % 9;
    if (roll === 0 || roll === 5) return season === 3 ? "snow" : "rain";
    if (season === 3 && roll === 2) return "snow";
    return "sunny";
  }

  function clockLabel(minutes) {
    const hours = Math.floor(minutes / 60);
    const mins = minutes % 60;
    return String(hours).padStart(2, "0") + ":" + String(mins).padStart(2, "0");
  }

  function renderStatus() {
    if (!state) return;
    const seasonName = SEASONS[state.season] || "春";
    const weather = weatherFor(state.day, state.season);
    const weatherName = weather === "rain" ? "小雨" : (weather === "snow" ? "飘雪" : "晴朗");
    document.getElementById("day-status").textContent =
      "DAY " + String(state.day).padStart(2, "0") + " · " + seasonName + " · " + clockLabel(state.minute);
    document.getElementById("season-label").textContent = SEASON_LABELS[state.season] || SEASON_LABELS[0];
    document.getElementById("weather-label").innerHTML =
      '<svg class="weather-status-icon" aria-hidden="true"><use href="#icon-' +
      (weather === "rain" ? "rain" : weather === "snow" ? "snow" : "sun") +
      '"></use></svg><span>' + weatherName + '</span>';
    const weatherIcon = weather === "rain" ? "rain" : (weather === "snow" ? "snow" : "sun");
    document.getElementById("mini-weather").innerHTML =
      '<svg class="pixel-icon"><use href="#icon-' + weatherIcon + '"></use></svg>';
    document.getElementById("coin-count").textContent = String(state.coins);
    document.getElementById("energy-count").textContent = String(state.energy);
    document.getElementById("energy-fill").style.width = Math.max(0, state.energy) + "%";
    document.getElementById("health-count").textContent = String(state.health);
    document.getElementById("health-fill").style.width = Math.max(0, state.health) + "%";
    const ambience = weather === "rain" ? "雨落在屋檐上" : weather === "snow" ? "雪花轻轻落下" :
      state.season === 0 ? "春风正好" : state.season === 1 ? "夏日蝉鸣" : state.season === 2 ? "秋叶微黄" : "冬日安静";
    areaCaption.textContent = MAPS[state.zone].name + " · " + ambience;
    document.getElementById("scene-location").textContent = MAPS[state.zone].name;
    document.getElementById("scene-hint").textContent = MAPS[state.zone].hint;
    document.querySelectorAll(".area-tab").forEach(function (button) {
      button.classList.toggle("active", button.dataset.zone === state.zone);
      if (button.dataset.zone === "mine") {
        button.disabled = !state.unlocked.mine;
        button.title = state.unlocked.mine ? "前往旧矿洞" : "第 3 天开放旧矿洞";
      }
    });
    drawMiniMap();
  }

  function renderToolbar() {
    document.querySelectorAll(".tool-slot").forEach(function (button) {
      const isSelected = button.dataset.tool === activeTool;
      button.classList.toggle("selected", isSelected);
      button.setAttribute("aria-pressed", isSelected ? "true" : "false");
    });
    document.getElementById("action-label").textContent = "使用" + TOOLS[activeTool].name;
    seedCountEl.textContent = String(state ? quickbarCount(activeSeed) : 0);
  }

  function renderInventory() {
    const root = document.getElementById("inventory-items");
    if (!state) return;
    normalizeQuickbar();
    root.innerHTML = INVENTORY_ORDER
      .filter(function (id) { return quickbarCount(id) > 0; })
      .map(function (id) {
        const item = ITEM_DATA[id];
        return '<button class="inventory-chip" type="button" data-item="' + id + '" aria-label="选择' +
          item.name + '，物品栏数量' + quickbarCount(id) + '">' + itemIconMarkup(id) +
          '<span>' + item.name + '</span><b>' + quickbarCount(id) + '</b></button>';
      }).join("");
    if (!root.children.length) {
      root.innerHTML = '<span class="inventory-empty">物品栏空着 · 打开背包添加</span>';
    }
  }

  function renderUI() {
    if (!state) return;
    normalizeQuickbar();
    renderStatus();
    renderToolbar();
    renderInventory();
    renderAudioButton();
  }

  function renderAudioButton() {
    const button = document.getElementById("settings-open");
    if (!button || !state) return;
    const muted = !state.settings.audio;
    button.setAttribute("aria-label", muted ? "声音已静音，打开声音设置" : "音乐与音量设置");
    button.innerHTML = '<svg class="pixel-icon" aria-hidden="true"><use href="#icon-' + (muted ? "muted" : "sound") + '"></use></svg>';
  }

  function itemIconMarkup(itemId) {
    const item = ITEM_DATA[itemId];
    const icon = item ? item.icon : "stone";
    return '<svg class="pixel-icon" aria-hidden="true"><use href="#icon-' + icon + '"></use></svg>';
  }

  function toolIconMarkup(toolId) {
    return '<svg class="pixel-icon" aria-hidden="true"><use href="#icon-' + toolId + '"></use></svg>';
  }

  function getAudioContext() {
    if (audioContext) return audioContext;
    const AudioContextType = window.AudioContext || window.webkitAudioContext;
    if (!AudioContextType) return null;
    try { audioContext = new AudioContextType(); } catch (_) { audioContext = null; }
    return audioContext;
  }

  function playTone(frequency, duration, level) {
    if (!state || !state.settings.audio || state.settings.volume <= 0) return;
    const context = getAudioContext();
    if (!context) return;
    if (context.state === "suspended") context.resume();
    const oscillator = context.createOscillator();
    const gain = context.createGain();
    const now = context.currentTime;
    oscillator.type = "triangle";
    oscillator.frequency.setValueAtTime(frequency, now);
    gain.gain.setValueAtTime(.0001, now);
    gain.gain.exponentialRampToValueAtTime(Math.max(.0002, state.settings.volume * level), now + .04);
    gain.gain.exponentialRampToValueAtTime(.0001, now + duration);
    oscillator.connect(gain);
    gain.connect(context.destination);
    oscillator.start(now);
    oscillator.stop(now + duration + .02);
  }

  function playSound(kind) {
    const notes = kind === "action" ? [523, 659] : kind === "hurt" ? [196, 147] : [659, 784];
    playTone(notes[0], .11, .045);
    if (kind !== "hurt") window.setTimeout(function () { playTone(notes[1], .14, .035); }, 70);
  }

  function startAmbientMusic() {
    if (ambientInterval) return;
    const context = getAudioContext();
    if (context && context.state === "suspended") context.resume();
    const sequences = {
      farm: [392, 523, 587, 523, 440, 523, 659, 587],
      village: [440, 523, 659, 587, 523, 440, 392, 523],
      forest: [330, 392, 494, 440, 392, 330, 440, 494],
      mine: [196, 247, 294, 247, 220, 262, 294, 220]
    };
    ambientInterval = window.setInterval(function () {
      if (!state || gameScreen.hidden || !state.settings.audio) return;
      const sequence = sequences[state.zone] || sequences.farm;
      const note = sequence[musicStep % sequence.length];
      playTone(note, .72, .018);
      if (musicStep % 4 === 0) playTone(Math.round(note / 2), 1.05, .009);
      musicStep += 1;
    }, 1380);
  }

  function coinIconMarkup() {
    return '<svg class="pixel-icon coin-icon" aria-hidden="true"><use href="#icon-coin"></use></svg>';
  }

  function toast(message) {
    toastRoot.innerHTML = '<div class="toast">' + escapeHtml(message) + '</div>';
    clearTimeout(toastTimer);
    toastTimer = window.setTimeout(function () { toastRoot.innerHTML = ""; }, 2100);
  }

  function escapeHtml(value) {
    return String(value).replace(/[&<>"']/g, function (char) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[char];
    });
  }

  function openModal(title, body, footer) {
    modalRoot.innerHTML =
      '<div class="modal-shade" data-modal-shade>' +
        '<section class="modal-panel" role="dialog" aria-modal="true" aria-label="' + escapeHtml(title) + '">' +
          '<header class="modal-header"><h2>' + escapeHtml(title) + '</h2>' +
          '<button class="modal-close" type="button" data-modal-close aria-label="关闭">×</button></header>' +
          '<div class="modal-body">' + body + '</div>' +
          (footer ? '<footer class="modal-footer">' + footer + '</footer>' : '') +
        '</section>' +
      '</div>';
    const close = modalRoot.querySelector("[data-modal-close]");
    if (close) close.focus();
  }

  function closeModal() {
    modalRoot.innerHTML = "";
    clearTimeout(fishingTimer);
    fishingReady = false;
  }

  function openConfirm(title, message, confirmLabel, callback) {
    openModal(
      title,
      '<p class="modal-copy">' + escapeHtml(message) + '</p>',
      '<button class="pixel-button secondary-button" type="button" data-modal-close>再想想</button>' +
      '<button class="pixel-button primary-button" type="button" data-confirm-action>' + escapeHtml(confirmLabel) + '</button>'
    );
    modalRoot.querySelector("[data-confirm-action]").addEventListener("click", function () {
      closeModal();
      callback();
    });
  }

  function selectTool(tool) {
    if (!TOOLS[tool]) return;
    activeTool = tool;
    renderToolbar();
    toast(TOOLS[tool].name + "准备好了");
  }

  function useSelectedTool() {
    if (!state || modalRoot.firstElementChild) return;
    const direction = state.player.facing;
    const target = {
      x: state.player.x + (direction === "left" ? -1 : direction === "right" ? 1 : 0),
      y: state.player.y + (direction === "up" ? -1 : direction === "down" ? 1 : 0)
    };
    interactAt(target.x, target.y);
  }

  function targetKey(zone, x, y) {
    return zone + "-" + x + "-" + y;
  }

  function getPlot(x, y) {
    return state.plots[targetKey(state.zone, x, y)];
  }

  function spend(minutes, energy) {
    if (state.energy < energy) {
      toast("有点累了，吃点东西或回家睡觉吧。");
      return false;
    }
    state.energy = Math.max(0, state.energy - energy);
    state.minute = Math.min(22 * 60 + 30, state.minute + minutes);
    renderStatus();
    return true;
  }

  function finishAction(message) {
    toolAnimationUntil = performance.now() + 220;
    playSound("action");
    saveState();
    renderUI();
    if (message) toast(message);
  }

  function interactAt(x, y) {
    if (!state || modalRoot.firstElementChild) return;
    const npc = npcAt(state.zone, x, y);
    if (npc) {
      openDialogue(npc);
      return;
    }
    if (state.zone === "farm" && (x === 18 && y === 12)) {
      openShipping();
      return;
    }
    if (state.zone === "farm" && x === 22 && y === 17) {
      openStorage();
      return;
    }
    if (state.zone === "farm" && x === 15 && y === 7) {
      endDay();
      return;
    }
    if (state.zone === "farm" && (x === 20 && y === 14)) {
      interactChicken();
      return;
    }
    if (state.zone === "village" && (x >= 12 && x <= 18 && y >= 5 && y <= 9)) {
      openShop();
      return;
    }
    if (state.zone === "mine" && x === state.slimeX && y === state.slimeY && state.slimeHp > 0) {
      if (activeTool === "sword") attackSlime();
      else toast("黏團挡住了路，选木剑试试。");
      return;
    }
    if (activeTool === "hoe") {
      tillSoil(x, y);
    } else if (activeTool === "seeds") {
      plantSeed(x, y);
    } else if (activeTool === "water") {
      waterCrop(x, y);
    } else if (activeTool === "sickle") {
      harvestOrForage(x, y);
    } else if (activeTool === "axe") {
      chopTree(x, y);
    } else if (activeTool === "rod") {
      startFishing(x, y);
    } else if (activeTool === "pickaxe") {
      mineRock(x, y);
    } else if (activeTool === "sword") {
      if (state.zone === "mine") attackSlime();
      else toast("木剑在矿洞里更有用。");
    } else if (activeTool === "fertilizer") {
      applyFertilizer(x, y);
    } else if (activeTool === "fence") {
      placeFence(x, y);
    } else if (activeTool === "sprinkler") {
      placeSprinkler(x, y);
    }
  }

  function applyFertilizer(x, y) {
    const plot = getPlot(x, y);
    if (state.zone !== "farm" || !plot || !plot.crop) {
      toast("肥料要用在已经种上作物的地块。");
      return;
    }
    if ((state.inventory.fertilizer || 0) < 1 || plot.fertilized) {
      toast(plot.fertilized ? "这块地已经施过肥了。" : "背包里没有基础肥料。");
      return;
    }
    consumeItem("fertilizer", 1);
    plot.fertilized = true;
    finishAction("施好肥了，作物浇水后会长得更快。");
  }

  function placeFence(x, y) {
    if (state.zone !== "farm" || x < 8 || x > 22 || y < 11 || y > 22) {
      toast("木栅栏只能放在农场里。");
      return;
    }
    const key = targetKey("farm", x, y);
    if ((state.inventory.fence || 0) < 1) {
      toast("背包里没有可以放置的木栅栏。");
      return;
    }
    if ((state.plots[key] && state.plots[key].crop) || state.fences[key] || state.sprinklers[key]) {
      toast("先收好作物或整理已有设施，再放置栅栏。");
      return;
    }
    consumeItem("fence", 1);
    state.fences[key] = true;
    state.quests.firstBuild = true;
    finishAction("木栅栏立好了，也会挡住角色通行。");
  }

  function placeSprinkler(x, y) {
    if (state.zone !== "farm" || x < 8 || x > 22 || y < 11 || y > 22) {
      toast("洒水器只能放在农场里。");
      return;
    }
    const key = targetKey("farm", x, y);
    if ((state.inventory.sprinkler || 0) < 1) {
      toast("背包里没有可以放置的洒水器。");
      return;
    }
    if ((state.plots[key] && state.plots[key].crop) || state.fences[key] || state.sprinklers[key]) {
      toast("先收好作物或整理已有设施，再放置洒水器。");
      return;
    }
    consumeItem("sprinkler", 1);
    state.sprinklers[key] = true;
    state.quests.firstBuild = true;
    finishAction("洒水器安好了，附近的耕地夜里会自动浇水。");
  }

  function eatItem(itemId) {
    const count = state.inventory[itemId] || 0;
    if (!count) return;
    const energyGain = itemId === "meal" ? 36 :
      ["fish", "trout", "carp", "bluefish"].indexOf(itemId) >= 0 ? 28 :
      itemId === "egg" ? 18 : itemId === "berry" ? 9 : 16;
    consumeItem(itemId, 1);
    state.energy = Math.min(100, state.energy + energyGain);
    state.health = Math.min(100, state.health + (["fish", "trout", "carp", "bluefish", "meal"].indexOf(itemId) >= 0 ? 8 : 3));
    finishAction("吃下" + ITEM_DATA[itemId].name + "，体力恢复了。");
  }

  function tillSoil(x, y) {
    if (state.zone !== "farm" || x < 8 || x > 21 || y < 12 || y > 21) {
      toast("锄头只能在农场松软的土地上使用。");
      return;
    }
    const area = [[x, y]];
    if ((state.toolLevels.hoe || 0) >= 2) {
      const across = state.player.facing === "up" || state.player.facing === "down" ? [[x - 1, y], [x + 1, y]] : [[x, y - 1], [x, y + 1]];
      across.forEach(function (tile) { area.push(tile); });
    }
    const work = area.filter(function (tile) {
      const key = targetKey("farm", tile[0], tile[1]);
      const plot = state.plots[key];
      return tile[0] >= 8 && tile[0] <= 21 && tile[1] >= 12 && tile[1] <= 21 &&
        !(plot && plot.tilled && plot.crop);
    });
    if (!work.length) {
      toast("这块地已经种上作物了，换一块空地试试。");
      return;
    }
    const level = state.toolLevels.hoe || 0;
    if (!spend(Math.max(2, 5 - level * 2), Math.max(0, 2 - level))) return;
    work.forEach(function (tile) {
      const key = targetKey("farm", tile[0], tile[1]);
      const plot = state.plots[key] || { tilled: false, watered: false, crop: "", growth: 0 };
      plot.tilled = true;
      state.plots[key] = plot;
    });
    finishAction(work.length > 1 ? "鬆好了三塊土地，可以播種。" : "土地松好了，可以播种。");
  }

  function plantSeed(x, y) {
    const cropId = activeSeed.replace("Seed", "");
    const crop = CROP_DATA[cropId];
    const plot = getPlot(x, y);
    if (state.zone !== "farm" || !plot || !plot.tilled || plot.crop) {
      toast("先选一块已经耕好的空地。");
      return;
    }
    if (quickbarCount(activeSeed) < 1) {
      toast("物品栏里没有这种种子，先在背包里放入物品栏。");
      return;
    }
    if (!cropAllowedNow(cropId)) {
      toast("这种作物不适合当前季节。");
      return;
    }
    if (!spend(10, 2)) return;
    consumeItem(activeSeed, 1);
    plot.crop = cropId;
    plot.growth = 0;
    plot.watered = false;
    state.stats.planted += 1;
    state.quests.firstSeed = true;
    finishAction("种下" + crop.name + "种子。记得浇水！");
  }

  function cropAllowedNow(cropId) {
    return Boolean(CROP_DATA[cropId] && CROP_DATA[cropId].seasons.indexOf(state.season) >= 0);
  }

  function waterCrop(x, y) {
    const plot = getPlot(x, y);
    if (state.zone !== "farm" || !plot || !plot.tilled) {
      toast("水壶要对着耕过的土地使用。");
      return;
    }
    const area = [[x, y]];
    if ((state.toolLevels.water || 0) >= 2) {
      const across = state.player.facing === "up" || state.player.facing === "down" ? [[x - 1, y], [x + 1, y]] : [[x, y - 1], [x, y + 1]];
      across.forEach(function (tile) { area.push(tile); });
    }
    const dryPlots = area.map(function (tile) { return getPlot(tile[0], tile[1]); })
      .filter(function (item) { return item && item.tilled && !item.watered; });
    if (!dryPlots.length) {
      toast("这几块地已经湿润了。");
      return;
    }
    const level = state.toolLevels.water || 0;
    if (!spend(Math.max(2, 5 - level * 2), Math.max(0, 1 - level))) return;
    dryPlots.forEach(function (item) { item.watered = true; });
    finishAction(dryPlots.length > 1 ? "浇好了相邻地块，作物会在夜里慢慢长大。" : "浇好了，作物会在夜里慢慢长大。");
  }

  function harvestOrForage(x, y) {
    const plot = getPlot(x, y);
    if (state.zone === "farm" && plot && plot.crop) {
      const crop = CROP_DATA[plot.crop];
      if (plot.growth < crop.days) {
        toast(crop.name + "还没成熟，再等几天。");
        return;
      }
      if (!spend(5, 1)) return;
      const cropId = plot.crop;
      const yieldCount = crop.yield || 1;
      state.inventory[cropId] = (state.inventory[cropId] || 0) + yieldCount;
      state.stats.harvested += 1;
      state.quests.firstHarvest = true;
      if (crop.repeatDays) {
        plot.growth = Math.max(0, crop.days - crop.repeatDays);
      } else {
        plot.crop = "";
        plot.growth = 0;
      }
      plot.watered = false;
      finishAction("收获了" + crop.name + (yieldCount > 1 ? " ×" + yieldCount : "") + "！");
      return;
    }
    const key = targetKey(state.zone, x, y);
    if (BERRIES[key]) {
      if (state.foraged[key] === state.day) {
        toast("这片灌木今天已经摘过了。");
        return;
      }
      if (!spend(5, 1)) return;
      state.foraged[key] = state.day;
      const amount = 2 + Math.min(2, state.toolLevels.sickle || 0);
      state.inventory.berry += amount;
      finishAction("摘到 " + amount + " 颗野莓。");
      return;
    }
    if (GRASS_PATCHES[key]) {
      if (state.foraged[key] === state.day) {
        toast("这片草丛今天已经整理过了。");
        return;
      }
      if (!spend(4, 1)) return;
      state.foraged[key] = state.day;
      state.inventory.fiber += 2;
      finishAction("清理了河岸野草，收下两份纤维。");
      return;
    }
    toast("镰刀可以收割成熟作物，也能割下河岸的野草。");
  }

  function chopTree(x, y) {
    if (!isTreeCell(state.zone, x, y)) {
      toast("走到树旁边，再用斧头砍一些木材。");
      return;
    }
    const key = targetKey(state.zone, x, y);
    if (state.chopped[key] === state.day) {
      toast("这棵树今天已经修整过了。");
      return;
    }
    if (!spend(8, 3)) return;
    state.chopped[key] = state.day;
    state.inventory.wood += (state.zone === "forest" ? 3 : 2) + (state.toolLevels.axe || 0);
    state.inventory.fiber += 1;
    finishAction("收集了木材和纤维。");
  }

  function startFishing(x, y) {
    if (state.zone !== "forest" || !isWater(x, y)) {
      toast("鱼竿要朝着林河的水面使用。");
      return;
    }
    if (!spend(8, 4)) return;
    toolAnimationUntil = performance.now() + 280;
    openModal(
      "林河垂钓",
      '<div class="dialogue-box"><div class="dialogue-name">水面泛起了细小的波纹</div>' +
      '<p id="fishing-message" class="modal-copy">鱼线落进水里，耐心等一会儿……</p>' +
      '<div id="fishing-meter" class="fishing-meter" aria-label="咬钩时机条"><span id="fish-target"></span><i id="fish-marker"></i></div>' +
      '<div class="fishing-pond" aria-hidden="true"><span class="water-waves"></span><i class="water-ripple"></i><span class="water-waves"></span></div></div>',
      '<button id="catch-fish" class="pixel-button primary-button" type="button" disabled>等待鱼咬钩</button>'
    );
    fishingReady = false;
    const catchButton = document.getElementById("catch-fish");
    fishingTimer = window.setTimeout(function () {
      if (!modalRoot.firstElementChild) return;
      fishingReady = true;
      document.getElementById("fishing-message").textContent = "浮标沉下去了！等鱼标滑进金色水纹，再收线。";
      const target = document.getElementById("fish-target");
      target.style.left = (18 + ((state.day * 11 + state.season * 17) % 64)) + "%";
      document.getElementById("fish-marker").classList.add("moving");
      catchButton.textContent = "收线！";
      catchButton.disabled = false;
    }, 1450);
    catchButton.addEventListener("click", function () {
      if (!fishingReady) return;
      const meter = document.getElementById("fishing-meter").getBoundingClientRect();
      const marker = document.getElementById("fish-marker").getBoundingClientRect();
      const target = document.getElementById("fish-target").getBoundingClientRect();
      const markerCenter = marker.left + marker.width / 2;
      const targetCenter = target.left + target.width / 2;
      if (Math.abs(markerCenter - targetCenter) > meter.width * .1) {
        closeModal();
        finishAction("鱼影突然掉头，挣脱了鱼钩。再试一次吧。");
        return;
      }
      const pool = state.season === 0 ? ["fish", "trout", "fish", "bluefish"] :
        state.season === 1 ? ["bluefish", "carp", "fish", "trout"] :
        state.season === 2 ? ["carp", "trout", "fish", "bluefish"] : ["carp", "fish", "bluefish"];
      const rodLevel = state.toolLevels.rod || 0;
      const rareFish = state.season === 0 ? "trout" : state.season === 1 ? "bluefish" : "carp";
      const rareCatch = rodLevel > 0 && (state.day + state.stats.fishCaught) % (5 - rodLevel) === 0;
      const catchId = rareCatch ? rareFish : pool[(state.day + state.stats.fishCaught) % pool.length];
      state.inventory[catchId] = (state.inventory[catchId] || 0) + 1;
      state.stats.fishCaught += 1;
      state.quests.firstFish = true;
      closeModal();
      finishAction("钓到了" + ITEM_DATA[catchId].name + "！");
    });
  }

  function mineRock(x, y) {
    const key = targetKey(state.zone, x, y);
    if (state.zone !== "mine" || !ROCKS[key]) {
      toast("矿镐可以敲开矿洞里的石块。");
      return;
    }
    if (state.mined[key]) {
      toast("这里已经挖过了，换一块石头试试。");
      return;
    }
    if (!spend(10, 4)) return;
    state.mined[key] = true;
    const resource = ROCKS[key];
    state.inventory[resource] += (resource === "ore" ? 2 : 3) + (state.toolLevels.pickaxe || 0);
    state.inventory.stone += 1;
    finishAction(resource === "ore" ? "敲到了铜矿和石头。" : "敲到几块石头。");
  }

  function attackSlime() {
    if (state.zone !== "mine" || state.slimeHp <= 0) {
      toast("前方没有怪物。");
      return;
    }
    const distance = Math.abs(state.player.x - state.slimeX) + Math.abs(state.player.y - state.slimeY);
    if (distance > 1) {
      toast("靠近黏团后再挥剑，别让它溜走了。");
      return;
    }
    if (!spend(4, 3)) return;
    state.slimeHp = Math.max(0, state.slimeHp - 1 - (state.toolLevels.sword || 0));
    if (state.slimeHp === 0) {
      state.inventory.ore += 1;
      state.coins += 8;
      finishAction("黏团散成了矿粉，留下少量矿石。");
    } else {
      finishAction("木剑击中了黏团！它还剩 " + state.slimeHp + " 点体力。");
    }
  }

  function interactChicken() {
    if (state.animal.eggReady) {
      state.animal.eggReady = false;
      state.inventory.egg += 1;
      state.animal.affection = Math.min(5, state.animal.affection + 1);
      finishAction("收下鸡蛋，也轻轻摸了摸小母鸡。");
      return;
    }
    if (!state.animal.fed && state.inventory.hay > 0) {
      consumeItem("hay", 1);
      state.animal.fed = true;
      state.animal.affection = Math.min(5, state.animal.affection + 1);
      state.quests.firstFed = true;
      finishAction("小母鸡吃得很开心。睡醒后也许会有鸡蛋。");
      return;
    }
    toast(state.animal.fed ? "今天已经喂过小母鸡了。" : "背包里没有干草，去商店买一些吧。");
  }

  function npcAt(zone, x, y) {
    return NPCS.find(function (npc) {
      const position = npcPosition(npc);
      return position && position.zone === zone && position.x === x && position.y === y;
    }) || null;
  }

  function npcPosition(npc) {
    const hour = Math.floor(state.minute / 60);
    const shift = (npc.schedule || []).find(function (part) { return hour >= part.start && hour < part.end; });
    return shift || (npc.schedule ? null : npc);
  }

  function socialDayKey() {
    return state.season + "-" + state.day;
  }

  function openDialogue(npc) {
    const today = socialDayKey();
    const alreadyTalked = state.lastTalkedDay[npc.id] === today;
    const nextFriendship = Math.min(10, (state.friendship[npc.id] || 0) + (alreadyTalked ? 0 : 1));
    state.friendship[npc.id] = nextFriendship;
    if (!alreadyTalked) state.lastTalkedDay[npc.id] = today;
    saveState();
    const line = npc.lines[(state.day + nextFriendship) % npc.lines.length];
    const giftNames = ["turnip", "carrot", "strawberry", "corn", "pumpkin", "berry", "fish", "trout", "carp", "bluefish", "egg", "meal"];
    const gifts = giftNames.filter(function (id) { return (state.inventory[id] || 0) > 0; });
    const giftMarkup = gifts.length
      ? '<div class="gift-actions">' + gifts.map(function (id) {
          return '<button class="gift-button" type="button" data-gift="' + id + '">' +
            itemIconMarkup(id) + ITEM_DATA[id].name + " ×1" +
            '</button>';
        }).join("") + '</div>'
      : '<p class="modal-copy">背包里还没有可以送出的礼物，之后带点农场收获来看看吧。</p>';
    openModal(
      npc.name + " · " + npc.job,
      '<div class="dialogue-box"><div class="dialogue-name">' + npc.name +
      ' · 好感 ' + (state.friendship[npc.id] || 0) + '/10</div><div>' + escapeHtml(line) +
      '</div></div><p class="modal-copy">' + (alreadyTalked ? "今天已经聊过了。" : "聊聊天能增进熟悉；每人每天聊一次会更亲近。") +
      '送出喜欢的礼物，好感会提升更多。' + (nextFriendship >= 5 ? "你们已经成了很要好的朋友。" : "") + '</p>' + giftMarkup,
      '<button class="pixel-button secondary-button" type="button" data-modal-close>聊到这里</button>'
    );
    modalRoot.querySelectorAll("[data-gift]").forEach(function (button) {
      button.addEventListener("click", function () { giveGift(npc, button.dataset.gift); });
    });
  }

  function giveGift(npc, itemId) {
    if (state.lastGiftDay[npc.id] === socialDayKey()) {
      toast("今天已经给" + npc.name + "送过礼物了，明天再带一份心意来吧。");
      return;
    }
    if ((state.inventory[itemId] || 0) < 1) {
      toast("这件物品已经不在背包里了。");
      return;
    }
    consumeItem(itemId, 1);
    state.lastGiftDay[npc.id] = socialDayKey();
    const bonus = itemId === npc.likes ? 3 : 1;
    state.friendship[npc.id] = Math.min(10, (state.friendship[npc.id] || 0) + bonus);
    saveState();
    closeModal();
    renderUI();
    toast(npc.name + "收下了礼物，好感提升 " + bonus + "。");
  }

  function openShop() {
    if (state.zone !== "village") {
      toast("小镇杂货店在柳溪小镇，先从区域栏前往小镇。");
      return;
    }
    if (state.minute < 8 * 60 || state.minute >= 18 * 60) {
      toast("杂货铺每天 08:00 到 18:00 营业，小梅现在不在柜台。");
      return;
    }
    const products = [
      { id: "turnipSeed", amount: 5, description: "春天容易照料，几天就能收获。", price: 8 },
      { id: "carrotSeed", amount: 3, description: "甜甜的胡萝卜，适合春夏种植。", price: 12 },
      { id: "potatoSeed", amount: 2, description: "更慢一些，但收成更值钱。", price: 18 },
      { id: "strawberrySeed", amount: 2, description: "春天的红果子，村里孩子很喜欢。", price: 22 },
      { id: "cornSeed", amount: 2, description: "夏天长势最好，颗粒饱满。", price: 17 },
      { id: "pumpkinSeed", amount: 1, description: "秋天成熟的大南瓜，收成很值钱。", price: 26 },
      { id: "hay", amount: 3, description: "喂给农场的小母鸡。", price: 5 }
    ];
    const upgradeMarkup = Object.keys(state.toolLevels).map(function (toolId) {
      const level = state.toolLevels[toolId] || 0;
      const maxed = level >= 2;
      const coins = 80 + level * 70;
      const ore = 2 + level;
      return '<article class="shop-item"><span class="item-art">' + toolIconMarkup(toolId) + '</span>' +
        '<div><div class="item-title">' + TOOLS[toolId].name + ' · Lv.' + level + '</div>' +
        '<div class="item-description">' + toolUpgradeDescription(toolId) + '</div>' +
        '<div class="item-price">' + coinIconMarkup() + coins + ' 金币 · 铜矿 ' + ore + '</div></div>' +
        '<button class="tiny-button" type="button" data-upgrade="' + toolId + '" ' +
        (maxed || state.coins < coins || state.inventory.ore < ore ? 'disabled' : '') + '>' +
        (maxed ? '已满级' : '升级') + '</button></article>';
    }).join("");
    openModal(
      "小梅的杂货铺",
      '<p class="modal-copy">“想要什么尽管挑，种子放在最靠近窗户的木架上。”</p>' +
      '<div class="shop-grid">' + products.map(function (item) {
        return '<article class="shop-item"><span class="item-art">' + itemIconMarkup(item.id) + '</span>' +
          '<div><div class="item-title">' + ITEM_DATA[item.id].name + ' ×' + item.amount + '</div>' +
          '<div class="item-description">' + item.description + '</div><div class="item-price">' + coinIconMarkup() +
          item.price + ' 金币 / 组</div></div>' +
          '<button class="tiny-button" type="button" data-buy="' + item.id + '" data-amount="' +
          item.amount + '" data-price="' + item.price + '">买一组</button></article>';
      }).join("") + '</div>' +
      '<h3 class="section-heading">工具升级</h3><p class="modal-copy">升级后会让对应工作更省力，最高可升到 Lv.2。</p>' +
      '<div class="shop-grid">' + upgradeMarkup + '</div>',
      '<span class="modal-copy">钱包里有 ' + coinIconMarkup() + state.coins + ' 金币</span>'
    );
    modalRoot.querySelectorAll("[data-buy]").forEach(function (button) {
      button.addEventListener("click", function () {
        buyItem(button.dataset.buy, Number(button.dataset.amount), Number(button.dataset.price));
      });
    });
    modalRoot.querySelectorAll("[data-upgrade]").forEach(function (button) {
      button.addEventListener("click", function () { upgradeTool(button.dataset.upgrade); });
    });
  }

  function toolUpgradeDescription(toolId) {
    const descriptions = {
      hoe: "开垦更省力，升到 Lv.2 可耕开周围一排土地。",
      water: "每次少耗体力，升到 Lv.2 可浇灌相邻地块。",
      axe: "每次砍树多得到木材。",
      pickaxe: "每次敲石多得到矿物。",
      rod: "更容易钓到稀有鱼。",
      sickle: "采集野莓时额外收获。",
      sword: "每次挥击对矿洞黏团造成更多伤害。"
    };
    return descriptions[toolId] || "让日常工作更有效率。";
  }

  function upgradeTool(toolId) {
    const level = state.toolLevels[toolId] || 0;
    if (level >= 2) return;
    const coins = 80 + level * 70;
    const ore = 2 + level;
    if (state.coins < coins || state.inventory.ore < ore) {
      toast("还需要 " + coins + " 金币和 " + ore + " 份铜矿。可以先去矿洞收集材料。");
      return;
    }
    state.coins -= coins;
    consumeItem("ore", ore);
    state.toolLevels[toolId] = level + 1;
    saveState();
    renderUI();
    toast(TOOLS[toolId].name + "升到了 Lv." + state.toolLevels[toolId] + "。");
    openShop();
  }

  function buyItem(itemId, amount, price) {
    if (state.coins < price) {
      toast("金币不够，先卖些农产品吧。");
      return;
    }
    state.coins -= price;
    state.inventory[itemId] = (state.inventory[itemId] || 0) + amount;
    saveState();
    renderUI();
    toast("买到了" + ITEM_DATA[itemId].name + " ×" + amount + "。");
    openShop();
  }

  function openShipping() {
    if (state.zone !== "farm") {
      toast("出货箱在农场小屋旁边。");
      return;
    }
    const sellable = ["turnip", "carrot", "potato", "strawberry", "corn", "pumpkin", "berry", "fish", "trout", "carp", "bluefish", "egg", "meal"];
    const rows = sellable.filter(function (id) { return (state.inventory[id] || 0) > 0; });
    const body = rows.length
      ? '<p class="modal-copy">放进木箱的物品会在睡觉时统一出售。</p><div class="shop-grid">' +
        rows.map(function (id) {
        return '<article class="shop-item"><span class="item-art">' + itemIconMarkup(id) + '</span>' +
            '<div><div class="item-title">' + ITEM_DATA[id].name + ' ×' + state.inventory[id] +
            '</div><div class="item-description">预计收入 ' + coinIconMarkup() +
            (state.inventory[id] * ITEM_DATA[id].price) + '</div></div>' +
            '<button class="tiny-button" data-ship="' + id + '" type="button">放入</button></article>';
        }).join("") + '</div>'
      : '<div class="dialogue-box">背包里还没有可以出售的收获。把作物装进来，晚上就能收到金币。</div>';
    openModal(
      "农场出货箱",
      body,
      '<button class="pixel-button secondary-button" type="button" data-modal-close>稍后再说</button>' +
      (rows.length ? '<button class="pixel-button primary-button" type="button" data-ship-all>全部放入</button>' : '')
    );
    modalRoot.querySelectorAll("[data-ship]").forEach(function (button) {
      button.addEventListener("click", function () { moveToShipping(button.dataset.ship); openShipping(); });
    });
    const allButton = modalRoot.querySelector("[data-ship-all]");
    if (allButton) allButton.addEventListener("click", function () {
      rows.forEach(moveToShipping);
      openShipping();
      toast("收获已经放进出货箱。");
    });
  }

  function openBackpack() {
    normalizeQuickbar();
    const quickbarIds = quickbarItemIds();
    const bagIds = INVENTORY_ORDER.filter(function (id) { return backpackCount(id) > 0; });
    const transferButton = function (itemId, direction) {
      const item = ITEM_DATA[itemId];
      const count = direction === "to-bag" ? quickbarCount(itemId) : backpackCount(itemId);
      const isNewQuickbarSlot = direction === "to-quickbar" && quickbarCount(itemId) === 0;
      const full = isNewQuickbarSlot && quickbarIds.length >= 8;
      const label = direction === "to-bag" ? "收进背包" : "放入物品栏";
      return '<button class="backpack-transfer" type="button" data-transfer-item="' + itemId + '" data-transfer-direction="' +
        direction + '" aria-label="' + label + item.name + '，数量 ' + count + '" ' + (full ? 'disabled title="物品栏最多放 8 种物品"' : '') + '>' +
        '<span class="backpack-transfer-icon">' + itemIconMarkup(itemId) + '</span><span class="backpack-transfer-copy"><b>' +
        item.name + '</b><small>×' + count + '</small></span><span class="backpack-transfer-arrow">' +
        (direction === "to-bag" ? "↓" : "↑") + '</span></button>';
    };
    const quickbarMarkup = quickbarIds.length
      ? quickbarIds.map(function (id) { return transferButton(id, "to-bag"); }).join("")
      : '<p class="backpack-empty">物品栏是空的，从背包里选些物品放进来。</p>';
    const bagMarkup = bagIds.length
      ? bagIds.map(function (id) { return transferButton(id, "to-quickbar"); }).join("")
      : '<p class="backpack-empty">背包暂时是空的。物品栏里的物品可以收进来。</p>';
    const body = '<p class="modal-copy">点击物品可移动整组。物品栏最多放 8 种物品；种子、食物和制作材料都可以放入。</p>' +
      '<h3 class="section-heading backpack-heading">物品栏 <small>' + quickbarIds.length + ' / 8 格</small></h3>' +
      '<div class="backpack-transfer-list">' + quickbarMarkup + '</div>' +
      '<h3 class="section-heading backpack-heading">背包 <small>' + bagIds.length + ' 种</small></h3>' +
      '<div class="backpack-transfer-list">' + bagMarkup + '</div>';
    openModal("背包整理", body, '<button class="pixel-button secondary-button" type="button" data-modal-close>收好</button>');
    modalRoot.querySelectorAll("[data-transfer-item]").forEach(function (button) {
      button.addEventListener("click", function () {
        moveInventoryItem(button.dataset.transferItem, button.dataset.transferDirection);
      });
    });
  }

  function moveInventoryItem(itemId, direction) {
    if (direction === "to-bag") {
      const count = quickbarCount(itemId);
      if (!count) return;
      delete state.quickbar[itemId];
    } else if (direction === "to-quickbar") {
      const count = backpackCount(itemId);
      if (count < 1) return;
      if (quickbarCount(itemId) < 1 && quickbarItemIds().length >= 8) {
        toast("物品栏最多放 8 种物品，先收回一格再放入。");
        return;
      }
      state.quickbar[itemId] = quickbarCount(itemId) + count;
    } else {
      return;
    }
    saveState();
    renderUI();
    openBackpack();
  }

  function openStorage() {
    if (state.zone !== "farm") {
      toast("储物箱在农场小屋旁边。");
      return;
    }
    const ids = INVENTORY_ORDER.filter(function (id) {
      return (state.inventory[id] || 0) > 0 || (state.storage[id] || 0) > 0;
    });
    const body = ids.length
      ? '<p class="modal-copy">把暂时用不到的东西收好，空出背包位置。种子、材料和收获都可以存取。</p>' +
        '<div class="shop-grid">' + ids.map(function (id) {
          return '<article class="shop-item storage-item"><span class="item-art">' + itemIconMarkup(id) + '</span>' +
            '<div><div class="item-title">' + ITEM_DATA[id].name + '</div><div class="item-description">随身 ' +
            (state.inventory[id] || 0) + ' · 箱中 ' + (state.storage[id] || 0) + '</div></div>' +
            '<div class="storage-actions"><button class="tiny-button" type="button" data-storage-put="' + id + '" ' +
            (!(state.inventory[id] || 0) ? 'disabled' : '') + '>存一件</button><button class="tiny-button" type="button" data-storage-take="' + id + '" ' +
            (!(state.storage[id] || 0) ? 'disabled' : '') + '>取一件</button></div></article>';
        }).join("") + '</div>'
      : '<div class="dialogue-box">储物箱和背包都空着。先从农场、森林或矿洞带些东西回来吧。</div>';
    openModal(
      "农舍储物箱",
      body,
      '<button class="pixel-button secondary-button" type="button" data-modal-close>合上箱子</button>' +
      (ids.length ? '<button class="pixel-button secondary-button" type="button" data-storage-all-put>全部存入</button><button class="pixel-button primary-button" type="button" data-storage-all-take>全部取出</button>' : '')
    );
    modalRoot.querySelectorAll("[data-storage-put]").forEach(function (button) {
      button.addEventListener("click", function () { transferStorage(button.dataset.storagePut, 1); openStorage(); });
    });
    modalRoot.querySelectorAll("[data-storage-take]").forEach(function (button) {
      button.addEventListener("click", function () { transferStorage(button.dataset.storageTake, -1); openStorage(); });
    });
    const putAll = modalRoot.querySelector("[data-storage-all-put]");
    const takeAll = modalRoot.querySelector("[data-storage-all-take]");
    if (putAll) putAll.addEventListener("click", function () {
      INVENTORY_ORDER.forEach(function (id) { transferStorage(id, (state.inventory[id] || 0)); });
      openStorage();
      toast("背包物品都收进箱子了。");
    });
    if (takeAll) takeAll.addEventListener("click", function () {
      INVENTORY_ORDER.forEach(function (id) { transferStorage(id, -(state.storage[id] || 0)); });
      openStorage();
      toast("箱中的物品都放回背包了。");
    });
  }

  function transferStorage(itemId, amount) {
    if (amount > 0) {
      const moved = Math.min(amount, state.inventory[itemId] || 0);
      consumeItem(itemId, moved);
      state.storage[itemId] = (state.storage[itemId] || 0) + moved;
    } else if (amount < 0) {
      const moved = Math.min(-amount, state.storage[itemId] || 0);
      state.storage[itemId] -= moved;
      state.inventory[itemId] = (state.inventory[itemId] || 0) + moved;
    }
    saveState();
    renderUI();
  }

  function moveToShipping(itemId) {
    const count = state.inventory[itemId] || 0;
    if (!count) return;
    consumeItem(itemId, count);
    state.shipping[itemId] = (state.shipping[itemId] || 0) + count;
    saveState();
    renderUI();
  }

  function openCraft() {
    const recipes = [
      { id: "fertilizer", name: "基础肥料", icon: "fertilizer", cost: { berry: 1, fiber: 2 }, description: "撒在空地上，让作物更有精神。" },
      { id: "fence", name: "木栅栏", icon: "fence", cost: { wood: 4 }, description: "给农场添一段结实的小围栏。" },
      { id: "sprinkler", name: "洒水器", icon: "sprinkler", cost: { wood: 3, ore: 2 }, description: "放在耕地旁，过夜时自动浇水。" },
      { id: "meal", name: "蔬菜炖汤", icon: "meal", cost: { carrot: 1, berry: 1 }, description: "用农场和森林的收获煮一碗热汤。" }
    ];
    openModal(
      "木工台 · 简单制作",
      '<p class="modal-copy">先收集材料，再做一件能帮上忙的小东西。</p>' +
      '<div class="recipe-list">' + recipes.map(function (recipe) {
        const cost = Object.keys(recipe.cost).map(function (id) {
          return ITEM_DATA[id].name + " " + recipe.cost[id];
        }).join(" · ");
        return '<article class="recipe-item"><span class="item-art">' + itemIconMarkup(recipe.id) + '</span>' +
          '<div><div class="item-title">' + recipe.name + '</div><div class="item-description">' +
          recipe.description + '</div><div class="item-price">材料：' + cost + '</div></div>' +
          '<button class="tiny-button" type="button" data-craft="' + recipe.id + '">制作</button></article>';
      }).join("") + '</div>',
      '<button class="pixel-button secondary-button" type="button" data-modal-close>收起木工台</button>'
    );
    modalRoot.querySelectorAll("[data-craft]").forEach(function (button) {
      button.addEventListener("click", function () { craftItem(button.dataset.craft); });
    });
  }

  function craftItem(id) {
    const recipes = {
      fertilizer: { cost: { berry: 1, fiber: 2 }, label: "基础肥料" },
      fence: { cost: { wood: 4 }, label: "木栅栏" },
      sprinkler: { cost: { wood: 3, ore: 2 }, label: "洒水器" },
      meal: { cost: { carrot: 1, berry: 1 }, label: "蔬菜炖汤" }
    };
    const recipe = recipes[id];
    if (!recipe) return;
    const missing = Object.keys(recipe.cost).find(function (key) {
      return (state.inventory[key] || 0) < recipe.cost[key];
    });
    if (missing) {
      toast("材料还不够，去森林或矿洞找找吧。");
      return;
    }
    Object.keys(recipe.cost).forEach(function (key) { consumeItem(key, recipe.cost[key]); });
    state.inventory[id] = (state.inventory[id] || 0) + 1;
    saveState();
    renderUI();
    toast("做好了" + recipe.label + "。");
    openCraft();
  }

  function openQuests() {
    const quests = QUEST_LIST;
    openModal(
      "农场日记 · 小小目标",
      '<p class="modal-copy">没有赶路的期限，做完一件小事也值得记下来。</p>' +
      '<div class="recipe-list">' + quests.map(function (quest) {
        const complete = Boolean(state.quests[quest.key]);
        const claimed = Boolean(state.quests.claimed[quest.key]);
        return '<article class="quest-item"><span class="item-art">' + (complete ? '<span class="quest-check">✓</span>' : '<span class="quest-empty"></span>') + '</span>' +
          '<div><div class="item-title">' + quest.title + '</div><div class="item-description">' +
          quest.detail + '</div><div class="item-price">' + (claimed ? "奖励已领取" : complete ? "已经完成 · " + quest.reward + " 金币" : "慢慢来就好 · 奖励 " + quest.reward + " 金币") +
          '</div></div>' + (complete && !claimed
            ? '<button class="tiny-button" type="button" data-claim-quest="' + quest.key + '">领取奖励</button>'
            : '<span class="quest-mark">' + (claimed ? "已领取" : complete ? '<span class="quest-check">✓</span>' : '<span class="quest-empty"></span>') + '</span>') + '</article>';
      }).join("") + '</div>',
      '<button class="pixel-button secondary-button" type="button" data-modal-close>合上日记</button>'
    );
    modalRoot.querySelectorAll("[data-claim-quest]").forEach(function (button) {
      button.addEventListener("click", function () { claimQuest(button.dataset.claimQuest); });
    });
  }

  function openSettings() {
    openModal(
      "晴风谷 · 声音设置",
      '<p class="modal-copy">每个地方都有一段轻柔的原创旋律，也可以调节整体音量。</p>' +
      '<label class="setting-row"><span><strong>环境音乐与操作音效</strong><small>农场、小镇、林河与矿洞会使用不同旋律</small></span>' +
      '<input id="audio-enabled" type="checkbox" ' + (state.settings.audio ? "checked" : "") + '></label>' +
      '<label class="setting-volume" for="audio-volume"><span>音量 <b id="audio-volume-value">' + Math.round(state.settings.volume * 100) + '%</b></span>' +
      '<input id="audio-volume" type="range" min="0" max="100" step="1" value="' + Math.round(state.settings.volume * 100) + '"></label>',
      '<button class="pixel-button secondary-button" type="button" data-modal-close>保存并返回</button>'
    );
    const enabled = document.getElementById("audio-enabled");
    const volume = document.getElementById("audio-volume");
    enabled.addEventListener("change", function () {
      state.settings.audio = enabled.checked;
      if (enabled.checked) playSound("action");
      renderAudioButton();
      saveState();
    });
    volume.addEventListener("input", function () {
      state.settings.volume = Number(volume.value) / 100;
      document.getElementById("audio-volume-value").textContent = volume.value + "%";
      saveState();
    });
  }

  function claimQuest(key) {
    const quest = QUEST_LIST.find(function (item) { return item.key === key; });
    if (!quest || !state.quests[key] || state.quests.claimed[key]) return;
    state.quests.claimed[key] = true;
    state.coins += quest.reward;
    saveState();
    renderUI();
    openQuests();
    toast("领到了 " + quest.reward + " 金币奖励。");
  }

  function endDay() {
    if (!state) return;
    if (state.minute < 18 * 60) {
      toast("天还亮着呢，等傍晚再回农舍休息吧。");
      return;
    }
    if (state.zone !== "farm") {
      toast("天色晚了，先回到农场，再走到农舍门前睡觉。");
      return;
    }
    if (Math.abs(state.player.x - 15) + Math.abs(state.player.y - 7) > 1) {
      toast("天色晚了，回到农舍门前再睡觉吧。");
      walkTo(15, 7);
      return;
    }
    const sellPrices = ITEM_DATA;
    let earnings = 0;
    Object.keys(state.shipping).forEach(function (id) {
      const count = state.shipping[id] || 0;
      earnings += count * (sellPrices[id] ? sellPrices[id].price : 0);
      state.shipped += count;
    });
    state.coins += earnings;
    state.shipping = {};
    if (earnings > 0) state.quests.firstSale = true;
    const raining = weatherFor(state.day, state.season) === "rain";
    Object.keys(state.plots).forEach(function (key) {
      const plot = state.plots[key];
      const parts = key.split("-");
      const px = Number(parts[1]);
      const py = Number(parts[2]);
      const sprinklerCovers = Object.keys(state.sprinklers).some(function (sprinklerKey) {
        const sprinklerParts = sprinklerKey.split("-");
        return sprinklerParts[0] === parts[0] &&
          Math.abs(Number(sprinklerParts[1]) - px) + Math.abs(Number(sprinklerParts[2]) - py) <= 3;
      });
      if (plot.crop && (plot.watered || raining || sprinklerCovers)) {
        const crop = CROP_DATA[plot.crop];
        plot.growth = Math.min(crop.days, plot.growth + (plot.fertilized ? 2 : 1));
      }
      plot.watered = false;
      plot.fertilized = false;
    });
    if (state.animal.fed) state.animal.eggReady = true;
    state.animal.fed = false;
    state.day += 1;
    let newYear = false;
    if (state.day > 28) {
      state.day = 1;
      newYear = state.season === 3;
      state.season = (state.season + 1) % 4;
    }
    if (newYear) {
      state.lastTalkedDay = {};
      state.lastGiftDay = {};
    }
    let withered = 0;
    Object.keys(state.plots).forEach(function (key) {
      const plot = state.plots[key];
      if (plot.crop && !cropAllowedNow(plot.crop)) {
        plot.crop = "";
        plot.growth = 0;
        plot.watered = false;
        withered += 1;
      }
    });
    state.minute = 360;
    state.energy = 100;
    state.health = Math.min(100, state.health + 20);
    state.foraged = {};
    state.chopped = {};
    state.zone = "farm";
    state.player = { x: 14, y: 17, facing: "down" };
    if (state.day >= 3) state.unlocked.mine = true;
    state.slimeHp = 3;
    state.slimeX = 13;
    state.slimeY = 12;
    saveState();
    renderUI();
    if (withered) toast("新季节开始了，" + withered + " 株不合时令的作物枯萎了。");
    else if (earnings) toast("新的一天开始了，出货收入 " + earnings + " 金币已结算。");
    else toast("新的一天开始了，体力也恢复好了。");
  }

  function goToZone(zone, fromPortal) {
    if (!state || !MAPS[zone]) return;
    if (zone === "mine" && !state.unlocked.mine) {
      toast("完成几天农场生活后，森林里的矿洞就会开放。");
      return;
    }
    if (zone === state.zone) return;
    const previous = state.zone;
    state.zone = zone;
    const positions = {
      farm: { x: fromPortal && previous === "village" ? 34 : 14, y: 17, facing: "down" },
      village: { x: fromPortal && previous === "farm" ? 1 : 18, y: 14, facing: "down" },
      forest: { x: fromPortal && previous === "village" ? 1 : 15, y: 14, facing: "down" },
      mine: { x: 4, y: 18, facing: "right" }
    };
    state.player = positions[zone];
    if (fromPortal) {
      if (previous === "farm" && zone === "village") state.player = { x: 1, y: 13, facing: "right" };
      if (previous === "village" && zone === "farm") state.player = { x: 34, y: 13, facing: "left" };
      if (previous === "village" && zone === "forest") state.player = { x: 1, y: 13, facing: "right" };
      if (previous === "forest" && zone === "village") state.player = { x: 34, y: 13, facing: "left" };
      if (previous === "forest" && zone === "mine") state.player = { x: 3, y: 18, facing: "right" };
      if (previous === "mine" && zone === "forest") state.player = { x: 31, y: 17, facing: "left" };
    }
    saveState();
    renderUI();
  }

  function movePlayer(dx, dy) {
    if (!state || modalRoot.firstElementChild) return;
    state.player.facing = dx < 0 ? "left" : dx > 0 ? "right" : dy < 0 ? "up" : "down";
    const nx = state.player.x + dx;
    const ny = state.player.y + dy;
    if (portalAt(nx, ny)) {
      const portal = portalAt(nx, ny);
      goToZone(portal.zone, true);
      return;
    }
    if (isSolid(state.zone, nx, ny)) {
      drawNow();
      return;
    }
    state.player.x = nx;
    state.player.y = ny;
    walkingAnimationUntil = performance.now() + 170;
    state.stats.steps += 1;
    if (state.stats.steps % 5 === 0) {
      state.minute = Math.min(22 * 60, state.minute + 5);
      saveState();
      renderStatus();
    }
    drawNow();
  }

  function portalAt(x, y) {
    if (state.zone === "farm" && x >= 35 && y >= 12 && y <= 14) return { zone: "village" };
    if (state.zone === "village" && x <= 0 && y >= 12 && y <= 14) return { zone: "farm" };
    if (state.zone === "village" && x >= 35 && y >= 12 && y <= 14) return { zone: "forest" };
    if (state.zone === "forest" && x <= 0 && y >= 12 && y <= 14) return { zone: "village" };
    if (state.zone === "forest" && x >= 30 && x <= 32 && y >= 16 && y <= 18) {
      if (state.unlocked.mine) return { zone: "mine" };
      return null;
    }
    if (state.zone === "mine" && x >= 25 && y >= 18) return { zone: "forest" };
    return null;
  }

  function findPath(targetX, targetY) {
    const start = { x: state.player.x, y: state.player.y };
    const options = [{ x: targetX, y: targetY }];
    if (isSolid(state.zone, targetX, targetY)) {
      options.push(
        { x: targetX - 1, y: targetY }, { x: targetX + 1, y: targetY },
        { x: targetX, y: targetY - 1 }, { x: targetX, y: targetY + 1 }
      );
    }
    const destination = options.find(function (spot) {
      return !isSolid(state.zone, spot.x, spot.y) &&
        spot.x >= 0 && spot.y >= 0 && spot.x < MAPS[state.zone].width && spot.y < MAPS[state.zone].height;
    });
    if (!destination) return [];
    const queue = [start];
    const cameFrom = {};
    const startKey = start.x + "," + start.y;
    cameFrom[startKey] = null;
    const directions = [[1, 0], [-1, 0], [0, 1], [0, -1]];
    let found = false;
    while (queue.length && queue.length < 1600) {
      const current = queue.shift();
      if (current.x === destination.x && current.y === destination.y) {
        found = true;
        break;
      }
      directions.forEach(function (direction) {
        const nx = current.x + direction[0];
        const ny = current.y + direction[1];
        const key = nx + "," + ny;
        if (cameFrom[key] !== undefined || isSolid(state.zone, nx, ny) ||
            nx < 0 || ny < 0 || nx >= MAPS[state.zone].width || ny >= MAPS[state.zone].height) return;
        cameFrom[key] = current.x + "," + current.y;
        queue.push({ x: nx, y: ny });
      });
    }
    if (!found) return [];
    const route = [];
    let key = destination.x + "," + destination.y;
    while (key !== startKey) {
      const parts = key.split(",");
      route.push({ x: Number(parts[0]), y: Number(parts[1]) });
      key = cameFrom[key];
      if (key == null) return [];
    }
    return route.reverse();
  }

  function walkTo(x, y) {
    clearInterval(pathTimer);
    walkInteraction = { zone: state.zone, x: x, y: y };
    pathSteps = findPath(x, y);
    if (!pathSteps.length) {
      walkInteraction = null;
      return;
    }
    const startZone = state.zone;
    pathTimer = window.setInterval(function () {
      if (!pathSteps.length || !state || modalRoot.firstElementChild) {
        clearInterval(pathTimer);
        walkInteraction = null;
        return;
      }
      const next = pathSteps.shift();
      movePlayer(next.x - state.player.x, next.y - state.player.y);
      if (state.zone !== startZone) {
        clearInterval(pathTimer);
        walkInteraction = null;
        return;
      }
      if (!pathSteps.length) {
        clearInterval(pathTimer);
        const target = walkInteraction;
        walkInteraction = null;
        if (target && target.zone === state.zone && Math.abs(target.x - state.player.x) + Math.abs(target.y - state.player.y) <= 2) {
          if (target.x !== state.player.x) state.player.facing = target.x < state.player.x ? "left" : "right";
          else if (target.y !== state.player.y) state.player.facing = target.y < state.player.y ? "up" : "down";
          interactAt(target.x, target.y);
          drawNow();
        }
      }
    }, 135);
  }

  function isTreeCell(zone, x, y) {
    return (TREES[zone] || []).some(function (tree) {
      return Math.abs(tree[0] - x) <= 1 && Math.abs(tree[1] - y) <= 1;
    });
  }

  function isWater(x, y) {
    if (state.zone === "farm") return x >= 24 && x <= 29 && y >= 4 && y <= 8;
    if (state.zone === "forest") return x >= 22 && x <= 30 && y >= 5 && y <= 10;
    return false;
  }

  function terrainType(zone, x, y) {
    if (zone === "mine") return "stone";
    if (isWaterForZone(zone, x, y)) return "water";
    if (zone === "farm") {
      if ((y === 13 && x >= 18) || (x === 17 && y >= 7) || (y === 20 && x >= 16 && x <= 23)) return "path";
      if (x >= 9 && x <= 21 && y >= 13 && y <= 20) return "field";
      return "grass";
    }
    if (zone === "village") {
      if ((x >= 15 && x <= 19) || (y >= 13 && y <= 15)) return "path";
      if (x >= 11 && x <= 23 && y >= 10 && y <= 17) return "plaza";
      return "grass";
    }
    if (zone === "forest") {
      if (y === 13 && x > 5 && x < 32) return "path";
      if ((x >= 23 && x <= 30 && y >= 5 && y <= 10)) return "bank";
      return "grass";
    }
    return "grass";
  }

  function isWaterForZone(zone, x, y) {
    return (zone === "farm" && x >= 24 && x <= 29 && y >= 4 && y <= 8) ||
      (zone === "forest" && x >= 22 && x <= 30 && y >= 5 && y <= 10);
  }

  function isSolid(zone, x, y) {
    const map = MAPS[zone];
    if (!map || x < 0 || y < 0 || x >= map.width || y >= map.height) return true;
    if (isWaterForZone(zone, x, y)) return true;
    if (zone === "farm" && rectContains(x, y, 12, 3, 7, 4) && !(x === 15 && y === 7)) return true;
    if (zone === "village" && rectContains(x, y, 11, 5, 7, 4) && !(x === 14 && y === 9)) return true;
    if (zone === "village" && rectContains(x, y, 26, 5, 4, 3)) return true;
    if (zone === "farm" && isTreeCell(zone, x, y)) return true;
    if (zone === "farm" && x === 22 && y === 17) return true;
    if (zone === "village" && isTreeCell(zone, x, y)) return true;
    if (zone === "forest" && isTreeCell(zone, x, y)) return true;
    if (zone === "farm" && state.fences[targetKey(zone, x, y)]) return true;
    if (zone === "mine" && (ROCKS[targetKey(zone, x, y)] && !state.mined[targetKey(zone, x, y)])) return true;
    if (zone === "mine" && state.slimeHp > 0 && x === state.slimeX && y === state.slimeY) return true;
    if (zone === "mine" && x <= 0) return true;
    return false;
  }

  function rectContains(x, y, rx, ry, rw, rh) {
    return x >= rx && x < rx + rw && y >= ry && y < ry + rh;
  }

  function resizeCanvas() {
    if (!canvas || gameScreen.hidden) return;
    const rect = canvas.getBoundingClientRect();
    if (rect.width < 1 || rect.height < 1) return;
    pixelRatio = Math.max(1, Math.min(2, window.devicePixelRatio || 1));
    canvasWidth = rect.width;
    canvasHeight = rect.height;
    canvas.width = Math.floor(canvasWidth * pixelRatio);
    canvas.height = Math.floor(canvasHeight * pixelRatio);
    ctx.setTransform(pixelRatio, 0, 0, pixelRatio, 0, 0);
    ctx.imageSmoothingEnabled = false;
    drawNow();
  }

  function frame(time) {
    animationFrame = requestAnimationFrame(frame);
    if (time - lastFrameTime < 33) return;
    lastFrameTime = time;
    tickMine(time);
    drawWorld(time);
  }

  function tickMine(time) {
    if (!state || state.zone !== "mine" || state.slimeHp <= 0 || time - lastSlimeMove < 820) return;
    lastSlimeMove = time;
    const dx = state.player.x - state.slimeX;
    const dy = state.player.y - state.slimeY;
    const distance = Math.abs(dx) + Math.abs(dy);
    if (distance <= 1) {
      if (time - lastSlimeHit > 1450) {
        lastSlimeHit = time;
        state.health = Math.max(0, state.health - 8);
        playSound("hurt");
        renderStatus();
        if (state.health <= 0) {
          state.coins = Math.max(0, state.coins - 18);
          state.health = 55;
          state.energy = 50;
          state.zone = "farm";
          state.player = { x: 14, y: 17, facing: "down" };
          state.slimeHp = 3;
          state.slimeX = 13;
          state.slimeY = 12;
          saveState();
          renderUI();
          toast("你在矿洞里累倒了，林婶把你送回农场。休息一下再出发吧。");
          return;
        }
        saveState();
        toast("黏团撞了过来，生命减少了。拉开距离再找机会挥剑！");
      }
      return;
    }
    if (distance > 8) return;
    const candidates = Math.abs(dx) >= Math.abs(dy)
      ? [[state.slimeX + Math.sign(dx), state.slimeY], [state.slimeX, state.slimeY + Math.sign(dy)]]
      : [[state.slimeX, state.slimeY + Math.sign(dy)], [state.slimeX + Math.sign(dx), state.slimeY]];
    const next = candidates.find(function (tile) {
      return !(tile[0] === state.player.x && tile[1] === state.player.y) && !isSolid("mine", tile[0], tile[1]);
    });
    if (next) {
      state.slimeX = next[0];
      state.slimeY = next[1];
      saveState();
    }
  }

  function drawNow() {
    if (!gameScreen.hidden && ctx && state) drawWorld(performance.now());
  }

  function drawSceneUiSprite(name, x, y, width, height) {
    const sprite = sceneUiSprites[name];
    if (!sprite || !sprite.complete || sprite.naturalWidth < 1) return false;
    ctx.drawImage(sprite, x, y, width, height);
    return true;
  }

  function hashNoise(x, y, salt) {
    const n = Math.sin(x * 127.1 + y * 311.7 + salt * 74.7) * 43758.5453;
    return n - Math.floor(n);
  }

  function palette() {
    const palettes = [
      { grass: "#88a95f", light: "#a4bd70", dark: "#759653", path: "#c9ad77", pathDark: "#b29361", water: "#71b3b0", waterLight: "#a5d4c1" },
      { grass: "#8eae57", light: "#b1c76c", dark: "#73964b", path: "#d2b77d", pathDark: "#b7965e", water: "#65aead", waterLight: "#98d1c1" },
      { grass: "#b28b59", light: "#c6a571", dark: "#917448", path: "#d5bd90", pathDark: "#b7a072", water: "#6fa7a5", waterLight: "#a2c8b4" },
      { grass: "#d6d2b0", light: "#e9e2c8", dark: "#b9c5a4", path: "#d2c8ad", pathDark: "#b6ad98", water: "#84b9ba", waterLight: "#c0dddd" }
    ];
    return palettes[state.season] || palettes[0];
  }

  function drawMiniMap() {
    if (!state || !miniMapCtx || !miniMapCanvas) return;
    const map = MAPS[state.zone];
    const player = state.player;
    const key = [state.zone, state.season, player.x, player.y].join(":");
    if (key === miniMapKey) return;
    miniMapKey = key;

    const width = miniMapCanvas.width;
    const height = miniMapCanvas.height;
    const tileSize = Math.min((width - 10) / map.width, (height - 10) / map.height);
    const mapWidth = tileSize * map.width;
    const mapHeight = tileSize * map.height;
    const originX = (width - mapWidth) / 2;
    const originY = (height - mapHeight) / 2;
    const terrainColors = {
      grass: state.season === 3 ? "#becbb0" : state.season === 2 ? "#aa8a54" : "#719653",
      field: "#a67a50", path: "#c8ad75", plaza: "#d0b77c", water: "#579b98",
      bank: "#a2b66d", stone: "#676d68"
    };
    miniMapCtx.imageSmoothingEnabled = false;
    miniMapCtx.clearRect(0, 0, width, height);
    miniMapCtx.fillStyle = "#324b3b";
    miniMapCtx.fillRect(0, 0, width, height);
    for (let y = 0; y < map.height; y += 1) {
      for (let x = 0; x < map.width; x += 1) {
        const kind = terrainType(state.zone, x, y);
        miniMapCtx.fillStyle = terrainColors[kind] || terrainColors.grass;
        miniMapCtx.fillRect(originX + x * tileSize, originY + y * tileSize, Math.ceil(tileSize), Math.ceil(tileSize));
      }
    }

    function building(x, y, w, h, roof, wall) {
      miniMapCtx.fillStyle = roof;
      miniMapCtx.fillRect(originX + x * tileSize, originY + y * tileSize, w * tileSize, Math.max(2, tileSize * .75));
      miniMapCtx.fillStyle = wall;
      miniMapCtx.fillRect(originX + x * tileSize + tileSize * .2, originY + y * tileSize + tileSize * .75,
        (w - .4) * tileSize, Math.max(2, (h - .75) * tileSize));
    }
    if (state.zone === "farm") building(12, 3, 7, 5, "#9e5d3d", "#ddbd7c");
    if (state.zone === "village") {
      building(11, 5, 7, 4, "#ad6449", "#e1c282");
      building(26, 5, 4, 3, "#6f725a", "#d4b578");
    }
    if (state.zone === "forest") {
      miniMapCtx.fillStyle = "#614b39";
      miniMapCtx.fillRect(originX + 30 * tileSize, originY + 16 * tileSize, 2 * tileSize, 2 * tileSize);
    }
    (TREES[state.zone] || []).forEach(function (tree) {
      const x = originX + tree[0] * tileSize;
      const y = originY + tree[1] * tileSize;
      miniMapCtx.fillStyle = "#416845";
      miniMapCtx.fillRect(x + tileSize * .1, y + tileSize * .1, tileSize * .8, tileSize * .72);
      miniMapCtx.fillStyle = "#84a75c";
      miniMapCtx.fillRect(x + tileSize * .28, y + tileSize * .18, tileSize * .38, tileSize * .26);
    });

    const playerX = originX + (player.x + .5) * tileSize;
    const playerY = originY + (player.y + .5) * tileSize;
    miniMapCtx.fillStyle = "#263a30";
    miniMapCtx.fillRect(playerX - 3, playerY - 3, 7, 7);
    miniMapCtx.fillStyle = "#ffe68d";
    miniMapCtx.fillRect(playerX - 2, playerY - 2, 5, 5);
    miniMapCtx.strokeStyle = "#d9c795";
    miniMapCtx.lineWidth = 2;
    miniMapCtx.strokeRect(1, 1, width - 2, height - 2);
  }

  function drawWorld(time) {
    if (!state || canvasWidth < 1 || canvasHeight < 1) return;
    const colors = palette();
    const map = MAPS[state.zone];
    const focusX = state.player.x * TILE + TILE / 2;
    const focusY = state.player.y * TILE + TILE / 2;
    camera.x = clamp(focusX - canvasWidth / 2, 0, map.width * TILE - canvasWidth);
    camera.y = clamp(focusY - canvasHeight / 2, 0, map.height * TILE - canvasHeight);
    ctx.setTransform(pixelRatio, 0, 0, pixelRatio, 0, 0);
    ctx.clearRect(0, 0, canvasWidth, canvasHeight);
    ctx.fillStyle = state.zone === "mine" ? "#343a39" : colors.grass;
    ctx.fillRect(0, 0, canvasWidth, canvasHeight);

    const minX = Math.max(0, Math.floor(camera.x / TILE));
    const minY = Math.max(0, Math.floor(camera.y / TILE));
    const maxX = Math.min(map.width, Math.ceil((camera.x + canvasWidth) / TILE) + 1);
    const maxY = Math.min(map.height, Math.ceil((camera.y + canvasHeight) / TILE) + 1);
    for (let y = minY; y < maxY; y += 1) {
      for (let x = minX; x < maxX; x += 1) {
        drawGround(x, y, x * TILE - camera.x, y * TILE - camera.y, colors, time);
      }
    }
    drawZoneDecor(colors, time);
    drawPlotLayer();
    drawBuildables();
    drawForage();
    drawNpcLayer(time);
    drawChicken(time);
    drawSlime(time);
    drawPlayer(time);
    drawFrontCanopy(time);
    drawTargetHighlight();
    drawWeather(time);
    drawCanvasFrame();
    drawMiniMap();
  }

  function drawGround(tx, ty, x, y, colors, time) {
    const kind = terrainType(state.zone, tx, ty);
    const noise = hashNoise(tx, ty, state.season + state.zone.length);
    if (groundAtlas.complete && groundAtlas.naturalWidth > 0) {
      let tileIndex = Math.floor(noise * 4);
      if (kind === "path" || kind === "plaza") tileIndex = 4 + Math.floor(noise * 4);
      else if (kind === "water") tileIndex = 8 + Math.floor(hashNoise(tx, ty, 13) * 2);
      else if (kind === "bank") tileIndex = 10 + Math.floor(hashNoise(tx, ty, 19) * 2);
      else if (kind === "field") tileIndex = 12 + Math.floor(hashNoise(tx, ty, 23) * 2);
      else if (kind === "stone") tileIndex = 14 + Math.floor(hashNoise(tx, ty, 29) * 2);
      const sourceX = (tileIndex % 4) * 64;
      const sourceY = Math.floor(tileIndex / 4) * 64;
      ctx.drawImage(groundAtlas, sourceX, sourceY, 64, 64, x, y, TILE + 1, TILE + 1);
      if (state.zone !== "mine" && state.season > 0) {
        const tint = state.season === 1 ? "#c7a34e" : state.season === 2 ? "#d58b4d" : "#dce7e5";
        ctx.globalAlpha = state.season === 1 ? .08 : state.season === 2 ? .17 : .34;
        ctx.fillStyle = tint;
        ctx.fillRect(x, y, TILE + 1, TILE + 1);
        ctx.globalAlpha = 1;
      }
      if (kind === "water") {
        const phase = Math.floor(time / 360) % 10;
        ctx.fillStyle = "rgba(195,226,197,.62)";
        ctx.fillRect(x + 4 + phase, y + 9, 8, 2);
        ctx.fillRect(x + 18 - phase / 2, y + 23, 7, 2);
      }
      return;
    }
    const tileColor = kind === "path" || kind === "plaza" ? colors.path :
      kind === "water" ? colors.water :
      kind === "stone" ? "#555b56" :
      kind === "bank" ? "#b3ba77" :
      kind === "field" ? "#91a565" : colors.grass;
    ctx.fillStyle = tileColor;
    ctx.fillRect(x, y, TILE + 1, TILE + 1);
    if (kind === "grass" || kind === "bank" || kind === "field") {
      ctx.fillStyle = noise > .58 ? colors.light : colors.dark;
      ctx.fillRect(x + 4 + Math.floor(noise * 14), y + 6 + Math.floor(noise * 11), 3, 2);
      ctx.fillRect(x + 20 - Math.floor(noise * 4), y + 22 - Math.floor(noise * 7), 2, 3);
      if (noise > .78 && state.zone !== "mine") {
        ctx.fillStyle = state.season === 2 ? "#d9a270" : "#e3d38a";
        ctx.fillRect(x + 10, y + 20, 3, 3);
        ctx.fillRect(x + 13, y + 18, 3, 3);
      }
    } else if (kind === "path" || kind === "plaza") {
      ctx.fillStyle = colors.pathDark;
      ctx.fillRect(x + 3, y + 4, 10, 3);
      ctx.fillRect(x + 18, y + 14, 11, 3);
      ctx.fillStyle = "rgba(255,245,213,.28)";
      ctx.fillRect(x + 6, y + 8, 2, 2);
      ctx.fillRect(x + 23, y + 24, 3, 2);
    } else if (kind === "water") {
      ctx.fillStyle = colors.waterLight;
      const phase = Math.floor(time / 360) % 8;
      ctx.fillRect(x + 5 + phase, y + 9, 10, 2);
      ctx.fillRect(x + 17 - phase, y + 22, 9, 2);
      ctx.fillStyle = "rgba(50,103,111,.2)";
      ctx.fillRect(x, y + 29, TILE, 3);
    } else if (kind === "stone") {
      ctx.fillStyle = "#454c49";
      ctx.fillRect(x, y + 29, TILE, 3);
      ctx.fillStyle = "#707870";
      ctx.fillRect(x + 4, y + 6, 2, TILE - 8);
      ctx.fillRect(x + 9, y + 4, 3, 2);
    }
    ctx.strokeStyle = "rgba(60,75,46,.07)";
    ctx.lineWidth = 1;
    ctx.strokeRect(x + .5, y + .5, TILE - 1, TILE - 1);
  }

  function drawZoneDecor(colors, time) {
    if (state.zone === "farm") {
      drawHouse(12, 3, 7, 5, "农舍");
      drawPond(24, 4, 6, 5, colors);
      drawShippingBox(18, 12);
      drawStorageChest(22, 17);
      drawChickenCoop(20, 13);
      drawSign(20, 12, "出货");
    } else if (state.zone === "village") {
      drawHouse(11, 5, 7, 5, "杂货铺");
      drawHouse(26, 5, 4, 4, "木工屋");
      drawWell(21, 17);
      drawFlowerBeds(7, 17);
    } else if (state.zone === "forest") {
      drawPond(22, 5, 9, 6, colors);
      drawCaveEntrance(30, 16);
      drawSign(28, 15, state.unlocked.mine ? "矿洞" : "旧矿洞");
      drawFlowerBeds(12, 17);
    } else if (state.zone === "mine") {
      drawMineRocks();
      drawMineExit();
    }
    (TREES[state.zone] || []).forEach(function (tree, index) {
      drawTree(tree[0], tree[1], index, time);
    });
  }

  function drawHouse(tx, ty, w, h, label) {
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    const width = w * TILE;
    const height = h * TILE;
    ctx.fillStyle = "rgba(49,55,38,.25)";
    ctx.fillRect(x + 7, y + height - 4, width + 8, 9);
    ctx.fillStyle = "#775238";
    ctx.fillRect(x - 5, y + 25, width + 10, height - 22);
    ctx.fillStyle = "#e3c68b";
    ctx.fillRect(x + 2, y + 32, width - 4, height - 32);
    ctx.fillStyle = "#a85d3f";
    ctx.fillRect(x - 8, y + 18, width + 16, 12);
    ctx.fillRect(x, y + 8, width, 10);
    ctx.fillRect(x + 11, y, width - 22, 9);
    ctx.fillStyle = "#d88a54";
    ctx.fillRect(x + 12, y + 35, width - 24, 5);
    const doorX = x + Math.floor(width * .45);
    ctx.fillStyle = "#805534";
    ctx.fillRect(doorX, y + height - 31, 22, 31);
    ctx.fillStyle = "#f0cd82";
    ctx.fillRect(doorX + 4, y + height - 26, 14, 16);
    ctx.fillStyle = "#709b85";
    ctx.fillRect(x + 14, y + 42, 14, 12);
    ctx.fillRect(x + width - 28, y + 42, 14, 12);
    ctx.fillStyle = "#f7e6b5";
    ctx.fillRect(x + 20, y + 43, 2, 10);
    ctx.fillRect(x + width - 22, y + 43, 2, 10);
    if (label) {
      if (!drawSceneUiSprite("nameplate", x + width / 2 - 33, y + height + 2, 66, 18)) {
        ctx.fillStyle = "rgba(246,231,190,.92)";
        ctx.fillRect(x + width / 2 - 33, y + height + 4, 66, 14);
      }
      ctx.fillStyle = "#5b503a";
      ctx.font = "bold 9px monospace";
      ctx.textAlign = "center";
      ctx.fillText(label, x + width / 2, y + height + 14);
    }
  }

  function drawPond(tx, ty, w, h, colors) {
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    ctx.fillStyle = "#597d50";
    ctx.fillRect(x - 6, y + 6, w * TILE + 12, h * TILE - 4);
    ctx.fillStyle = "#d5c17e";
    ctx.fillRect(x - 2, y, w * TILE + 4, h * TILE - 5);
    ctx.fillStyle = colors.water;
    ctx.fillRect(x + 3, y + 4, w * TILE - 6, h * TILE - 13);
    ctx.fillStyle = colors.waterLight;
    ctx.fillRect(x + 18, y + 20, 32, 3);
    ctx.fillRect(x + 93, y + 52, 27, 3);
    ctx.fillRect(x + 147, y + 101, 35, 3);
    ctx.fillStyle = "#d2bd80";
    ctx.fillRect(x + 4, y + h * TILE - 10, w * TILE - 8, 6);
  }

  function drawShippingBox(tx, ty) {
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    ctx.fillStyle = "rgba(45,48,31,.2)";
    ctx.fillRect(x + 5, y + 25, 25, 5);
    ctx.fillStyle = "#a56d40";
    ctx.fillRect(x + 3, y + 8, 27, 18);
    ctx.fillStyle = "#cd9559";
    ctx.fillRect(x + 1, y + 5, 31, 7);
    ctx.fillStyle = "#765034";
    ctx.fillRect(x + 4, y + 17, 25, 3);
    ctx.fillStyle = "#e3bd7b";
    ctx.fillRect(x + 15, y + 8, 3, 15);
  }

  function drawStorageChest(tx, ty) {
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    ctx.fillStyle = "rgba(45,48,31,.22)";
    ctx.fillRect(x + 4, y + 25, 27, 5);
    ctx.fillStyle = "#704b32";
    ctx.fillRect(x + 4, y + 9, 25, 17);
    ctx.fillStyle = "#b77e48";
    ctx.fillRect(x + 2, y + 7, 29, 8);
    ctx.fillRect(x + 5, y + 15, 23, 9);
    ctx.fillStyle = "#805534";
    ctx.fillRect(x + 4, y + 14, 25, 3);
    ctx.fillStyle = "#e1bd78";
    ctx.fillRect(x + 14, y + 14, 5, 5);
    ctx.fillStyle = "#f0d397";
    ctx.fillRect(x + 15, y + 15, 2, 3);
  }

  function drawChickenCoop(tx, ty) {
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    ctx.fillStyle = "#79563a";
    ctx.fillRect(x, y + 4, 32, 23);
    ctx.fillStyle = "#d5ad6f";
    ctx.fillRect(x + 4, y + 10, 24, 17);
    ctx.fillStyle = "#a76143";
    ctx.fillRect(x - 3, y + 2, 38, 8);
    ctx.fillStyle = "#523f30";
    ctx.fillRect(x + 11, y + 18, 10, 9);
  }

  function drawSign(tx, ty, label) {
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    if (drawSceneUiSprite("sign", x, y, TILE, TILE)) {
      ctx.fillStyle = "#765234";
      ctx.font = "bold 8px monospace";
      ctx.textAlign = "center";
      ctx.fillText(label.slice(0, 3), x + 16, y + 16);
      return;
    }
    ctx.fillStyle = "#705035";
    ctx.fillRect(x + 14, y + 15, 4, 17);
    ctx.fillStyle = "#d8b873";
    ctx.fillRect(x + 3, y + 4, 27, 14);
    ctx.fillStyle = "#765234";
    ctx.fillRect(x + 6, y + 7, 21, 2);
    ctx.font = "8px monospace";
    ctx.textAlign = "center";
    ctx.fillText(label.slice(0, 3), x + 16, y + 14);
  }

  function drawWell(tx, ty) {
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    ctx.fillStyle = "#867151";
    ctx.fillRect(x + 3, y + 13, 27, 15);
    ctx.fillStyle = "#72aaa4";
    ctx.fillRect(x + 7, y + 16, 19, 8);
    ctx.fillStyle = "#654b35";
    ctx.fillRect(x + 1, y + 8, 31, 5);
    ctx.fillRect(x + 5, y + 4, 4, 7);
    ctx.fillRect(x + 23, y + 4, 4, 7);
    ctx.fillRect(x + 7, y + 2, 18, 3);
  }

  function drawFlowerBeds(tx, ty) {
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    for (let i = 0; i < 4; i += 1) {
      ctx.fillStyle = "#6c8d52";
      ctx.fillRect(x + i * 17, y + (i % 2) * 7, 4, 7);
      ctx.fillStyle = i % 2 ? "#f0bf87" : "#f6e3a0";
      ctx.fillRect(x + i * 17 - 2, y - 2 + (i % 2) * 7, 5, 5);
    }
  }

  function drawTree(tx, ty, index, time) {
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    const sway = Math.floor(Math.sin(time / 580 + index) * 1.4);
    ctx.fillStyle = "rgba(44,58,37,.22)";
    ctx.fillRect(x - 4, y + 25, 43, 11);
    ctx.fillStyle = "#755037";
    ctx.fillRect(x + 13, y + 9, 9, 27);
    ctx.fillStyle = "#5d844e";
    ctx.fillRect(x + 1 + sway, y - 3, 34, 22);
    ctx.fillStyle = "#719b58";
    ctx.fillRect(x + 7 + sway, y - 10, 24, 17);
    ctx.fillStyle = "#84aa64";
    ctx.fillRect(x + 12 + sway, y - 7, 7, 5);
    ctx.fillRect(x + 2 + sway, y + 6, 6, 5);
    ctx.fillStyle = "#426d4b";
    ctx.fillRect(x + 26 + sway, y + 9, 7, 7);
  }

  function drawMineRocks() {
    Object.keys(ROCKS).forEach(function (key) {
      if (state.mined[key]) return;
      const parts = key.split("-");
      const x = Number(parts[1]) * TILE - camera.x;
      const y = Number(parts[2]) * TILE - camera.y;
      ctx.fillStyle = "#444b49";
      ctx.fillRect(x + 4, y + 12, 25, 18);
      ctx.fillRect(x + 8, y + 6, 16, 9);
      ctx.fillStyle = ROCKS[key] === "ore" ? "#bd8554" : "#77807a";
      ctx.fillRect(x + 12, y + 10, 5, 4);
      ctx.fillRect(x + 21, y + 20, 4, 3);
      ctx.fillStyle = "#343a37";
      ctx.fillRect(x + 4, y + 29, 27, 3);
    });
  }

  function drawMineExit() {
    const x = 22 * TILE - camera.x;
    const y = 18 * TILE - camera.y;
    ctx.fillStyle = "#191f1d";
    ctx.fillRect(x, y, 4 * TILE, 3 * TILE);
    ctx.fillStyle = "#827250";
    ctx.fillRect(x - 5, y + 3, 5, 3 * TILE - 3);
    ctx.fillRect(x + 4 * TILE, y + 4, 5, 3 * TILE - 4);
    ctx.fillStyle = "#ceb77d";
    ctx.fillRect(x + 30, y + 30, 50, 3);
  }

  function drawCaveEntrance(tx, ty) {
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    ctx.fillStyle = "#6d7258";
    ctx.fillRect(x - 7, y + 7, 47, 27);
    ctx.fillRect(x + 1, y, 30, 10);
    ctx.fillStyle = "#303d37";
    ctx.fillRect(x + 4, y + 13, 26, 22);
    ctx.fillStyle = "#b0a277";
    ctx.fillRect(x + 2, y + 10, 4, 23);
    ctx.fillRect(x + 29, y + 8, 4, 25);
  }

  function drawPlotLayer() {
    Object.keys(state.plots).forEach(function (key) {
      const parts = key.split("-");
      const zone = parts[0];
      if (zone !== state.zone) return;
      const tx = Number(parts[1]);
      const ty = Number(parts[2]);
      const plot = state.plots[key];
      const x = tx * TILE - camera.x;
      const y = ty * TILE - camera.y;
      ctx.fillStyle = plot.watered ? "#6c4d3b" : "#956544";
      ctx.fillRect(x + 2, y + 4, TILE - 4, TILE - 7);
      ctx.fillStyle = plot.watered ? "#4d6f69" : "#b37e52";
      ctx.fillRect(x + 4, y + 8, TILE - 8, 3);
      ctx.fillRect(x + 4, y + 17, TILE - 8, 3);
      ctx.fillRect(x + 4, y + 25, TILE - 8, 2);
      if (plot.crop) drawCrop(plot.crop, plot.growth, x, y);
      if (plot.watered) {
        ctx.fillStyle = "rgba(146,206,191,.55)";
        ctx.fillRect(x + 3, y + 5, TILE - 6, 3);
      }
    });
  }

  function drawBuildables() {
    if (state.zone !== "farm") return;
    Object.keys(state.fences).forEach(function (key) {
      const parts = key.split("-");
      const x = Number(parts[1]) * TILE - camera.x;
      const y = Number(parts[2]) * TILE - camera.y;
      ctx.fillStyle = "#745035";
      ctx.fillRect(x + 5, y + 8, 4, 23);
      ctx.fillRect(x + 23, y + 8, 4, 23);
      ctx.fillStyle = "#c18a50";
      ctx.fillRect(x + 3, y + 12, 26, 4);
      ctx.fillRect(x + 3, y + 21, 26, 4);
      ctx.fillStyle = "#e0b274";
      ctx.fillRect(x + 5, y + 12, 4, 2);
      ctx.fillRect(x + 23, y + 21, 4, 2);
    });
    Object.keys(state.sprinklers).forEach(function (key) {
      const parts = key.split("-");
      const x = Number(parts[1]) * TILE - camera.x;
      const y = Number(parts[2]) * TILE - camera.y;
      ctx.fillStyle = "#536e63";
      ctx.fillRect(x + 13, y + 15, 7, 13);
      ctx.fillStyle = "#86b7ac";
      ctx.fillRect(x + 8, y + 11, 17, 5);
      ctx.fillStyle = "#d5e3bb";
      ctx.fillRect(x + 14, y + 7, 5, 7);
      ctx.fillStyle = "rgba(122,196,190,.75)";
      ctx.fillRect(x + 4, y + 8, 3, 3);
      ctx.fillRect(x + 24, y + 8, 3, 3);
      ctx.fillRect(x + 5, y + 23, 3, 3);
      ctx.fillRect(x + 23, y + 23, 3, 3);
    });
  }

  function drawCrop(id, growth, x, y) {
    const data = CROP_DATA[id];
    if (!data) return;
    const mature = growth >= data.days;
    if (id === "pumpkin") {
      const size = mature ? 16 : growth > 0 ? 11 : 6;
      ctx.fillStyle = "#527947";
      ctx.fillRect(x + 15, y + 23 - size, 3, size);
      ctx.fillRect(x + 11, y + 20 - size, 8, 3);
      if (mature) {
        ctx.fillStyle = "#d97835";
        ctx.fillRect(x + 7, y + 12, 18, 12);
        ctx.fillRect(x + 4, y + 15, 4, 7);
        ctx.fillRect(x + 24, y + 15, 4, 7);
        ctx.fillStyle = "#f2a34b";
        ctx.fillRect(x + 11, y + 13, 3, 10);
        ctx.fillRect(x + 18, y + 13, 3, 10);
      } else {
        ctx.fillStyle = "#7fa753";
        ctx.fillRect(x + 10, y + 22 - size, size, 4);
      }
      return;
    }
    if (id === "corn") {
      const height = mature ? 19 : growth > 0 ? 13 : 7;
      ctx.fillStyle = "#527947";
      ctx.fillRect(x + 15, y + 26 - height, 3, height);
      ctx.fillStyle = "#82a852";
      ctx.fillRect(x + 9, y + 17, 7, 6);
      ctx.fillRect(x + 17, y + 14, 7, 6);
      if (mature) {
        ctx.fillStyle = "#e6ca59";
        ctx.fillRect(x + 17, y + 11, 6, 11);
        ctx.fillStyle = "#fff0a1";
        ctx.fillRect(x + 19, y + 13, 2, 2);
      }
      return;
    }
    if (id === "strawberry") {
      ctx.fillStyle = "#58834b";
      ctx.fillRect(x + 7, y + 19, 18, 6);
      ctx.fillRect(x + 10, y + 14, 4, 7);
      ctx.fillRect(x + 18, y + 12, 4, 9);
      if (mature) {
        ctx.fillStyle = "#d95355";
        ctx.fillRect(x + 7, y + 13, 6, 6);
        ctx.fillRect(x + 17, y + 17, 6, 6);
        ctx.fillStyle = "#f2d88b";
        ctx.fillRect(x + 9, y + 15, 2, 2);
        ctx.fillRect(x + 19, y + 19, 2, 2);
      }
      return;
    }
    const size = growth === 0 ? 8 : growth === 1 ? 13 : 18;
    ctx.fillStyle = "#456c43";
    ctx.fillRect(x + 15, y + 25 - size, 3, size);
    ctx.fillStyle = data.colors[0];
    ctx.fillRect(x + 8, y + 21 - size, 8, 5);
    ctx.fillRect(x + 16, y + 17 - size, 8, 6);
    ctx.fillRect(x + 10, y + 13 - size, 7, 5);
    ctx.fillStyle = "#b8d278";
    ctx.fillRect(x + 10, y + 21 - size, 3, 2);
    if (mature) {
      ctx.fillStyle = data.colors[1];
      ctx.fillRect(x + 11, y + 14, 10, 9);
      ctx.fillRect(x + 8, y + 17, 4, 5);
      ctx.fillRect(x + 20, y + 17, 4, 5);
      ctx.fillStyle = "#f5e6a8";
      ctx.fillRect(x + 13, y + 16, 3, 2);
    }
    if (growth === 0) {
      ctx.fillStyle = "#69934d";
      ctx.fillRect(x + 9, y + 21, 5, 3);
      ctx.fillRect(x + 17, y + 18, 6, 3);
    }
  }

  function drawForage() {
    Object.keys(GRASS_PATCHES).forEach(function (key) {
      const parts = key.split("-");
      if (parts[0] !== state.zone || state.foraged[key] === state.day) return;
      const x = Number(parts[1]) * TILE - camera.x;
      const y = Number(parts[2]) * TILE - camera.y;
      ctx.fillStyle = "#527747";
      ctx.fillRect(x + 8, y + 18, 3, 10);
      ctx.fillRect(x + 14, y + 12, 3, 16);
      ctx.fillRect(x + 20, y + 16, 3, 12);
      ctx.fillStyle = "#9bb76a";
      ctx.fillRect(x + 5, y + 16, 5, 3);
      ctx.fillRect(x + 14, y + 11, 5, 3);
      ctx.fillRect(x + 21, y + 15, 5, 3);
    });
    Object.keys(BERRIES).forEach(function (key) {
      const parts = key.split("-");
      if (parts[0] !== state.zone || state.foraged[key] === state.day) return;
      const x = Number(parts[1]) * TILE - camera.x;
      const y = Number(parts[2]) * TILE - camera.y;
      ctx.fillStyle = "#58834a";
      ctx.fillRect(x + 5, y + 15, 23, 12);
      ctx.fillStyle = "#89ad63";
      ctx.fillRect(x + 8, y + 10, 17, 10);
      ctx.fillStyle = "#b94d61";
      ctx.fillRect(x + 11, y + 14, 5, 5);
      ctx.fillRect(x + 21, y + 18, 5, 5);
      ctx.fillStyle = "#e7d996";
      ctx.fillRect(x + 13, y + 15, 2, 2);
    });
  }

  function drawNpcLayer(time) {
    NPCS.forEach(function (npc, index) {
      const position = npcPosition(npc);
      if (!position || position.zone !== state.zone) return;
      drawCharacter(position.x, position.y, npc.color, npc.hair, time, index + 1, false);
      const x = position.x * TILE - camera.x;
      const y = position.y * TILE - camera.y;
      if (!drawSceneUiSprite("nameplate", x - 7, y - 6, 46, 14)) {
        ctx.fillStyle = "rgba(255,244,212,.88)";
        ctx.fillRect(x - 7, y - 5, 45, 12);
      }
      ctx.fillStyle = "#4d533b";
      ctx.font = "bold 8px monospace";
      ctx.textAlign = "center";
      ctx.fillText(npc.name, x + 16, y + 3);
    });
  }

  function drawChicken(time) {
    if (state.zone !== "farm") return;
    const x = 20 * TILE - camera.x;
    const y = 14 * TILE - camera.y;
    const bob = Math.floor(Math.sin(time / 190) * 1);
    ctx.fillStyle = "rgba(53,51,35,.16)";
    ctx.fillRect(x + 6, y + 25, 21, 4);
    ctx.fillStyle = "#f6e9c7";
    ctx.fillRect(x + 7, y + 10 + bob, 18, 14);
    ctx.fillRect(x + 12, y + 5 + bob, 12, 10);
    ctx.fillStyle = "#e6ac58";
    ctx.fillRect(x + 21, y + 11 + bob, 7, 4);
    ctx.fillRect(x + 12, y + 23, 3, 5);
    ctx.fillRect(x + 21, y + 23, 3, 5);
    ctx.fillStyle = "#533f32";
    ctx.fillRect(x + 20, y + 8 + bob, 2, 2);
    const animalStatusSprite = state.animal.eggReady ? "statusAmber" : state.animal.fed ? "statusGreen" : "statusRed";
    if (!drawSceneUiSprite(animalStatusSprite, x - 3, y - 10, 36, 14)) {
      ctx.fillStyle = state.animal.fed ? "#a2c275" : "#c67f5f";
      ctx.fillRect(x + 2, y + 1, 26, 7);
    }
    ctx.fillStyle = "#51402e";
    ctx.font = "bold 7px monospace";
    ctx.textAlign = "center";
    ctx.fillText(state.animal.eggReady ? "有蛋!" : (state.animal.fed ? "吃饱了" : "小母鸡"), x + 15, y - 1);
  }

  function drawSlime(time) {
    if (state.zone !== "mine" || state.slimeHp <= 0) return;
    const x = state.slimeX * TILE - camera.x;
    const y = state.slimeY * TILE - camera.y;
    const bounce = Math.floor((Math.sin(time / 210) + 1) * 2);
    ctx.fillStyle = "rgba(13,21,17,.35)";
    ctx.fillRect(x + 5, y + 26, 24, 5);
    ctx.fillStyle = "#79a66b";
    ctx.fillRect(x + 4, y + 13 - bounce, 25, 13 + bounce);
    ctx.fillRect(x + 8, y + 8 - bounce, 17, 8);
    ctx.fillStyle = "#c2d58e";
    ctx.fillRect(x + 10, y + 14 - bounce, 4, 4);
    ctx.fillRect(x + 21, y + 14 - bounce, 4, 4);
    ctx.fillStyle = "#344e3c";
    ctx.fillRect(x + 11, y + 15 - bounce, 2, 2);
    ctx.fillRect(x + 22, y + 15 - bounce, 2, 2);
    if (!drawSceneUiSprite("statusRed", x - 9, y - 10 - bounce, 48, 16)) {
      ctx.fillStyle = "#f3dfaa";
      ctx.fillRect(x + 7, y + 2 - bounce, 20, 6);
    }
    ctx.fillStyle = "#68533d";
    ctx.font = "bold 7px monospace";
    ctx.textAlign = "center";
    ctx.fillText("黏团 " + state.slimeHp, x + 15, y - 1 - bounce);
  }

  function drawPlayer(time) {
    drawCharacter(state.player.x, state.player.y, "#5a7891", "#594239", time, 0, true);
  }

  function drawCharacter(tx, ty, shirt, hair, time, offset, player) {
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    const walking = player && time < walkingAnimationUntil;
    const bob = player ? (walking ? Math.floor(Math.sin(time / 35) * 2) : 0) : Math.floor(Math.sin(time / 180 + offset) * 1);
    ctx.fillStyle = "rgba(39,48,33,.22)";
    ctx.fillRect(x + 5, y + 26, 23, 5);
    ctx.fillStyle = "#4b4839";
    ctx.fillRect(x + 10, y + 23 + bob, 5, 7);
    ctx.fillRect(x + 19, y + 23 + bob, 5, 7);
    ctx.fillStyle = shirt;
    ctx.fillRect(x + 8, y + 13 + bob, 18, 12);
    ctx.fillRect(x + 5, y + 15 + bob, 4, 8);
    ctx.fillRect(x + 25, y + 15 + bob, 4, 8);
    ctx.fillStyle = "#f1c99d";
    ctx.fillRect(x + 10, y + 4 + bob, 14, 12);
    ctx.fillStyle = hair;
    ctx.fillRect(x + 8, y + 2 + bob, 18, 7);
    ctx.fillRect(x + 8, y + 7 + bob, 4, 7);
    ctx.fillRect(x + 21, y + 7 + bob, 4, 5);
    ctx.fillStyle = "#494239";
    const eyeSide = state && state.player.facing === "left" ? 12 : 20;
    ctx.fillRect(x + eyeSide, y + 10 + bob, 2, 2);
    if (player) {
      ctx.fillStyle = "#e8ba67";
      ctx.fillRect(x + 13, y + 17 + bob, 8, 3);
      ctx.fillStyle = "rgba(251,240,205,.85)";
      ctx.fillRect(x + 7, y + 1 + bob, 18, 2);
      if (time < toolAnimationUntil) {
        const hand = state.player.facing === "left" ? [x + 1, y + 16 + bob] :
          state.player.facing === "right" ? [x + 27, y + 16 + bob] :
          state.player.facing === "up" ? [x + 17, y + 3 + bob] : [x + 17, y + 24 + bob];
        ctx.fillStyle = "#775338";
        ctx.fillRect(hand[0], hand[1], 4, 9);
        ctx.fillStyle = "#dfbd73";
        ctx.fillRect(hand[0] - 2, hand[1] + 2, 8, 3);
      }
    }
  }

  function drawFrontCanopy(time) {
    (TREES[state.zone] || []).forEach(function (tree, index) {
      const x = tree[0] * TILE - camera.x;
      const y = tree[1] * TILE - camera.y;
      if (state.player.y > tree[1] - 1) {
        ctx.fillStyle = "rgba(82,124,70,.62)";
        ctx.fillRect(x + 3, y + 7, 30, 7);
        ctx.fillStyle = "rgba(122,160,89,.72)";
        ctx.fillRect(x + 8, y + 4, 18, 5);
      }
    });
  }

  function drawTargetHighlight() {
    const f = state.player.facing;
    const tx = state.player.x + (f === "left" ? -1 : f === "right" ? 1 : 0);
    const ty = state.player.y + (f === "up" ? -1 : f === "down" ? 1 : 0);
    const x = tx * TILE - camera.x;
    const y = ty * TILE - camera.y;
    if (drawSceneUiSprite("target", x, y, TILE, TILE)) return;
    ctx.strokeStyle = "rgba(255,239,165,.88)";
    ctx.lineWidth = 2;
    ctx.setLineDash([4, 3]);
    ctx.strokeRect(x + 3, y + 3, TILE - 6, TILE - 6);
    ctx.setLineDash([]);
  }

  function drawWeather(time) {
    const weather = weatherFor(state.day, state.season);
    const hour = Math.floor(state.minute / 60);
    if (hour < 7 || hour >= 19) {
      const alpha = hour >= 21 || hour < 5 ? .30 : .15;
      ctx.fillStyle = "rgba(37,53,75," + alpha + ")";
      ctx.fillRect(0, 0, canvasWidth, canvasHeight);
    }
    if (weather === "rain" || weather === "snow") {
      if (!weatherParticles.length) {
        for (let i = 0; i < 45; i += 1) {
          weatherParticles.push({ x: hashNoise(i, 4, 5) * 1000, y: hashNoise(i, 9, 7) * 700, speed: 1 + hashNoise(i, 3, 2) * 2 });
        }
      }
      weatherParticles.forEach(function (particle) {
        particle.y = (particle.y + particle.speed * (weather === "snow" ? .45 : 2.3)) % canvasHeight;
        particle.x = (particle.x + .25) % canvasWidth;
        ctx.fillStyle = weather === "rain" ? "rgba(215,239,224,.6)" : "rgba(255,255,238,.85)";
        ctx.fillRect(particle.x, particle.y, weather === "rain" ? 1 : 3, weather === "rain" ? 5 : 3);
      });
    }
  }

  function drawCanvasFrame() {
    ctx.strokeStyle = "rgba(252,240,206,.34)";
    ctx.lineWidth = 1;
    ctx.strokeRect(3.5, 3.5, canvasWidth - 7, canvasHeight - 7);
    const corner = sceneUiSprites.frameCorner;
    if (corner && corner.complete && corner.naturalWidth > 0) {
      const size = 22;
      ctx.drawImage(corner, 4, 4, size, size);
      ctx.save();
      ctx.translate(canvasWidth - 4, 0);
      ctx.scale(-1, 1);
      ctx.drawImage(corner, 0, 4, size, size);
      ctx.restore();
      ctx.save();
      ctx.translate(0, canvasHeight - 4);
      ctx.scale(1, -1);
      ctx.drawImage(corner, 4, 0, size, size);
      ctx.restore();
      ctx.save();
      ctx.translate(canvasWidth - 4, canvasHeight - 4);
      ctx.scale(-1, -1);
      ctx.drawImage(corner, 0, 0, size, size);
      ctx.restore();
    }
  }

  function clamp(value, min, max) {
    return Math.max(min, Math.min(max, value));
  }

  function pointerToTile(event) {
    const rect = canvas.getBoundingClientRect();
    const x = Math.floor((event.clientX - rect.left + camera.x) / TILE);
    const y = Math.floor((event.clientY - rect.top + camera.y) / TILE);
    return { x: x, y: y };
  }

  canvas.addEventListener("pointerdown", function (event) {
    if (!state || modalRoot.firstElementChild) return;
    event.preventDefault();
    const tile = pointerToTile(event);
    const dx = tile.x - state.player.x;
    const dy = tile.y - state.player.y;
    if (Math.abs(dx) + Math.abs(dy) <= 2) {
      if (Math.abs(dx) > Math.abs(dy)) state.player.facing = dx < 0 ? "left" : "right";
      else if (dy !== 0) state.player.facing = dy < 0 ? "up" : "down";
      else if (dx !== 0) state.player.facing = dx < 0 ? "left" : "right";
      interactAt(tile.x, tile.y);
      drawNow();
    } else {
      walkTo(tile.x, tile.y);
    }
  });

  document.getElementById("start-game").addEventListener("click", beginNewGame);
  document.getElementById("continue-game").addEventListener("click", continueGame);
  document.getElementById("end-day").addEventListener("click", endDay);
  document.getElementById("action-button").addEventListener("click", useSelectedTool);
  document.getElementById("backpack-open").addEventListener("click", openBackpack);
  document.getElementById("craft-open").addEventListener("click", openCraft);
  document.getElementById("quest-open").addEventListener("click", openQuests);
  document.getElementById("settings-open").addEventListener("click", openSettings);

  document.querySelector(".quick-tools").addEventListener("click", function (event) {
    const button = event.target.closest("[data-tool]");
    if (button) selectTool(button.dataset.tool);
  });
  document.getElementById("inventory-items").addEventListener("click", function (event) {
    const itemButton = event.target.closest("[data-item]");
    if (!itemButton) return;
    const itemId = itemButton.dataset.item;
    if (ITEM_DATA[itemId] && ITEM_DATA[itemId].group === "seed") {
      activeSeed = itemId;
      selectTool("seeds");
      toast("已选" + ITEM_DATA[itemId].name + "。");
    } else if (ITEM_DATA[itemId] && ITEM_DATA[itemId].group === "craft") {
      activeTool = itemId;
      renderToolbar();
      toast(ITEM_DATA[itemId].name + "已拿在手上，走到农场空地按“使用”。");
    } else if (ITEM_DATA[itemId] && ["crop", "forage", "food"].indexOf(ITEM_DATA[itemId].group) >= 0) {
      eatItem(itemId);
    } else {
      toast(ITEM_DATA[itemId].name + " · 物品栏 " + quickbarCount(itemId) + " 件");
    }
  });
  document.querySelectorAll(".area-tab").forEach(function (button) {
    button.addEventListener("click", function () { goToZone(button.dataset.zone, false); });
  });

  modalRoot.addEventListener("click", function (event) {
    if (event.target.matches("[data-modal-close]") || event.target.matches("[data-modal-shade]")) closeModal();
  });

  document.querySelectorAll("[data-move]").forEach(function (button) {
    let repeat = 0;
    const startMove = function (event) {
      event.preventDefault();
      const parts = button.dataset.move.split(",");
      const dx = Number(parts[0]);
      const dy = Number(parts[1]);
      movePlayer(dx, dy);
      clearInterval(repeat);
      repeat = window.setInterval(function () { movePlayer(dx, dy); }, 155);
    };
    const stopMove = function () { clearInterval(repeat); };
    button.addEventListener("pointerdown", startMove);
    button.addEventListener("pointerup", stopMove);
    button.addEventListener("pointercancel", stopMove);
    button.addEventListener("pointerleave", stopMove);
  });

  document.addEventListener("keydown", function (event) {
    if (event.key === "Escape" && modalRoot.firstElementChild) {
      closeModal();
      return;
    }
    if (!state || gameScreen.hidden || modalRoot.firstElementChild) return;
    const key = event.key.toLowerCase();
    const movement = {
      arrowup: [0, -1], w: [0, -1],
      arrowdown: [0, 1], s: [0, 1],
      arrowleft: [-1, 0], a: [-1, 0],
      arrowright: [1, 0], d: [1, 0]
    };
    if (movement[key]) {
      event.preventDefault();
      movePlayer(movement[key][0], movement[key][1]);
      return;
    }
    if (key === "e" || key === " ") {
      event.preventDefault();
      useSelectedTool();
      return;
    }
    if (/^[1-8]$/.test(key)) {
      selectTool(Object.keys(TOOLS)[Number(key) - 1]);
    }
  });

  window.addEventListener("resize", resizeCanvas);
  if ("ResizeObserver" in window) {
    new ResizeObserver(resizeCanvas).observe(canvas);
  }

  function init() {
    showTitle();
    if (ctx) ctx.imageSmoothingEnabled = false;
  }

  window.__STARLIT_SELF_TEST__ = function () {
    const checks = [
      {
        name: "farm-project-shell",
        passed: Boolean(document.querySelector("[data-testid='start-game']") &&
          document.querySelector("[data-testid='game-world']") &&
          document.querySelector("[data-testid='action-button']")),
        message: "游戏入口、场景或操作按钮缺失"
      },
      {
        name: "farm-content-catalog",
        passed: Object.keys(CROP_DATA).length >= 3 && NPCS.length >= 4 &&
          Object.keys(ITEM_DATA).length >= 12,
        message: "作物、居民或物品数据不完整"
      },
      {
        name: "farm-persistence-key",
        passed: STORAGE_KEY === "qingfeng-valley-save-v1",
        message: "存档 key 与项目规格不一致"
      },
      {
        name: "farm-map-regions",
        passed: Object.keys(MAPS).length === 4,
        message: "农场、小镇、森林或矿洞地图缺失"
      }
    ];
    return checks;
  };

  init();
})();
