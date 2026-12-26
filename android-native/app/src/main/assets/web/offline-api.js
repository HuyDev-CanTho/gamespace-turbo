(function () {
  "use strict";

  const hasBridge = typeof window.AndroidBridge !== "undefined";
  if (hasBridge) {
    document.documentElement.classList.add("native-apk");
  }

  const STORAGE_KEY = "gamespace_turbo_offline_db_v1";
  const FALLBACK_COVERS = {
    MOBA: "assets/game_moba.jpg",
    FPS: "assets/game_fps.jpg",
    RPG: "assets/game_rpg.jpg",
    Casual: "assets/game_casual.jpg",
  };

  const DEFAULT_GAMES = [
    { GameID: 1, PackageName: "com.garena.game.kgvn", Title: "Liên Quân Mobile", Genre: "MOBA", SizeMB: 3840, CoverImage: "assets/game_moba.jpg", RecommendedProfile: "MaxPerformance", IsPinned: 1, IsHidden: 0, IsInstalled: 1, IsBlockedByGuardian: 0, TotalPlayMinutes: 145 },
    { GameID: 2, PackageName: "com.tencent.ig", Title: "PUBG Mobile VN", Genre: "FPS", SizeMB: 5120, CoverImage: "assets/game_fps.jpg", RecommendedProfile: "MaxPerformance", IsPinned: 1, IsHidden: 0, IsInstalled: 1, IsBlockedByGuardian: 0, TotalPlayMinutes: 98 },
    { GameID: 3, PackageName: "com.miHoYo.GenshinImpact", Title: "Genshin Impact", Genre: "RPG", SizeMB: 18400, CoverImage: "assets/game_rpg.jpg", RecommendedProfile: "MaxPerformance", IsPinned: 0, IsHidden: 0, IsInstalled: 1, IsBlockedByGuardian: 0, TotalPlayMinutes: 210 },
    { GameID: 4, PackageName: "com.mobile.legends", Title: "Mobile Legends: Bang Bang", Genre: "MOBA", SizeMB: 4200, CoverImage: "assets/game_moba.jpg", RecommendedProfile: "Balanced", IsPinned: 0, IsHidden: 0, IsInstalled: 1, IsBlockedByGuardian: 0, TotalPlayMinutes: 64 },
    { GameID: 5, PackageName: "com.dts.freefireth", Title: "Free Fire MAX", Genre: "FPS", SizeMB: 2450, CoverImage: "assets/game_ff.jpg", RecommendedProfile: "Balanced", IsPinned: 0, IsHidden: 0, IsInstalled: 1, IsBlockedByGuardian: 0, TotalPlayMinutes: 52 },
    { GameID: 6, PackageName: "com.riotgames.league.wildrift", Title: "LMHT: Tốc Chiến", Genre: "MOBA", SizeMB: 4950, CoverImage: "assets/game_moba.jpg", RecommendedProfile: "MaxPerformance", IsPinned: 0, IsHidden: 0, IsInstalled: 1, IsBlockedByGuardian: 0, TotalPlayMinutes: 40 },
    { GameID: 7, PackageName: "com.HoYoverse.hkrpgoversea", Title: "Honkai: Star Rail", Genre: "RPG", SizeMB: 14200, CoverImage: "assets/game_rpg.jpg", RecommendedProfile: "Balanced", IsPinned: 0, IsHidden: 0, IsInstalled: 1, IsBlockedByGuardian: 0, TotalPlayMinutes: 75 },
    { GameID: 8, PackageName: "com.king.candycrushsaga", Title: "Candy Crush Saga", Genre: "Casual", SizeMB: 420, CoverImage: "assets/game_casual.jpg", RecommendedProfile: "BatterySaver", IsPinned: 0, IsHidden: 0, IsInstalled: 1, IsBlockedByGuardian: 0, TotalPlayMinutes: 25 },
    { GameID: 9, PackageName: "com.supercell.clashroyale", Title: "Clash Royale", Genre: "Casual", SizeMB: 680, CoverImage: "assets/game_casual.jpg", RecommendedProfile: "BatterySaver", IsPinned: 0, IsHidden: 0, IsInstalled: 1, IsBlockedByGuardian: 0, TotalPlayMinutes: 30 },
  ];

  function pickCover(genre, pkg, title) {
    const s = ((pkg || "") + " " + (title || "")).toLowerCase();
    if (s.includes("freefire") || s.includes("free fire")) return "assets/game_ff.jpg";
    return FALLBACK_COVERS[genre] || "assets/game_casual.jpg";
  }

  function loadRealGamesFromBridge() {
    if (!hasBridge || typeof window.AndroidBridge.getInstalledGamesJson !== "function") return null;
    try {
      const parsed = JSON.parse(window.AndroidBridge.getInstalledGamesJson());
      if (Array.isArray(parsed) && parsed.length > 0) {
        return parsed.map((g, i) => ({
          GameID: i + 1,
          PackageName: g.packageName,
          Title: g.title,
          Genre: g.genre || "Casual",
          SizeMB: g.sizeMB || 512,
          CoverImage: pickCover(g.genre, g.packageName, g.title),
          RecommendedProfile: "MaxPerformance",
          IsPinned: i < 2 ? 1 : 0,
          IsHidden: 0,
          IsInstalled: 1,
          IsBlockedByGuardian: 0,
          TotalPlayMinutes: g.playMinutes || 0,
          IsRealInstalled: true,
        }));
      }
    } catch (e) {}
    return null;
  }

  function getTelemetry() {
    if (hasBridge && typeof window.AndroidBridge.getDeviceTelemetryJson === "function") {
      try {
        return JSON.parse(window.AndroidBridge.getDeviceTelemetryJson());
      } catch (e) {}
    }
    return { deviceName: "Android Device (Offline)", batteryTempC: 36.2, batteryPct: 85, ramTotalMB: 8192, ramAvailMB: 3400, overlayGranted: false, dndGranted: false };
  }

  function loadDB() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (raw) return JSON.parse(raw);
    } catch (e) {}
    const real = loadRealGamesFromBridge();
    const db = {
      games: real || DEFAULT_GAMES,
      configs: {},
      sessions: [
        { date: "T2", minutes: 45 }, { date: "T3", minutes: 60 }, { date: "T4", minutes: 35 },
        { date: "T5", minutes: 80 }, { date: "T6", minutes: 95 }, { date: "T7", minutes: 110 }, { date: "CN", minutes: 40 },
      ],
      todayMinutes: 25,
      dailyLimitMinutes: 120,
      bonusMinutes: 0,
      remoteLocked: false,
      curfewEnabled: true,
      curfewStart: "22:00",
      curfewEnd: "06:00",
      parentPin: "123456",
      backups: [
        { BackupID: 1, GameID: 1, Title: "Liên Quân Mobile", BackupDate: new Date().toISOString().slice(0, 16).replace("T", " "), FileSizeMB: 42.5, Encryption: "AES-256", Status: "OK" },
      ],
      announcements: [
        { AnnouncementID: 1, Title: "Chào mừng đến với GameSpace Turbo", Message: "Ứng dụng đang chạy chế độ Android Native Offline — tự quét game thật, dọn RAM và bật thanh nổi trực tiếp trên máy!", CreatedAt: new Date().toISOString().slice(0, 16).replace("T", " ") },
      ],
      users: [
        { UserID: 1, FullName: "Player Local", Email: "player@gamebooster.vn", Role: "Player", IsActive: 1 },
        { UserID: 2, FullName: "Phụ huynh", Email: "guardian@gamebooster.vn", Role: "Guardian", IsActive: 1 },
        { UserID: 3, FullName: "Quản trị viên", Email: "admin@gamebooster.vn", Role: "Admin", IsActive: 1 },
      ],
      currentUser: { UserID: 1, FullName: "Player Local", Email: "player@gamebooster.vn", Role: "Player" },
      lastBoost: null,
    };
    saveDB(db);
    return db;
  }

  function saveDB(db) {
    try { localStorage.setItem(STORAGE_KEY, JSON.stringify(db)); } catch (e) {}
  }

  function playerStatus(db) {
    const t = getTelemetry();
    const limit = (db.dailyLimitMinutes || 120) + (db.bonusMinutes || 0);
    const today = db.todayMinutes || 0;
    const remain = Math.max(0, limit - today);
    const locked = Boolean(db.remoteLocked || remain <= 0);
    return {
      isLockedNow: locked,
      lockReason: db.remoteLocked ? "Phụ huynh đã khóa máy từ xa" : (remain <= 0 ? "Đã hết hạn mức giờ chơi hôm nay" : ""),
      todayMinutes: today,
      dailyLimitMinutes: limit,
      remainingMinutes: remain,
      bonusMinutes: db.bonusMinutes || 0,
      maxBatteryTemp: t.batteryTempC,
      batteryLevelPct: t.batteryPct,
      curfewEnabled: db.curfewEnabled,
      curfewStart: db.curfewStart,
      curfewEnd: db.curfewEnd,
      remoteLocked: Boolean(db.remoteLocked),
    };
  }

  function jsonRes(obj, status) {
    return new Response(JSON.stringify(obj), {
      status: status || 200,
      headers: { "Content-Type": "application/json" },
    });
  }

  function decorateGame(db, g) {
    const c = db.configs[g.GameID] || {};
    return Object.assign({}, g, {
      UserBoostMode: c.boostMode || g.RecommendedProfile || "MaxPerformance",
      BlockNotification: c.blockNotification !== undefined ? c.blockNotification : 1,
      LockBrightness: c.lockBrightness !== undefined ? c.lockBrightness : 0,
      LockRotation: c.lockRotation !== undefined ? c.lockRotation : 1,
      RefreshRate: c.refreshRate || 90,
      TouchSensitivity: c.touchSensitivity || 85,
      VoiceChanger: c.voiceChanger || "Off",
      CrosshairStyle: c.crosshairStyle || "Off",
    });
  }

  const origFetch = window.fetch ? window.fetch.bind(window) : null;

  window.fetch = async function (input, init) {
    const urlStr = typeof input === "string" ? input : (input && input.url ? input.url : "");
    if (!urlStr.includes("/api/")) {
      return origFetch ? origFetch(input, init) : new Response("", { status: 404 });
    }

    const qIdx = urlStr.indexOf("?");
    const rawPath = qIdx >= 0 ? urlStr.slice(0, qIdx) : urlStr;
    const path = rawPath.slice(rawPath.indexOf("/api/"));
    const qs = new URLSearchParams(qIdx >= 0 ? urlStr.slice(qIdx + 1) : "");
    const method = ((init && init.method) || "GET").toUpperCase();
    let body = {};
    if (init && init.body) {
      try { body = JSON.parse(init.body); } catch (e) {}
    }

    const db = loadDB();
    const tel = getTelemetry();

    // GET endpoints
    if (method === "GET") {
      if (path === "/api/health") return jsonRes({ status: "ok", mode: "android-offline" });
      if (path === "/api/device/status") {
        return jsonRes({
          deviceName: tel.deviceName,
          batteryTempC: tel.batteryTempC,
          batteryPct: tel.batteryPct,
          lastSyncAt: new Date().toISOString(),
          isRealDevice: hasBridge,
        });
      }
      if (path === "/api/auth/me") return jsonRes({ user: db.currentUser || db.users[0] });
      if (path === "/api/player/status") return jsonRes(playerStatus(db));
      if (path === "/api/games") {
        const genre = qs.get("genre") || "ALL";
        const search = (qs.get("q") || "").trim().toLowerCase();
        const includeHidden = qs.get("include_hidden") === "1";
        let rows = db.games.filter(g => g.IsInstalled !== 0);
        if (!includeHidden) rows = rows.filter(g => !g.IsHidden);
        if (genre && genre !== "ALL") rows = rows.filter(g => g.Genre === genre);
        if (search) rows = rows.filter(g => g.Title.toLowerCase().includes(search) || g.PackageName.toLowerCase().includes(search));
        rows.sort((a, b) => (b.IsPinned || 0) - (a.IsPinned || 0) || a.GameID - b.GameID);
        return jsonRes({ games: rows.map(g => decorateGame(db, g)) });
      }
      if (path === "/api/stats") {
        return jsonRes({
          weekly: db.sessions,
          todayMinutes: db.todayMinutes,
          maxBatteryTemp: tel.batteryTempC,
          totalGames: db.games.length,
        });
      }
      if (path === "/api/backups") return jsonRes({ backups: db.backups });
      if (path === "/api/announcements") return jsonRes({ announcements: db.announcements });
      if (path === "/api/guardian/overview") {
        return jsonRes({
          control: playerStatus(db),
          weekly: db.sessions,
          games: db.games.map(g => decorateGame(db, g)),
        });
      }
      if (path === "/api/admin/overview") {
        return jsonRes({
          kpis: {
            users: db.users.length,
            games: db.games.length,
            sessions: db.sessions.length,
            backups: db.backups.length,
          },
          games: db.games,
          users: db.users,
          announcements: db.announcements,
        });
      }
      return jsonRes({});
    }

    // POST endpoints
    if (method === "POST") {
      if (path === "/api/auth/login") {
        const email = (body.email || "").toLowerCase();
        const found = db.users.find(u => u.Email.toLowerCase() === email) || db.users[0];
        db.currentUser = { UserID: found.UserID, FullName: found.FullName, Email: found.Email, Role: found.Role };
        saveDB(db);
        return jsonRes({ token: "offline-token", user: db.currentUser });
      }
      if (path === "/api/auth/register") {
        const id = db.users.length + 1;
        const u = { UserID: id, FullName: body.fullName || "Player", Email: body.email || "user@local", Role: "Player", IsActive: 1 };
        db.users.push(u);
        db.currentUser = u;
        saveDB(db);
        return jsonRes({ token: "offline-token", user: u }, 201);
      }
      if (path === "/api/games/scan") {
        const real = loadRealGamesFromBridge();
        if (real && real.length > 0) {
          db.games = real;
          saveDB(db);
          return jsonRes({ found: real.length, message: `Đã quét được ${real.length} game thật trên thiết bị!` });
        }
        return jsonRes({ found: db.games.length, message: `Hiển thị ${db.games.length} game (chưa phát hiện game mới trên máy).` });
      }
      if (path === "/api/games/custom") {
        const id = (db.games.reduce((m, g) => Math.max(m, g.GameID), 0) || 0) + 1;
        const genre = body.genre || "Casual";
        db.games.push({
          GameID: id,
          PackageName: body.packageName || `com.custom.game${id}`,
          Title: body.title || "Game Mới",
          Genre: genre,
          SizeMB: 1024,
          CoverImage: pickCover(genre, body.packageName, body.title),
          RecommendedProfile: "Balanced",
          IsPinned: 0, IsHidden: 0, IsInstalled: 1, IsBlockedByGuardian: 0, TotalPlayMinutes: 0,
        });
        saveDB(db);
        return jsonRes({ gameId: id, title: body.title }, 201);
      }
      if (path === "/api/booster/run") {
        const gameId = Number(body.gameId || 1);
        const game = db.games.find(g => g.GameID === gameId) || db.games[0];
        const st = playerStatus(db);
        if (st.isLockedNow) return jsonRes({ error: "Game Space đang bị khóa bởi Phụ huynh hoặc hết giờ chơi!" }, 423);
        if (game && game.IsBlockedByGuardian) return jsonRes({ error: `Phụ huynh đã tạm khóa game ${game.Title}!` }, 423);

        const mode = body.boostMode || "MaxPerformance";
        const refreshRate = Number(body.refreshRate || 120);
        const blockNotif = body.blockNotification !== false ? 1 : 0;
        db.configs[gameId] = {
          boostMode: mode,
          blockNotification: blockNotif,
          lockBrightness: body.lockBrightness ? 1 : 0,
          lockRotation: body.lockRotation !== false ? 1 : 0,
          refreshRate,
          touchSensitivity: Number(body.touchSensitivity || 90),
          voiceChanger: body.voiceChanger || "Off",
          crosshairStyle: body.crosshairStyle || "CyanDot",
        };
        saveDB(db);

        let killed = 6;
        if (hasBridge && typeof window.AndroidBridge.boostAndLaunchGame === "function" && game) {
          try {
            killed = window.AndroidBridge.boostAndLaunchGame(game.PackageName, Boolean(blockNotif)) || 6;
          } catch (e) {}
        }

        const ramFreedPct = mode === "MaxPerformance" ? 34 : 21;
        const ramFreedMB = mode === "MaxPerformance" ? Math.max(950, killed * 120) : Math.max(580, killed * 80);
        const targetFPS = mode === "MaxPerformance" && refreshRate >= 120 ? 120 : (mode === "MaxPerformance" ? 90 : (mode === "Balanced" ? 60 : 45));
        return jsonRes({
          boostMode: mode,
          ramFreedPct,
          ramFreedMB,
          pingMs: 18,
          pausedProcesses: ["TikTok", "Facebook", "Shopee", "Chrome", "Zalo BG", "Instagram"],
          dndActive: Boolean(blockNotif),
          refreshRate,
          targetFPS,
          touchSensitivity: Number(body.touchSensitivity || 90),
          voiceChanger: body.voiceChanger || "Off",
          crosshairStyle: body.crosshairStyle || "CyanDot",
        });
      }
      if (path === "/api/sessions") {
        const mins = Math.max(1, Math.round((Number(body.durationSeconds || 60)) / 60));
        db.todayMinutes = (db.todayMinutes || 0) + mins;
        saveDB(db);
        return jsonRes({ status: "recorded" }, 201);
      }
      if (path === "/api/parental/verify-pin") {
        const valid = String(body.pin || "") === String(db.parentPin || "123456");
        if (valid) { db.remoteLocked = false; saveDB(db); }
        return jsonRes({ valid }, valid ? 200 : 401);
      }
      if (path === "/api/guardian/bonus-time") {
        db.bonusMinutes = (db.bonusMinutes || 0) + Number(body.minutes || 15);
        saveDB(db);
        return jsonRes({ control: playerStatus(db) });
      }
      if (path === "/api/guardian/block-game") {
        const g = db.games.find(x => x.GameID === Number(body.gameId));
        if (g) { g.IsBlockedByGuardian = body.blocked ? 1 : 0; saveDB(db); }
        return jsonRes({ updated: true });
      }
      if (path === "/api/backups") {
        const g = db.games.find(x => x.GameID === Number(body.gameId)) || db.games[0];
        const bid = db.backups.length + 1;
        const b = {
          BackupID: bid,
          GameID: g ? g.GameID : 1,
          Title: g ? g.Title : "Game",
          BackupDate: new Date().toISOString().slice(0, 16).replace("T", " "),
          FileSizeMB: 38.4,
          Encryption: "AES-256",
          Status: "OK",
        };
        db.backups.unshift(b);
        saveDB(db);
        return jsonRes({ backupId: bid, encryption: "AES-256", fileSizeMB: 38.4, backupDate: b.BackupDate }, 201);
      }
      if (path.startsWith("/api/backups/") && path.endsWith("/restore")) {
        return jsonRes({ restored: true, title: "Save Game" });
      }
      if (path === "/api/admin/games") {
        const id = (db.games.reduce((m, g) => Math.max(m, g.GameID), 0) || 0) + 1;
        const genre = body.genre || "Casual";
        db.games.push({
          GameID: id, PackageName: body.packageName || `com.game.${id}`, Title: body.title || "Game",
          Genre: genre, SizeMB: Number(body.sizeMB || 1024), CoverImage: pickCover(genre, body.packageName, body.title),
          RecommendedProfile: body.recommendedProfile || "Balanced", IsPinned: 0, IsHidden: 0, IsInstalled: 1, IsBlockedByGuardian: 0, TotalPlayMinutes: 0,
        });
        saveDB(db);
        return jsonRes({ gameId: id }, 201);
      }
      if (path === "/api/admin/announcements") {
        db.announcements.unshift({
          AnnouncementID: db.announcements.length + 1,
          Title: body.title || "Thông báo",
          Message: body.message || "",
          CreatedAt: new Date().toISOString().slice(0, 16).replace("T", " "),
        });
        saveDB(db);
        return jsonRes({ sent: true }, 201);
      }
      return jsonRes({ ok: true });
    }

    // PUT / PATCH / DELETE
    if (method === "PUT" && path === "/api/guardian/settings") {
      if (body.dailyLimitMinutes !== undefined) db.dailyLimitMinutes = Number(body.dailyLimitMinutes);
      if (body.remoteLocked !== undefined) db.remoteLocked = Boolean(body.remoteLocked);
      if (body.curfewEnabled !== undefined) db.curfewEnabled = Boolean(body.curfewEnabled);
      if (body.curfewStart) db.curfewStart = body.curfewStart;
      if (body.curfewEnd) db.curfewEnd = body.curfewEnd;
      if (body.newPin && String(body.newPin).length === 6) db.parentPin = String(body.newPin);
      saveDB(db);
      return jsonRes({ saved: true, control: playerStatus(db) });
    }
    if (method === "PATCH" && path.startsWith("/api/games/")) {
      const gid = Number(path.split("/")[3]);
      const g = db.games.find(x => x.GameID === gid);
      if (g) {
        if (body.isPinned !== undefined) g.IsPinned = body.isPinned ? 1 : 0;
        if (body.isHidden !== undefined) g.IsHidden = body.isHidden ? 1 : 0;
        saveDB(db);
      }
      return jsonRes({ updated: true });
    }
    if (method === "DELETE" && path.startsWith("/api/backups/")) {
      const bid = Number(path.split("/")[3]);
      db.backups = db.backups.filter(b => b.BackupID !== bid);
      saveDB(db);
      return jsonRes({ deleted: true });
    }
    if (method === "DELETE" && path.startsWith("/api/admin/games/")) {
      const gid = Number(path.split("/")[4]);
      db.games = db.games.filter(g => g.GameID !== gid);
      saveDB(db);
      return jsonRes({ deleted: true });
    }
    return jsonRes({ ok: true });
  };
})();
