package com.example

object WebChatPage {

    fun buildHtml(appTitle: String): String {
        val safeTitle = appTitle
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

        return """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no" />
<title>$safeTitle</title>
<style>
  :root {
    --bg: #f4f6fa;
    --surface: #ffffff;
    --topbar: #0f172a;
    --primary: #1d4ed8;
    --primary-hover: #1e40af;
    --text: #0f172a;
    --muted: #64748b;
    --border: #e2e8f0;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif;
    background: var(--bg);
    color: var(--text);
    height: 100dvh;
    display: flex;
    flex-direction: column;
    overflow: hidden;
  }
  .topbar {
    background: var(--topbar);
    color: #fff;
    padding: 12px 16px;
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
  }
  .topbar-brand { display: flex; align-items: center; gap: 8px; }
  .brand-dot { width: 10px; height: 10px; border-radius: 50%; background: #3b82f6; }
  .topbar-title { font-size: 16px; font-weight: 700; letter-spacing: 0.2px; }
  .status-pill {
    font-size: 12px;
    padding: 4px 10px;
    border-radius: 999px;
    font-weight: 600;
    white-space: nowrap;
  }
  .status-ok { background: rgba(16, 185, 129, 0.2); color: #6ee7b7; }
  .status-warn { background: rgba(245, 158, 11, 0.2); color: #fcd34d; }
  .device-bar {
    background: var(--surface);
    border-bottom: 1px solid var(--border);
    padding: 8px 14px;
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 13px;
    color: var(--muted);
  }
  .device-bar input {
    flex: 1;
    min-width: 0;
    padding: 7px 10px;
    border: 1px solid var(--border);
    border-radius: 8px;
    font-size: 13px;
    color: var(--text);
    background: #f8fafc;
  }
  .device-bar button {
    padding: 7px 12px;
    border: 1px solid var(--border);
    border-radius: 8px;
    background: var(--surface);
    color: var(--text);
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
  }
  .device-bar button:hover { background: #f1f5f9; }
  .filter-strip {
    background: var(--surface);
    border-bottom: 1px solid var(--border);
    padding: 8px 14px;
    display: flex;
    align-items: center;
    gap: 8px;
    overflow-x: auto;
    white-space: nowrap;
  }
  .dev-chip {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    font-size: 12px;
    font-weight: 600;
    padding: 5px 11px;
    border-radius: 999px;
    border: 1px solid transparent;
    cursor: pointer;
  }
  .dev-chip.hidden-dev { opacity: 0.48; }
  .chat-list {
    flex: 1;
    overflow-y: auto;
    padding: 16px;
    display: flex;
    flex-direction: column;
    gap: 12px;
    position: relative;
  }
  .chat-list.drag-over::after {
    content: "松开以上传文件";
    position: fixed;
    inset: 16px;
    border: 2px dashed var(--primary);
    border-radius: 16px;
    background: rgba(29, 78, 216, 0.08);
    color: var(--primary);
    font-size: 18px;
    font-weight: 700;
    display: flex;
    align-items: center;
    justify-content: center;
    pointer-events: none;
    z-index: 50;
  }
  .empty-state {
    margin: auto;
    text-align: center;
    color: var(--muted);
    max-width: 280px;
    line-height: 1.6;
    font-size: 13px;
  }
  .empty-state h3 { color: var(--text); font-size: 15px; margin-bottom: 6px; }
  .msg-row { display: flex; flex-direction: column; max-width: 82%; gap: 4px; }
  .msg-row.server { align-self: flex-end; align-items: flex-end; }
  .msg-row.web { align-self: flex-start; align-items: flex-start; }
  .msg-header { display: flex; align-items: center; gap: 6px; }
  .msg-row.server .msg-header { flex-direction: row-reverse; }
  .msg-meta {
    font-size: 11px;
    font-weight: 600;
    padding: 2px 8px;
    border-radius: 999px;
    cursor: pointer;
  }
  .msg-time { font-size: 11px; color: var(--muted); }
  .bubble {
    padding: 10px 13px;
    border-radius: 16px;
    font-size: 14px;
    line-height: 1.5;
    word-break: break-word;
    overflow-wrap: anywhere;
    cursor: pointer;
    box-shadow: 0 1px 2px rgba(15, 23, 42, 0.05);
  }
  .msg-row.server .bubble { border-bottom-right-radius: 4px; }
  .msg-row.web .bubble { border-bottom-left-radius: 4px; }
  .recalled { font-style: italic; opacity: 0.72; font-size: 13px; }
  .file-title { font-size: 12px; font-weight: 700; max-width: 220px; word-break: break-all; }
  .file-size { font-size: 11px; opacity: 0.75; margin-top: 2px; }
  .preview-box {
    margin-top: 8px;
    padding: 8px;
    border-radius: 10px;
    background: rgba(15, 23, 42, 0.06);
    font-size: 12px;
    max-width: 220px;
    max-height: 170px;
    overflow: auto;
    white-space: pre-wrap;
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  }
  .preview-img {
    width: 180px;
    height: 180px;
    object-fit: cover;
    border-radius: 10px;
    display: block;
    margin-top: 8px;
  }
  .preview-pill {
    margin-top: 8px;
    padding: 10px 12px;
    border-radius: 10px;
    background: rgba(15, 23, 42, 0.07);
    font-size: 12px;
    font-weight: 600;
    text-align: center;
  }
  .upload-banner {
    background: #eff6ff;
    color: var(--primary);
    border-top: 1px solid #bfdbfe;
    padding: 6px 14px;
    font-size: 12px;
    display: none;
  }
  .input-bar {
    background: var(--surface);
    border-top: 1px solid var(--border);
    padding: 10px 12px;
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .input-bar input[type="text"] {
    flex: 1;
    min-width: 0;
    padding: 10px 12px;
    border: 1px solid var(--border);
    border-radius: 10px;
    font-size: 14px;
    background: #f8fafc;
    color: var(--text);
  }
  .btn {
    padding: 10px 14px;
    border: none;
    border-radius: 10px;
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
    white-space: nowrap;
  }
  .btn-secondary { background: #e2e8f0; color: var(--text); }
  .btn-secondary:hover { background: #cbd5e1; }
  .btn-primary { background: var(--primary); color: #fff; }
  .btn-primary:hover { background: var(--primary-hover); }
  .modal-mask {
    position: fixed;
    inset: 0;
    background: rgba(15, 23, 42, 0.45);
    display: none;
    align-items: center;
    justify-content: center;
    padding: 16px;
    z-index: 60;
  }
  .modal-card {
    background: var(--surface);
    border-radius: 14px;
    width: 100%;
    max-width: 380px;
    padding: 16px;
    display: flex;
    flex-direction: column;
    gap: 8px;
    box-shadow: 0 20px 40px rgba(15, 23, 42, 0.25);
  }
  .modal-card button {
    padding: 11px 12px;
    border: 1px solid var(--border);
    border-radius: 10px;
    background: #f8fafc;
    color: var(--text);
    font-size: 14px;
    text-align: left;
    cursor: pointer;
  }
  .modal-card button.danger { color: #dc2626; }
  .media-stage { max-width: 100%; max-height: 65vh; border-radius: 8px; object-fit: contain; }
  .text-modal-pre {
    width: 100%;
    max-height: 60vh;
    overflow: auto;
    white-space: pre-wrap;
    word-break: break-word;
    font-size: 12px;
    line-height: 1.5;
    background: #f1f5f9;
    padding: 12px;
    border-radius: 8px;
  }
  .toast {
    position: fixed;
    left: 50%;
    top: 64px;
    transform: translateX(-50%);
    background: rgba(15, 23, 42, 0.92);
    color: #fff;
    padding: 8px 18px;
    border-radius: 999px;
    font-size: 13px;
    font-weight: 600;
    display: none;
    z-index: 99;
    pointer-events: none;
  }
</style>
</head>
<body>
  <div class="topbar">
    <div class="topbar-brand">
      <div class="brand-dot"></div>
      <div class="topbar-title">$safeTitle</div>
    </div>
    <div id="connBadge" class="status-pill status-warn">连接中...</div>
  </div>
  <div class="device-bar">
    <span>设备名</span>
    <input id="deviceNameInput" type="text" maxlength="32" placeholder="输入本机设备名称" />
    <button id="saveNameBtn" type="button">更新</button>
  </div>
  <div id="filterStrip" class="filter-strip"></div>
  <div id="chatList" class="chat-list"></div>
  <div id="uploadBanner" class="upload-banner"></div>
  <div class="input-bar">
    <input id="fileInput" type="file" style="display:none;" />
    <button id="attachBtn" type="button" class="btn btn-secondary">文件</button>
    <input id="msgInput" type="text" placeholder="输入消息或拖拽文件到窗口..." />
    <button id="sendBtn" type="button" class="btn btn-primary">发送</button>
  </div>

  <div id="toast" class="toast"></div>

  <div id="mediaModal" class="modal-mask">
    <div class="modal-card" style="max-width:560px;align-items:center;">
      <div id="mediaTitle" style="font-weight:700;font-size:14px;width:100%;">预览</div>
      <div id="mediaBody" style="width:100%;display:flex;justify-content:center;"></div>
      <button id="mediaClose" type="button" style="text-align:center;width:100%;">关闭预览</button>
    </div>
  </div>

  <div id="actionModal" class="modal-mask">
    <div class="modal-card">
      <div style="font-weight:700;font-size:14px;">消息操作</div>
      <button id="actCopy" type="button">复制内容</button>
      <button id="actPreview" type="button" style="display:none;">预览文件</button>
      <button id="actDownload" type="button" style="display:none;">下载文件</button>
      <button id="actRecall" type="button">撤回</button>
      <button id="actDelete" type="button" class="danger">删除</button>
      <button id="actClose" type="button">取消</button>
    </div>
  </div>

<script>
(function() {
  const DEVICE_ID_KEY = "plainchat_web_device_id_v1";
  const DEVICE_NAME_KEY = "plainchat_web_device_name_v1";
  const WEB_PALETTE = [
    { bg: "#e0f2fe", fg: "#0c4a6e", border: "#bae6fd" },
    { bg: "#dcfce7", fg: "#14532d", border: "#bbf7d0" },
    { bg: "#fef3c7", fg: "#78350f", border: "#fde68a" },
    { bg: "#ede9fe", fg: "#4c1d95", border: "#ddd6fe" },
    { bg: "#fce7f3", fg: "#831843", border: "#fbcfe8" },
    { bg: "#ccfbf1", fg: "#134e4a", border: "#99f6e4" },
    { bg: "#ffedd5", fg: "#7c2d12", border: "#fed7aa" },
    { bg: "#e0e7ff", fg: "#312e81", border: "#c7d2fe" }
  ];
  const IMAGE_EXTS = [".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp"];
  const AUDIO_EXTS = [".mp3", ".wav", ".m4a", ".aac", ".ogg", ".flac", ".opus"];
  const VIDEO_EXTS = [".mp4", ".mkv", ".mov", ".avi", ".webm", ".3gp"];
  const TEXT_EXTS = [".txt", ".md", ".markdown", ".json", ".log", ".csv", ".xml", ".yaml", ".yml", ".ini", ".html", ".css", ".js", ".ts", ".kt", ".java", ".py", ".sh", ".sql"];

  const connBadge = document.getElementById("connBadge");
  const nameInput = document.getElementById("deviceNameInput");
  const filterStrip = document.getElementById("filterStrip");
  const chatList = document.getElementById("chatList");
  const uploadBanner = document.getElementById("uploadBanner");
  const fileInput = document.getElementById("fileInput");
  const msgInput = document.getElementById("msgInput");
  const sendBtn = document.getElementById("sendBtn");
  const attachBtn = document.getElementById("attachBtn");
  const toastEl = document.getElementById("toast");
  const mediaModal = document.getElementById("mediaModal");
  const mediaTitle = document.getElementById("mediaTitle");
  const mediaBody = document.getElementById("mediaBody");
  const actionModal = document.getElementById("actionModal");

  let deviceId = localStorage.getItem(DEVICE_ID_KEY);
  if (!deviceId) {
    deviceId = "web-" + Math.random().toString(36).slice(2, 10) + "-" + Date.now().toString(36);
    localStorage.setItem(DEVICE_ID_KEY, deviceId);
  }
  let deviceName = localStorage.getItem(DEVICE_NAME_KEY) || ("浏览器-" + deviceId.slice(4, 8));
  nameInput.value = deviceName;

  let ws = null;
  let reconnectTimer = null;
  let reconnectDelay = 1000;
  let authStatus = "PENDING";
  let serverDevices = [];
  let messages = [];
  let activeMsg = null;
  let toastTimer = null;
  const hiddenDeviceKeys = new Set();

  function hashKey(str) {
    let h = 2166136261;
    const s = String(str || "");
    for (let i = 0; i < s.length; i++) {
      h ^= s.charCodeAt(i);
      h = Math.imul(h, 16777619);
    }
    return h >>> 0;
  }

  function themeFor(side, peerId, peerName) {
    if (side === "SERVER") return { bg: "#1d4ed8", fg: "#ffffff", border: "#1e40af" };
    return WEB_PALETTE[hashKey(peerId || peerName || "web") % WEB_PALETTE.length];
  }

  function formatSize(bytes) {
    if (!bytes || bytes <= 0) return "";
    const units = ["B", "KB", "MB", "GB"];
    let v = bytes, i = 0;
    while (v >= 1024 && i < units.length - 1) { v /= 1024; i++; }
    return (i === 0 ? v : v.toFixed(1)) + " " + units[i];
  }

  function formatTime(ts) {
    if (!ts) return "";
    const d = new Date(ts);
    if (isNaN(d.getTime())) return "";
    return [d.getHours(), d.getMinutes(), d.getSeconds()].map(n => String(n).padStart(2, "0")).join(":");
  }

  function showToast(text) {
    toastEl.textContent = text;
    toastEl.style.display = "block";
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { toastEl.style.display = "none"; }, 1800);
  }

  function setStatus(text, ok) {
    connBadge.textContent = text;
    connBadge.className = "status-pill " + (ok ? "status-ok" : "status-warn");
  }

  function hasExt(sc, list) {
    const n = (sc && sc.displayName || "").toLowerCase();
    return list.some(e => n.endsWith(e));
  }
  function isImage(sc) { return ((sc.mimeType || "").startsWith("image/")) || hasExt(sc, IMAGE_EXTS); }
  function isAudio(sc) { return ((sc.mimeType || "").startsWith("audio/")) || hasExt(sc, AUDIO_EXTS); }
  function isVideo(sc) { return ((sc.mimeType || "").startsWith("video/")) || hasExt(sc, VIDEO_EXTS); }
  function isPdf(sc) { return (sc.mimeType === "application/pdf") || (sc.displayName || "").toLowerCase().endsWith(".pdf"); }
  function isText(sc) { return ((sc.mimeType || "").startsWith("text/")) || hasExt(sc, TEXT_EXTS); }

  function fileUrl(sc) { return "/api/file/" + encodeURIComponent(sc.fileId); }

  function copyText(text) {
    if (!text) return;
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(() => showToast("已复制")).catch(() => fallbackCopy(text));
    } else {
      fallbackCopy(text);
    }
  }

  function fallbackCopy(text) {
    try {
      const ta = document.createElement("textarea");
      ta.value = text;
      ta.setAttribute("readonly", "");
      ta.style.position = "fixed";
      ta.style.opacity = "0";
      document.body.appendChild(ta);
      ta.select();
      const ok = document.execCommand("copy");
      ta.remove();
      showToast(ok ? "已复制" : "复制失败");
    } catch (_) {
      showToast("复制失败");
    }
  }

  function toggleHidden(key, label) {
    if (hiddenDeviceKeys.has(key)) {
      hiddenDeviceKeys.delete(key);
      showToast("已恢复显示「" + label + "」");
    } else {
      hiddenDeviceKeys.add(key);
      showToast("已隐藏「" + label + "」");
    }
    renderFilterStrip();
    renderMessages();
  }

  function renderFilterStrip() {
    filterStrip.innerHTML = "";
    const map = new Map();
    map.set("SERVER", { key: "SERVER", label: "服务端", side: "SERVER", id: "", name: "服务端" });
    serverDevices.forEach(d => {
      if (!d) return;
      const k = d.deviceId || d.deviceName;
      if (k) map.set(k, { key: k, label: d.deviceName || k, side: "WEB", id: d.deviceId || "", name: d.deviceName || k });
    });
    if (!map.has(deviceId)) {
      map.set(deviceId, { key: deviceId, label: deviceName, side: "WEB", id: deviceId, name: deviceName });
    }
    map.forEach(entry => {
      const hidden = hiddenDeviceKeys.has(entry.key);
      const t = themeFor(entry.side, entry.id, entry.name);
      const chip = document.createElement("button");
      chip.type = "button";
      chip.className = "dev-chip" + (hidden ? " hidden-dev" : "");
      chip.style.backgroundColor = t.bg;
      chip.style.color = t.fg;
      chip.style.borderColor = t.border;
      chip.textContent = (hidden ? "已隐藏 · " : "") + entry.label;
      chip.addEventListener("click", () => toggleHidden(entry.key, entry.label));
      filterStrip.appendChild(chip);
    });
  }

  async function openPreview(sc) {
    const url = fileUrl(sc);
    mediaTitle.textContent = sc.displayName || "预览";
    mediaBody.innerHTML = "";
    if (isImage(sc)) {
      const img = document.createElement("img");
      img.src = url;
      img.className = "media-stage";
      mediaBody.appendChild(img);
    } else if (isVideo(sc)) {
      const v = document.createElement("video");
      v.src = url;
      v.controls = true;
      v.autoplay = true;
      v.className = "media-stage";
      mediaBody.appendChild(v);
    } else if (isAudio(sc)) {
      const a = document.createElement("audio");
      a.src = url;
      a.controls = true;
      a.autoplay = true;
      a.style.width = "100%";
      mediaBody.appendChild(a);
    } else if (isText(sc)) {
      const pre = document.createElement("pre");
      pre.className = "text-modal-pre";
      pre.textContent = "加载中...";
      mediaBody.appendChild(pre);
      try {
        const resp = await fetch(url);
        const txt = await resp.text();
        pre.textContent = txt.slice(0, 8000) + (txt.length > 8000 ? "\n...(已截断)" : "");
      } catch (_) {
        pre.textContent = "读取失败";
      }
    } else {
      window.open(url, "_blank");
      return;
    }
    mediaModal.style.display = "flex";
  }

  function triggerDownload(sc) {
    const a = document.createElement("a");
    a.href = fileUrl(sc);
    a.download = sc.displayName || "download.bin";
    document.body.appendChild(a);
    a.click();
    a.remove();
  }

  function renderMessages() {
    chatList.innerHTML = "";
    const visible = messages.filter(m => {
      const key = m.senderSide === "SERVER" ? "SERVER" : (m.peerDeviceId || m.peerDeviceName || "web");
      return !hiddenDeviceKeys.has(key);
    });

    if (visible.length === 0) {
      const empty = document.createElement("div");
      empty.className = "empty-state";
      const h = document.createElement("h3");
      const p = document.createElement("p");
      if (authStatus === "PENDING") {
        h.textContent = "等待手机端授权";
        p.textContent = "请在手机 PlainChat 顶部设备条中长按本设备名称，选择「授权接入」。";
      } else if (messages.length > 0) {
        h.textContent = "消息已全部隐藏";
        p.textContent = "点击顶部设备标签即可恢复显示。";
      } else {
        h.textContent = "已连接局域网互传";
        p.textContent = "在下方输入文字发送，或点击「文件」/ 拖拽文件到此窗口。";
      }
      empty.appendChild(h);
      empty.appendChild(p);
      chatList.appendChild(empty);
      return;
    }

    visible.forEach(m => {
      const isServer = m.senderSide === "SERVER";
      const devKey = isServer ? "SERVER" : (m.peerDeviceId || m.peerDeviceName || "web");
      const label = isServer ? "服务端" : (m.peerDeviceName || "网页设备");
      const t = themeFor(m.senderSide, m.peerDeviceId, m.peerDeviceName);

      const row = document.createElement("div");
      row.className = "msg-row " + (isServer ? "server" : "web");

      const header = document.createElement("div");
      header.className = "msg-header";
      const meta = document.createElement("span");
      meta.className = "msg-meta";
      meta.style.backgroundColor = t.bg;
      meta.style.color = t.fg;
      meta.textContent = label;
      meta.addEventListener("click", (e) => { e.stopPropagation(); toggleHidden(devKey, label); });
      header.appendChild(meta);

      const timeText = formatTime(m.timestamp);
      if (timeText) {
        const ts = document.createElement("span");
        ts.className = "msg-time";
        ts.textContent = timeText;
        header.appendChild(ts);
      }
      row.appendChild(header);

      const bubble = document.createElement("div");
      bubble.className = "bubble";
      const isRecalled = m.kind === "RECALLED";
      bubble.style.backgroundColor = isRecalled ? "#e2e8f0" : t.bg;
      bubble.style.color = isRecalled ? "#64748b" : t.fg;
      bubble.style.border = "1px solid " + (isRecalled ? "#cbd5e1" : t.border);

      if (isRecalled) {
        const sp = document.createElement("span");
        sp.className = "recalled";
        sp.textContent = m.text || "已撤回";
        bubble.appendChild(sp);
      } else if (m.kind === "FILE" && m.fileShortcut) {
        const sc = m.fileShortcut;
        const ft = document.createElement("div");
        ft.className = "file-title";
        ft.textContent = sc.displayName || "文件";
        bubble.appendChild(ft);
        const fs = document.createElement("div");
        fs.className = "file-size";
        fs.textContent = formatSize(sc.sizeBytes);
        bubble.appendChild(fs);

        if (isImage(sc)) {
          const img = document.createElement("img");
          img.src = fileUrl(sc);
          img.className = "preview-img";
          img.loading = "lazy";
          bubble.appendChild(img);
        } else if (isText(sc)) {
          const box = document.createElement("div");
          box.className = "preview-box";
          box.textContent = "点按查看内容";
          bubble.appendChild(box);
        } else if (isPdf(sc) || isAudio(sc) || isVideo(sc)) {
          const pill = document.createElement("div");
          pill.className = "preview-pill";
          pill.textContent = isPdf(sc) ? "打开 PDF 文档" : (isVideo(sc) ? "播放视频预览" : "播放音频预览");
          bubble.appendChild(pill);
        }
      } else {
        const txt = document.createElement("div");
        txt.textContent = m.text || "";
        bubble.appendChild(txt);
      }

      const openMenu = (e) => {
        if (e) e.preventDefault();
        activeMsg = m;
        const hasFile = m.kind === "FILE" && !!m.fileShortcut;
        document.getElementById("actCopy").style.display = isRecalled ? "none" : "block";
        document.getElementById("actPreview").style.display = hasFile ? "block" : "none";
        document.getElementById("actDownload").style.display = hasFile ? "block" : "none";
        actionModal.style.display = "flex";
      };

      bubble.addEventListener("click", () => {
        if (m.kind === "FILE" && m.fileShortcut) {
          openPreview(m.fileShortcut);
        } else if (!isRecalled) {
          copyText(m.text || "");
        }
      });
      bubble.addEventListener("contextmenu", openMenu);

      row.appendChild(bubble);
      chatList.appendChild(row);
    });
    chatList.scrollTop = chatList.scrollHeight;
  }

  async function uploadFile(file) {
    if (authStatus !== "APPROVED") {
      showToast("请先在手机端授权当前设备");
      return;
    }
    uploadBanner.textContent = "正在上传：" + file.name + " (" + formatSize(file.size) + ")";
    uploadBanner.style.display = "block";
    try {
      const resp = await fetch("/api/upload", {
        method: "POST",
        headers: {
          "X-Device-Id": encodeURIComponent(deviceId),
          "X-File-Name": encodeURIComponent(file.name || "file.bin"),
          "X-File-Mime": encodeURIComponent(file.type || "")
        },
        body: file
      });
      if (!resp.ok) throw new Error("upload failed");
      showToast("上传完成");
    } catch (_) {
      showToast("上传失败，请重试");
    } finally {
      uploadBanner.style.display = "none";
    }
  }

  function connectWs() {
    if (reconnectTimer) { clearTimeout(reconnectTimer); reconnectTimer = null; }
    const proto = location.protocol === "https:" ? "wss:" : "ws:";
    setStatus("连接中...", false);
    try {
      ws = new WebSocket(proto + "//" + location.host + "/");
    } catch (_) {
      scheduleReconnect();
      return;
    }
    ws.onopen = () => {
      reconnectDelay = 1000;
      ws.send(JSON.stringify({ type: "hello", deviceId, deviceName }));
    };
    ws.onmessage = (ev) => {
      let data;
      try { data = JSON.parse(ev.data); } catch (_) { return; }
      if (!data || !data.type) return;
      if (Array.isArray(data.devices)) serverDevices = data.devices;

      if (data.type === "auth_state") {
        authStatus = data.status || "PENDING";
        if (data.deviceName) {
          deviceName = data.deviceName;
          localStorage.setItem(DEVICE_NAME_KEY, deviceName);
          nameInput.value = deviceName;
        }
        if (authStatus === "APPROVED") setStatus("已授权连接", true);
        else if (authStatus === "REVOKED") setStatus("授权已撤销", false);
        else setStatus("等待手机授权", false);
        renderFilterStrip();
        renderMessages();
      } else if (data.type === "device_renamed" && data.deviceName) {
        deviceName = data.deviceName;
        localStorage.setItem(DEVICE_NAME_KEY, deviceName);
        nameInput.value = deviceName;
        renderFilterStrip();
        renderMessages();
      } else if (data.type === "snapshot") {
        authStatus = "APPROVED";
        if (data.deviceName) {
          deviceName = data.deviceName;
          localStorage.setItem(DEVICE_NAME_KEY, deviceName);
          nameInput.value = deviceName;
        }
        messages = Array.isArray(data.messages) ? data.messages : [];
        setStatus("已授权连接", true);
        renderFilterStrip();
        renderMessages();
      } else if (data.type === "message" && data.message) {
        const idx = messages.findIndex(m => m.msgId === data.message.msgId);
        if (idx >= 0) messages[idx] = data.message; else messages.push(data.message);
        renderFilterStrip();
        renderMessages();
      } else if (data.type === "recalled" && data.message) {
        const idx = messages.findIndex(m => m.msgId === data.message.msgId);
        if (idx >= 0) messages[idx] = data.message;
        renderMessages();
      } else if (data.type === "deleted" && data.msgId) {
        messages = messages.filter(m => m.msgId !== data.msgId);
        renderMessages();
      } else if (data.type === "cache_cleared") {
        messages = [];
        renderMessages();
      }
    };
    ws.onclose = () => { setStatus("重连中...", false); scheduleReconnect(); };
    ws.onerror = () => { try { ws.close(); } catch (_) {} };
  }

  function scheduleReconnect() {
    if (reconnectTimer) return;
    reconnectTimer = setTimeout(() => { reconnectTimer = null; connectWs(); }, reconnectDelay);
    reconnectDelay = Math.min(reconnectDelay * 1.5, 8000);
  }

  function sendText() {
    const txt = msgInput.value.trim();
    if (!txt) return;
    if (authStatus !== "APPROVED") { showToast("请先在手机端授权当前设备"); return; }
    if (!ws || ws.readyState !== WebSocket.OPEN) { showToast("未连接服务端"); return; }
    ws.send(JSON.stringify({ type: "send_text", text: txt }));
    msgInput.value = "";
  }

  document.getElementById("saveNameBtn").addEventListener("click", () => {
    const val = nameInput.value.trim();
    if (!val) return;
    deviceName = val;
    localStorage.setItem(DEVICE_NAME_KEY, deviceName);
    renderFilterStrip();
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: "hello", deviceId, deviceName }));
    }
    showToast("设备名已更新");
  });

  attachBtn.addEventListener("click", () => {
    if (authStatus !== "APPROVED") { showToast("请先在手机端授权当前设备"); return; }
    fileInput.value = "";
    fileInput.click();
  });
  fileInput.addEventListener("change", () => {
    const f = fileInput.files && fileInput.files[0];
    if (f) uploadFile(f);
  });
  sendBtn.addEventListener("click", sendText);
  msgInput.addEventListener("keydown", (e) => { if (e.key === "Enter") sendText(); });

  chatList.addEventListener("dragover", (e) => { e.preventDefault(); chatList.classList.add("drag-over"); });
  chatList.addEventListener("dragleave", () => chatList.classList.remove("drag-over"));
  chatList.addEventListener("drop", (e) => {
    e.preventDefault();
    chatList.classList.remove("drag-over");
    const f = e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files[0];
    if (f) uploadFile(f);
  });

  document.getElementById("mediaClose").addEventListener("click", () => {
    mediaBody.innerHTML = "";
    mediaModal.style.display = "none";
  });
  document.getElementById("actCopy").addEventListener("click", () => {
    if (activeMsg) copyText(activeMsg.kind === "FILE" && activeMsg.fileShortcut ? activeMsg.fileShortcut.displayName : activeMsg.text);
    actionModal.style.display = "none";
  });
  document.getElementById("actPreview").addEventListener("click", () => {
    if (activeMsg && activeMsg.fileShortcut) openPreview(activeMsg.fileShortcut);
    actionModal.style.display = "none";
  });
  document.getElementById("actDownload").addEventListener("click", () => {
    if (activeMsg && activeMsg.fileShortcut) triggerDownload(activeMsg.fileShortcut);
    actionModal.style.display = "none";
  });
  document.getElementById("actRecall").addEventListener("click", () => {
    if (activeMsg && ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: "recall", msgId: activeMsg.msgId }));
    }
    actionModal.style.display = "none";
  });
  document.getElementById("actDelete").addEventListener("click", () => {
    if (activeMsg && ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: "delete", msgId: activeMsg.msgId }));
    }
    actionModal.style.display = "none";
  });
  document.getElementById("actClose").addEventListener("click", () => {
    actionModal.style.display = "none";
    activeMsg = null;
  });

  renderFilterStrip();
  renderMessages();
  connectWs();
})();
</script>
</body>
</html>
        """.trimIndent()
    }
}
