class GameSpaceTurboApp {
  constructor() {
    this.token = localStorage.getItem("gb_token") || "";
    this.user = null;
    this.games = [];
    this.selectedGameId = null;
    this.genre = "ALL";
    this.boostMode = "MaxPerformance";
    this.playerStatus = null;
    this.guardianData = null;
    this.deferredPrompt = null;
    this.ingameTimer = null;
    this.ingameSeconds = 0;
  }

  async init() {
    this.registerServiceWorker();
    this.bindEvents();
    setTimeout(() => document.getElementById("bootSplash").classList.add("hide"), 1050);

    window.addEventListener("beforeinstallprompt", (e) => {
      e.preventDefault();
      this.deferredPrompt = e;
      document.getElementById("btnPwaPrompt").classList.remove("hidden");
    });

    await this.checkAuth();
    await this.loadAnnouncements();
    await this.renderRoleWorkspace();
    this.startDeviceSyncPolling();
    setInterval(() => {
      const d = new Date();
      document.getElementById("mobileClock").textContent = d.toTimeString().slice(0, 5);
    }, 10000);
  }

  startDeviceSyncPolling() {
    this.lastSeenSyncAt = null;
    setInterval(async () => {
      try {
        const st = await this.api("/api/device/status");
        const el = document.getElementById("syncStatusText");
        if (el) {
          el.textContent = st.lastSyncAt
            ? `✅ Đồng bộ từ: ${st.deviceName} · ${new Date(st.lastSyncAt).toLocaleTimeString("vi-VN")}`
            : `🔄 Web Demo • Sẵn sàng đồng bộ với app Android thật (5s/lần)`;
        }
        if (st.lastSyncAt && st.lastSyncAt !== this.lastSeenSyncAt) {
          const isInitial = this.lastSeenSyncAt === null;
          this.lastSeenSyncAt = st.lastSyncAt;
          if (!isInitial) {
            if (st.events && st.events[0]) this.toast(`📲 ${st.events[0].message}`);
            if (!this.user || this.user.Role === "User") {
              await this.loadGames();
              await this.loadPlayerStatus();
            }
          }
        }
      } catch {}
    }, 5000);
  }

  registerServiceWorker() {
    if ("serviceWorker" in navigator) {
      navigator.serviceWorker.register("/sw.js").catch(() => {});
    }
  }

  headers() {
    const h = { "Content-Type": "application/json" };
    if (this.token) h["Authorization"] = `Bearer ${this.token}`;
    return h;
  }

  async api(path, opts = {}) {
    const res = await fetch(path, { ...opts, headers: { ...this.headers(), ...(opts.headers || {}) } });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(data.error || `HTTP ${res.status}`);
    return data;
  }

  toast(msg, isError = false) {
    const box = document.getElementById("toastContainer");
    const el = document.createElement("div");
    el.className = "toast";
    if (isError) el.style.borderLeftColor = "#EF4444";
    el.textContent = msg;
    box.appendChild(el);
    setTimeout(() => el.remove(), 3500);
  }

  openModal(id) { document.getElementById(id).classList.add("open"); }
  closeModal(id) { document.getElementById(id).classList.remove("open"); }

  bindEvents() {
    document.getElementById("btnAccountSwitch").addEventListener("click", () => this.openModal("authModal"));
    document.getElementById("btnInstallApp").addEventListener("click", () => this.openModal("installModal"));
    document.getElementById("btnNotifs").addEventListener("click", () => this.openModal("notifModal"));
    document.getElementById("btnViewWeb").addEventListener("click", () => this.setViewMode("web"));
    document.getElementById("btnViewMobile").addEventListener("click", () => this.setViewMode("mobile"));
    document.getElementById("btnSimInstall").addEventListener("click", () => this.simulatePhoneInstall());
    document.getElementById("rngDrawerBright").addEventListener("input", (e) => {
      const v = e.target.value;
      document.getElementById("drBrightVal").textContent = `${v}%`;
      document.getElementById("ingameBg").style.filter = `brightness(${v / 100})`;
    });
    document.getElementById("btnPwaPrompt").addEventListener("click", async () => {
      if (!this.deferredPrompt) return;
      this.deferredPrompt.prompt();
      await this.deferredPrompt.userChoice;
      this.deferredPrompt = null;
      document.getElementById("btnPwaPrompt").classList.add("hidden");
    });

    // Auth
    document.getElementById("btnAuthLogin").addEventListener("click", () => {
      this.quickLogin(document.getElementById("authEmail").value, document.getElementById("authPassword").value);
    });
    document.getElementById("btnAuthLogout").addEventListener("click", () => {
      this.token = "";
      this.user = null;
      localStorage.removeItem("gb_token");
      this.closeModal("authModal");
      this.toast("Đã chuyển về tài khoản Player Offline.");
      this.renderRoleWorkspace();
    });

    // Player bottom nav
    document.querySelectorAll("#playerBottomNav .nav-item[data-ptab]").forEach((btn) =>
      btn.addEventListener("click", () => {
        document.querySelectorAll("#playerBottomNav .nav-item").forEach((n) => n.classList.remove("active"));
        btn.classList.add("active");
        const t = btn.dataset.ptab;
        document.getElementById("p-tab-space").classList.toggle("hidden", t !== "space");
        document.getElementById("p-tab-cloud").classList.toggle("hidden", t !== "cloud");
        if (t === "cloud") this.loadBackups();
      })
    );

    // Genre filters
    document.querySelectorAll("#genreFilters .pill").forEach((p) =>
      p.addEventListener("click", () => {
        document.querySelectorAll("#genreFilters .pill").forEach((x) => x.classList.remove("active"));
        p.classList.add("active");
        this.genre = p.dataset.genre;
        this.loadGames();
      })
    );

    // Mode pills
    document.querySelectorAll("#modePills .mode-pill").forEach((m) =>
      m.addEventListener("click", () => {
        document.querySelectorAll("#modePills .mode-pill").forEach((x) => x.classList.remove("active"));
        m.classList.add("active");
        this.boostMode = m.dataset.mode;
      })
    );

    document.getElementById("rngTouch").addEventListener("input", (e) => {
      document.getElementById("touchVal").textContent = `${e.target.value}%`;
    });

    document.getElementById("btnLaunchHero").addEventListener("click", () => this.launchSelectedGame());
    document.getElementById("btnExitGame").addEventListener("click", () => this.exitInGame());
    document.getElementById("btnScanGames").addEventListener("click", () => this.scanGames());
    document.getElementById("btnAddCustom").addEventListener("click", () => this.openModal("customGameModal"));
    document.getElementById("btnSaveCustomGame").addEventListener("click", () => this.saveCustomGame());
    document.getElementById("btnBackupNow").addEventListener("click", () => this.createBackup());
    document.getElementById("btnUnlockPin").addEventListener("click", () => this.unlockWithPin());

    // Guardian events
    document.getElementById("btnSaveGuardian").addEventListener("click", () => this.saveGuardian());
    document.getElementById("btnBonus15").addEventListener("click", () => this.addBonusTime(15));
    document.getElementById("btnBonus30").addEventListener("click", () => this.addBonusTime(30));
    document.getElementById("btnRemoteLockToggle").addEventListener("click", () => this.toggleRemoteLock());
    document.getElementById("btnExportPng").addEventListener("click", () => this.exportGuardianPng());

    // Admin events
    document.getElementById("btnAdminAddGame").addEventListener("click", () => this.adminAddGame());
    document.getElementById("btnAdminSendNotif").addEventListener("click", () => this.adminSendNotif());
  }

  async checkAuth() {
    if (!this.token) { this.user = null; return; }
    try {
      const res = await this.api("/api/auth/me");
      this.user = res.user;
    } catch {
      this.token = "";
      localStorage.removeItem("gb_token");
      this.user = null;
    }
  }

  async quickLogin(email, password) {
    try {
      const res = await this.api("/api/auth/login", {
        method: "POST",
        body: JSON.stringify({ provider: "password", email, password }),
      });
      this.token = res.token;
      this.user = res.user;
      localStorage.setItem("gb_token", this.token);
      this.closeModal("authModal");
      this.toast(`Đã đăng nhập: ${this.user.DisplayName} (${this.user.Role})`);
      await this.renderRoleWorkspace();
    } catch (e) {
      this.toast(e.message, true);
    }
  }

  async renderRoleWorkspace() {
    const role = this.user ? this.user.Role : "User";
    const chip = document.getElementById("roleBadge");
    chip.className = "role-chip";

    document.getElementById("workspace-player").classList.add("hidden");
    document.getElementById("workspace-guardian").classList.add("hidden");
    document.getElementById("workspace-admin").classList.add("hidden");
    document.getElementById("playerBottomNav").classList.add("hidden");
    document.getElementById("edgeHandle").classList.add("hidden");
    document.getElementById("playerTimePill").classList.add("hidden");

    if (role === "Guardian") {
      chip.textContent = "PHỤ HUYNH";
      chip.classList.add("guardian");
      document.getElementById("workspace-guardian").classList.remove("hidden");
      await this.loadGuardianOverview();
    } else if (role === "Admin") {
      chip.textContent = "ADMIN";
      chip.classList.add("admin");
      document.getElementById("workspace-admin").classList.remove("hidden");
      await this.loadAdminOverview();
    } else {
      chip.textContent = "PLAYER";
      document.getElementById("workspace-player").classList.remove("hidden");
      document.getElementById("playerBottomNav").classList.remove("hidden");
      document.getElementById("edgeHandle").classList.remove("hidden");
      document.getElementById("playerTimePill").classList.remove("hidden");
      await this.loadPlayerStatus();
      await this.loadGames();
    }
  }

  // ==================== PLAYER METHODS ====================
  async loadPlayerStatus() {
    const s = await this.api("/api/player/status");
    this.playerStatus = s;
    const pill = document.getElementById("playerTimePill");
    if (s.isLockedNow) {
      pill.textContent = "🔒 Đang bị khóa";
      pill.className = "badge badge-danger";
      document.getElementById("playerLockBanner").classList.remove("hidden");
      document.getElementById("playerWarnBanner").classList.add("hidden");
    } else {
      pill.textContent = `⏳ Còn ${s.remainingMinutes} phút`;
      pill.className = s.remainingMinutes <= 15 ? "badge badge-warn" : "badge badge-ok";
      document.getElementById("playerLockBanner").classList.add("hidden");
      document.getElementById("playerWarnBanner").classList.toggle("hidden", s.remainingMinutes > 5);
    }
  }

  async loadGames() {
    const res = await this.api(`/api/games?genre=${this.genre}`);
    this.games = res.games;
    if (!this.games.length) return;
    if (!this.selectedGameId || !this.games.some((g) => g.GameID === this.selectedGameId)) {
      this.selectedGameId = this.games[0].GameID;
    }
    this.renderGameDock();
    this.renderHero();
    document.getElementById("selBackupGame").innerHTML = this.games
      .map((g) => `<option value="${g.GameID}">${g.Title}</option>`)
      .join("");
  }

  renderGameDock() {
    const dock = document.getElementById("gameDock");
    dock.innerHTML = this.games
      .map(
        (g) => `
      <div class="dock-item ${g.GameID === this.selectedGameId ? "active" : ""} ${g.IsBlockedByGuardian ? "blocked" : ""}"
           onclick="app.selectGame(${g.GameID})">
        <img src="${g.CoverImage}" alt="${g.Title}" />
        <div class="dock-label">${g.Title}</div>
      </div>`
      )
      .join("");
  }

  selectGame(id) {
    this.selectedGameId = id;
    this.renderGameDock();
    this.renderHero();
  }

  renderHero() {
    const g = this.games.find((x) => x.GameID === this.selectedGameId) || this.games[0];
    if (!g) return;
    document.getElementById("heroBg").src = g.CoverImage;
    document.getElementById("heroTitle").textContent = g.Title;
    document.getElementById("heroGenre").textContent = g.Genre;
    document.getElementById("heroPub").textContent = g.Publisher || "Mobile Studio";
    document.getElementById("heroSize").textContent = `${(g.SizeMB / 1024).toFixed(1)} GB`;
    document.getElementById("heroPkg").textContent = g.PackageName;
    document.getElementById("heroMode").textContent = `${g.RefreshRate || 120}Hz`;
    document.getElementById("heroPing").textContent = `${14 + (g.GameID * 3) % 15} ms`;
    document.getElementById("heroTemp").textContent = `${(36.8 + (g.GameID % 4) * 0.7).toFixed(1)}°C`;
    document.getElementById("turboHero").style.borderColor = g.AccentColor || "rgba(6,182,212,0.4)";
  }

  async launchSelectedGame() {
    const g = this.games.find((x) => x.GameID === this.selectedGameId) || this.games[0];
    if (!g) return;
    try {
      const boost = await this.api("/api/booster/run", {
        method: "POST",
        body: JSON.stringify({
          gameId: g.GameID,
          boostMode: this.boostMode,
          blockNotification: document.getElementById("chkDnd").checked,
          lockBrightness: document.getElementById("chkLockScreen").checked,
          lockRotation: document.getElementById("chkLockScreen").checked,
          refreshRate: parseInt(document.getElementById("selRefreshRate").value, 10),
          touchSensitivity: parseInt(document.getElementById("rngTouch").value, 10),
          voiceChanger: document.getElementById("selVoice").value,
          crosshairStyle: document.getElementById("selCrosshair").value,
        }),
      });
      await this.playLaunchAnimation(g, boost);
    } catch (e) {
      this.toast(e.message, true);
    }
  }

  async playLaunchAnimation(game, boost) {
    const ov = document.getElementById("launchOverlay");
    const stepEl = document.getElementById("launchStep");
    const barEl = document.getElementById("launchBar");
    const pctEl = document.getElementById("launchPct");
    document.getElementById("launchBg").src = game.CoverImage;
    ov.classList.add("open");

    const steps = [
      { pct: 24, text: `Đang dọn RAM nền (+${boost.ramFreedMB} MB)...` },
      { pct: 55, text: `Biên dịch GPU Shader & ${boost.refreshRate}Hz...` },
      { pct: 80, text: `Ổn định mạng: Ping ${boost.pingMs} ms (Anti-Lag)...` },
      { pct: 100, text: `Kích hoạt DND & mở ${game.Title}!` },
    ];
    for (const s of steps) {
      stepEl.textContent = s.text;
      barEl.style.width = `${s.pct}%`;
      pctEl.textContent = `${s.pct}%`;
      await new Promise((r) => setTimeout(r, 520));
    }
    ov.classList.remove("open");
    this.openInGameStage(game, boost);
  }

  openInGameStage(game, boost) {
    document.getElementById("ingameBg").src = game.CoverImage;
    document.getElementById("igTitle").textContent = game.Title;
    document.getElementById("igFps").textContent = boost.targetFPS;
    document.getElementById("igPing").textContent = `${boost.pingMs}ms`;
    document.getElementById("drVoice").textContent = boost.voiceChanger;
    document.getElementById("drCross").textContent = boost.crosshairStyle;
    const ch = document.getElementById("crosshairEl");
    ch.className = `crosshair ${boost.crosshairStyle}`;
    document.getElementById("ingameStage").classList.add("open");

    this.ingameSeconds = 0;
    if (this.ingameTimer) clearInterval(this.ingameTimer);
    this.ingameTimer = setInterval(() => {
      this.ingameSeconds++;
      const mm = String(Math.floor(this.ingameSeconds / 60)).padStart(2, "0");
      const ss = String(this.ingameSeconds % 60).padStart(2, "0");
      const fps = Math.max(45, Math.round(boost.targetFPS - Math.random() * 4));
      const temp = (38.2 + Math.random() * 3.8).toFixed(1);
      document.getElementById("igTimer").textContent = `${mm}:${ss}`;
      document.getElementById("igFps").textContent = fps;
      document.getElementById("igTemp").textContent = `${temp}°C`;
      document.getElementById("drFps").textContent = fps;
      document.getElementById("drTemp").textContent = `${temp}°C`;
      document.getElementById("drCpu").textContent = `${Math.round(32 + Math.random() * 25)}%`;
    }, 1000);
  }

  setViewMode(mode) {
    const isMob = mode === "mobile";
    document.body.classList.toggle("mobile-frame-mode", isMob);
    document.getElementById("btnViewWeb").classList.toggle("active", !isMob);
    document.getElementById("btnViewMobile").classList.toggle("active", isMob);
    this.toast(isMob ? "📱 Chế độ khung Điện thoại Android" : "🖥️ Chế độ giao diện Web đầy đủ");
  }

  async simulatePhoneInstall() {
    const res = await this.api("/api/device/simulate-install", { method: "POST" });
    if (res.installed) {
      this.toast(`📲 Máy vừa tải "${res.installed}" — Đã tự đồng bộ vào Game Space!`);
      await this.loadGames();
      this.selectGame(this.games.find((g) => g.PackageName === res.packageName)?.GameID || this.selectedGameId);
    } else {
      this.toast(res.message || "Đã đồng bộ hết game mẫu.");
    }
  }

  captureScreenshot() {
    const img = document.getElementById("ingameBg");
    const c = document.createElement("canvas");
    c.width = 800; c.height = 450;
    const ctx = c.getContext("2d");
    try { ctx.drawImage(img, 0, 0, 800, 450); } catch { ctx.fillStyle = "#090D16"; ctx.fillRect(0, 0, 800, 450); }
    ctx.fillStyle = "rgba(9,13,22,0.72)";
    ctx.fillRect(16, 16, 360, 42);
    ctx.fillStyle = "#22D3EE";
    ctx.font = "bold 18px Inter, sans-serif";
    ctx.fillText(`${document.getElementById("igTitle").textContent} • ${document.getElementById("igFps").textContent} FPS`, 28, 43);
    const a = document.createElement("a");
    a.download = `gameturbo_shot_${Date.now()}.png`;
    a.href = c.toDataURL("image/png");
    a.click();
    this.toast("📸 Đã lưu ảnh chụp màn hình game (PNG)!");
  }

  async exitInGame() {
    clearInterval(this.ingameTimer);
    document.getElementById("ingameStage").classList.remove("open");
    const game = this.games.find((x) => x.GameID === this.selectedGameId);
    const playedSeconds = Math.max(10, this.ingameSeconds);
    const playedMinutes = Math.max(1, Math.round(playedSeconds / 60));
    await this.api("/api/device/sync-session", {
      method: "POST",
      body: JSON.stringify({
        packageName: game ? game.PackageName : "com.garena.game.kgvn",
        durationSeconds: playedSeconds,
        avgFPS: parseFloat(document.getElementById("igFps").textContent) || 90,
        maxBatteryTemp: parseFloat(document.getElementById("igTemp").textContent) || 40.2,
      }),
    });
    this.toast(`⏱ Đã đồng bộ thời gian chơi thực: ${this.ingameSeconds}s (${playedMinutes} phút).`);
    await this.loadPlayerStatus();
  }

  toggleTurboDrawer(open) {
    document.getElementById("turboDrawerBackdrop").classList.toggle("open", open);
  }

  quickCleanRam() {
    this.toast("🧹 Đã giải phóng +1,240 MB RAM nền thành công!");
  }

  toggleTile(el, name) {
    el.classList.toggle("active");
    this.toast(`${name}: ${el.classList.contains("active") ? "BẬT" : "TẮT"}`);
  }

  cycleCrosshair() {
    const styles = ["Off", "CyanDot", "ProCross", "RedRing"];
    const sel = document.getElementById("selCrosshair");
    const next = styles[(styles.indexOf(sel.value) + 1) % styles.length];
    sel.value = next;
    document.getElementById("crosshairEl").className = `crosshair ${next}`;
    document.getElementById("drCross").textContent = next;
    this.toast(`Crosshair: ${next}`);
  }

  async scanGames() {
    const res = await this.api("/api/games/scan", { method: "POST" });
    this.toast(`🔍 Quét ${res.scannedPackages} gói (${res.scanDurationMs}ms) — Khớp ${res.matchedGames} game!`);
    await this.loadGames();
  }

  async saveCustomGame() {
    try {
      await this.api("/api/games/custom", {
        method: "POST",
        body: JSON.stringify({
          title: document.getElementById("custTitle").value,
          packageName: document.getElementById("custPkg").value,
          genre: document.getElementById("custGenre").value,
        }),
      });
      this.closeModal("customGameModal");
      this.toast("Đã thêm game vào Game Space!");
      await this.loadGames();
    } catch (e) { this.toast(e.message, true); }
  }

  async unlockWithPin() {
    try {
      await this.api("/api/parental/verify-pin", {
        method: "POST",
        body: JSON.stringify({ pin: document.getElementById("unlockPinInput").value }),
      });
      this.closeModal("pinUnlockModal");
      this.toast("🔓 Đã mở khóa & cộng thêm 15 phút!");
      await this.loadPlayerStatus();
    } catch { this.toast("Sai mã PIN 6 số!", true); }
  }

  async loadBackups() {
    const el = document.getElementById("backupsList");
    if (!this.token) {
      el.innerHTML = `<p style="color:var(--muted);">Vui lòng đăng nhập tài khoản Player để sao lưu Save Game lên Cloud.</p>`;
      return;
    }
    const res = await this.api("/api/backups");
    el.innerHTML = `<table><thead><tr><th>Game</th><th>Mã hóa</th><th>Dung lượng</th><th>Ngày</th><th></th></tr></thead><tbody>
      ${res.backups.map((b) => `<tr><td>${b.Title}</td><td><span class="badge badge-ok">${b.EncryptionAlgo}</span></td><td>${b.FileSizeMB} MB</td><td>${new Date(b.BackupDate).toLocaleString("vi-VN")}</td>
      <td><button class="btn btn-sm btn-primary" onclick="app.restoreBackup(${b.BackupID})">Khôi phục</button></td></tr>`).join("")}
    </tbody></table>`;
  }

  async createBackup() {
    if (!this.token) return this.openModal("authModal");
    const res = await this.api("/api/backups", {
      method: "POST",
      body: JSON.stringify({ gameId: document.getElementById("selBackupGame").value }),
    });
    this.toast(`☁️ Đã sao lưu AES-256 (${res.fileSizeMB} MB)`);
    await this.loadBackups();
  }

  async restoreBackup(id) {
    if (!confirm("Xác nhận khôi phục bản sao lưu này?")) return;
    await this.api(`/api/backups/${id}/restore`, { method: "POST" });
    this.toast("✅ Khôi phục dữ liệu Save thành công!");
  }

  // ==================== GUARDIAN METHODS ====================
  async loadGuardianOverview() {
    const d = await this.api("/api/guardian/overview?period=7d");
    this.guardianData = d;
    const c = d.control;
    document.getElementById("gTodayMin").textContent = `${c.todayMinutes}m`;
    document.getElementById("gLimitMin").textContent = `${c.effectiveLimitToday}m`;
    document.getElementById("gRemainMin").textContent = `${c.remainingMinutes}m`;
    document.getElementById("gMaxTemp").textContent = `${d.stats.maxBatteryTemp}°C`;
    document.getElementById("gTempAlert").classList.toggle("hidden", !d.stats.tempWarning);
    document.getElementById("gEnabled").checked = c.isEnabled;
    document.getElementById("gDailyLimit").value = c.dailyLimitMinutes;
    document.getElementById("gWeekendLimit").value = c.weekendLimitMinutes;
    document.getElementById("gCurfewStart").value = c.curfewStart;
    document.getElementById("gCurfewEnd").value = c.curfewEnd;
    document.getElementById("btnRemoteLockToggle").textContent = c.remoteLocked ? "🔓 Mở khóa máy Player" : "🔒 Khóa máy từ xa";

    const maxM = Math.max(...d.stats.byGame.map((g) => g.Minutes), 1);
    document.getElementById("gStatsChart").innerHTML = d.stats.byGame
      .map((g) => `<div class="bar-row"><div class="bar-head"><span>${g.Title}</span><span>${g.Minutes}m · ${g.MaxTemp}°C</span></div><div class="bar-track"><div class="bar-fill" style="width:${Math.round((g.Minutes / maxM) * 100)}%"></div></div></div>`)
      .join("");

    document.getElementById("gGamesList").innerHTML = d.games
      .map(
        (g) => `
      <div style="display:flex; align-items:center; justify-content:space-between; gap:10px; padding:8px; background:#0B1120; border-radius:12px;">
        <div style="display:flex; align-items:center; gap:10px;">
          <img src="${g.CoverImage}" style="width:52px; height:32px; object-fit:cover; border-radius:6px;" />
          <div><strong style="font-size:13px;">${g.Title}</strong><div style="font-size:11px; color:var(--muted);">${g.Genre}</div></div>
        </div>
        <button class="btn btn-sm ${g.IsBlockedByGuardian ? "btn-emerald" : "btn-danger"}" onclick="app.toggleBlockGame(${g.GameID}, ${g.IsBlockedByGuardian ? 0 : 1})">
          ${g.IsBlockedByGuardian ? "Mở khóa" : "Khóa"}
        </button>
      </div>`
      )
      .join("");
  }

  async saveGuardian() {
    try {
      await this.api("/api/guardian/settings", {
        method: "PUT",
        body: JSON.stringify({
          isEnabled: document.getElementById("gEnabled").checked,
          dailyLimitMinutes: parseInt(document.getElementById("gDailyLimit").value, 10),
          weekendLimitMinutes: parseInt(document.getElementById("gWeekendLimit").value, 10),
          curfewStart: document.getElementById("gCurfewStart").value,
          curfewEnd: document.getElementById("gCurfewEnd").value,
          newPin: document.getElementById("gNewPin").value,
          remoteLocked: this.guardianData.control.remoteLocked,
        }),
      });
      this.toast("🛡️ Đã lưu cấu hình kiểm soát giờ chơi!");
      await this.loadGuardianOverview();
    } catch (e) { this.toast(e.message, true); }
  }

  async addBonusTime(min) {
    await this.api("/api/guardian/bonus-time", { method: "POST", body: JSON.stringify({ minutes: min }) });
    this.toast(`✅ Đã thưởng thêm +${min} phút cho Player!`);
    await this.loadGuardianOverview();
  }

  async toggleRemoteLock() {
    const next = !this.guardianData.control.remoteLocked;
    await this.api("/api/guardian/settings", {
      method: "PUT",
      body: JSON.stringify({
        isEnabled: this.guardianData.control.isEnabled,
        dailyLimitMinutes: this.guardianData.control.dailyLimitMinutes,
        weekendLimitMinutes: this.guardianData.control.weekendLimitMinutes,
        curfewStart: this.guardianData.control.curfewStart,
        curfewEnd: this.guardianData.control.curfewEnd,
        remoteLocked: next,
      }),
    });
    this.toast(next ? "🔒 Đã khóa Game Space của Player từ xa!" : "🔓 Đã mở khóa cho Player!");
    await this.loadGuardianOverview();
  }

  async toggleBlockGame(gid, block) {
    await this.api("/api/guardian/block-game", { method: "POST", body: JSON.stringify({ gameId: gid, isBlocked: !!block }) });
    this.toast(block ? "Đã khóa game đối với Player." : "Đã mở khóa game.");
    await this.loadGuardianOverview();
  }

  exportGuardianPng() {
    const s = this.guardianData.stats;
    const c = document.createElement("canvas");
    c.width = 720; c.height = 380;
    const ctx = c.getContext("2d");
    ctx.fillStyle = "#090D16"; ctx.fillRect(0, 0, 720, 380);
    ctx.fillStyle = "#10B981"; ctx.font = "bold 22px Inter"; ctx.fillText("Bao cao Phu huynh — GameSpace Turbo", 28, 44);
    ctx.fillStyle = "#94A3B8"; ctx.font = "14px Inter";
    ctx.fillText(`Hom nay: ${s.todayMinutes} phut | 7 ngay: ${s.totalMinutes} phut | Nhiet do Max: ${s.maxBatteryTemp}°C`, 28, 76);
    let y = 120;
    s.byGame.slice(0, 5).forEach((g) => {
      ctx.fillStyle = "#F8FAFC"; ctx.fillText(`${g.Title} — ${g.Minutes}m`, 28, y);
      ctx.fillStyle = "#06B6D4"; ctx.fillRect(28, y + 8, Math.min(640, g.Minutes * 4), 12);
      y += 48;
    });
    const a = document.createElement("a"); a.download = "guardian_report.png"; a.href = c.toDataURL(); a.click();
    this.toast("🖼️ Đã tải báo cáo PNG!");
  }

  // ==================== ADMIN METHODS ====================
  async loadAdminOverview() {
    const d = await this.api("/api/admin/overview");
    document.getElementById("aUsersCount").textContent = d.kpis.totalUsers;
    document.getElementById("aGamesCount").textContent = d.kpis.activeGames;
    document.getElementById("aSessionsCount").textContent = d.kpis.totalSessions;
    document.getElementById("aBackupsCount").textContent = d.kpis.totalBackups;

    document.getElementById("aUsersTable").innerHTML = `<table><thead><tr><th>Tên</th><th>Email</th><th>Vai trò</th><th>Trạng thái</th><th></th></tr></thead><tbody>
      ${d.users.map((u) => `<tr><td>${u.DisplayName}</td><td>${u.Email}</td><td>${u.Role}</td>
      <td>${u.IsLocked ? '<span class="badge badge-danger">Locked</span>' : '<span class="badge badge-ok">Active</span>'}</td>
      <td><button class="btn btn-sm btn-ghost" onclick="app.adminToggleUser(${u.UserID}, ${u.IsLocked ? 0 : 1})">${u.IsLocked ? "Mở" : "Khóa"}</button></td></tr>`).join("")}
    </tbody></table>`;

    document.getElementById("aGamesTable").innerHTML = `<table><thead><tr><th>Game</th><th>Package</th><th>Thể loại</th><th>Profile</th><th></th></tr></thead><tbody>
      ${d.games.map((g) => `<tr><td style="display:flex;align-items:center;gap:8px;"><img src="${g.CoverImage}" style="width:44px;height:26px;object-fit:cover;border-radius:4px;"/>${g.Title}</td>
      <td>${g.PackageName}</td><td>${g.Genre}</td><td><span class="badge">${g.RecommendedProfile}</span></td>
      <td><button class="btn btn-sm btn-danger" onclick="app.adminDeleteGame(${g.GameID})">Xóa</button></td></tr>`).join("")}
    </tbody></table>`;
  }

  async adminAddGame() {
    try {
      await this.api("/api/admin/games", {
        method: "POST",
        body: JSON.stringify({
          packageName: document.getElementById("aPkg").value,
          title: document.getElementById("aTitle").value,
          publisher: document.getElementById("aPub").value,
          genre: document.getElementById("aGenre").value,
          recommendedProfile: document.getElementById("aProfile").value,
        }),
      });
      this.toast("✅ Đã thêm game vào Catalog!");
      await this.loadAdminOverview();
    } catch (e) { this.toast(e.message, true); }
  }

  async adminDeleteGame(id) {
    if (!confirm("Xóa game này khỏi Catalog hệ thống?")) return;
    await this.api(`/api/admin/games/${id}`, { method: "DELETE" });
    this.toast("Đã xóa game.");
    await this.loadAdminOverview();
  }

  async adminToggleUser(uid, lock) {
    await this.api(`/api/admin/users/${uid}`, { method: "PATCH", body: JSON.stringify({ isLocked: !!lock }) });
    this.toast("Đã cập nhật trạng thái tài khoản.");
    await this.loadAdminOverview();
  }

  async adminSendNotif() {
    try {
      await this.api("/api/admin/announcements", {
        method: "POST",
        body: JSON.stringify({
          title: document.getElementById("aNotifTitle").value,
          message: document.getElementById("aNotifMsg").value,
        }),
      });
      this.toast("📢 Đã gửi thông báo toàn hệ thống!");
      await this.loadAnnouncements();
    } catch (e) { this.toast(e.message, true); }
  }

  async loadAnnouncements() {
    const res = await this.api("/api/announcements");
    document.getElementById("notifCount").textContent = res.announcements.length;
    document.getElementById("notifList").innerHTML = res.announcements
      .map((a) => `<div class="card" style="background:#0B1120;"><strong>${a.Title}</strong><p style="font-size:12px;color:var(--muted);margin-top:4px;">${a.Message}</p></div>`)
      .join("");
  }
}

const app = new GameSpaceTurboApp();
window.addEventListener("DOMContentLoaded", () => app.init());
