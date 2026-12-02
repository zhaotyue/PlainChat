package com.example.slimapp

object WebChatPage {

    fun buildHtml(appName: String): String {
        val safeTitle = appName
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
        return """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0" />
<title>$safeTitle - 文件助手</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #f2f4f7; color: #1f2328; height: 100vh; display: flex; flex-direction: column; }
  .topbar { background: #1f2328; color: #fff; padding: 10px 14px; display: flex; align-items: center; justify-content: space-between; gap: 8px; }
  .topbar-title { font-size: 15px; font-weight: 600; }
  .status-pill { font-size: 12px; padding: 3px 8px; border-radius: 12px; background: #374151; }
  .status-ok { background: #166534; }
  .status-warn { background: #92400e; }
  .device-bar { background: #ffffff; border-bottom: 1px solid #e5e7eb; padding: 8px 14px; display: flex; align-items: center; gap: 8px; font-size: 13px; }
  .device-bar input { flex: 1; min-width: 0; padding: 6px 8px; border: 1px solid #d1d5db; border-radius: 6px; font-size: 13px; }
  .device-bar button { padding: 6px 10px; border: none; border-radius: 6px; background: #2563eb; color: #fff; font-size: 13px; cursor: pointer; }
  .filter-strip { background: #f8fafc; border-bottom: 1px solid #e5e7eb; padding: 7px 14px; display: flex; align-items: center; gap: 8px; overflow-x: auto; min-height: 40px; }
  .dev-chip { display: inline-flex; align-items: center; gap: 5px; padding: 4px 10px; border-radius: 999px; font-size: 12px; font-weight: 600; cursor: pointer; white-space: nowrap; user-select: none; transition: opacity 0.15s ease; }
  .dev-chip.hidden-dev { opacity: 0.58; text-decoration: line-through; }
  .chat-list { flex: 1; overflow-y: auto; padding: 14px; display: flex; flex-direction: column; gap: 10px; }
  .msg-row { display: flex; flex-direction: column; max-width: 82%; }
  .msg-row.server { align-self: flex-end; align-items: flex-end; }
  .msg-row.web { align-self: flex-start; align-items: flex-start; }
  .msg-header { display: inline-flex; align-items: center; gap: 6px; margin-bottom: 4px; max-width: 100%; }
  .msg-row.server .msg-header { flex-direction: row-reverse; }
  .msg-meta { display: inline-flex; align-items: center; gap: 4px; font-size: 11px; font-weight: 600; padding: 2px 8px; border-radius: 999px; cursor: pointer; user-select: none; white-space: nowrap; }
  .msg-time { font-size: 11px; color: #6b7280; white-space: nowrap; user-select: none; }
  .bubble { padding: 9px 12px; border-radius: 10px; font-size: 14px; line-height: 1.45; word-break: break-word; overflow-wrap: anywhere; cursor: pointer; }
  .msg-row.server .bubble { border-bottom-right-radius: 3px; }
  .msg-row.web .bubble { border-bottom-left-radius: 3px; }
  .recalled { font-style: italic; opacity: 0.72; font-size: 13px; }
  .file-card { font-size: 12px; font-weight: 600; max-width: 160px; white-space: normal; word-break: break-all; }
  .preview-box { margin-top: 6px; padding: 8px; border-radius: 8px; background: rgba(0,0,0,0.06); font-size: 12px; width: 160px; max-height: 180px; overflow: auto; white-space: pre-wrap; }
  .preview-box.img-crop-box { width: 160px; height: 160px; padding: 0; overflow: hidden; border-radius: 8px; background: rgba(0,0,0,0.08); }
  .preview-box.img-crop-box img { width: 160px; height: 160px; object-fit: cover; object-position: top center; border-radius: 8px; display: block; }
  .preview-card-btn { width: 160px; min-height: 76px; margin-top: 6px; padding: 10px; border-radius: 8px; background: rgba(0,0,0,0.06); display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 4px; font-size: 12px; text-align: center; }
  .input-bar { background: #fff; border-top: 1px solid #e5e7eb; padding: 10px 12px; display: flex; align-items: center; gap: 8px; }
  .input-bar input[type="text"] { flex: 1; min-width: 0; padding: 8px 10px; border: 1px solid #d1d5db; border-radius: 8px; font-size: 14px; }
  button.btn-primary { padding: 8px 14px; border: none; border-radius: 8px; background: #2563eb; color: #fff; font-size: 13px; font-weight: 600; cursor: pointer; user-select: none; }
  .modal-mask { position: fixed; inset: 0; background: rgba(0,0,0,0.45); display: none; align-items: center; justify-content: center; padding: 16px; z-index: 60; }
  .modal-card { background: #fff; border-radius: 10px; width: 100%; max-width: 360px; padding: 14px; display: flex; flex-direction: column; gap: 8px; }
  .modal-card button { padding: 9px 12px; border: 1px solid #e5e7eb; border-radius: 7px; background: #f9fafb; font-size: 14px; text-align: left; cursor: pointer; }
  .modal-card button.danger { color: #b91c1c; }
  .media-stage { max-width: 100%; max-height: 65vh; border-radius: 6px; object-fit: contain; }
  .text-modal-pre { width: 100%; max-height: 60vh; overflow: auto; white-space: pre-wrap; word-break: break-word; font-size: 12px; line-height: 1.5; background: #f3f4f6; color: #1f2328; padding: 10px; border-radius: 6px; }
  .copy-toast { position: fixed; left: 50%; top: 64px; transform: translateX(-50%); background: rgba(17, 24, 39, 0.92); color: #fff; padding: 8px 18px; border-radius: 20px; font-size: 13px; font-weight: 600; display: none; z-index: 9999; pointer-events: none; box-shadow: 0 4px 12px rgba(0,0,0,0.2); }
</style>
</head>
<body>
  <div class="topbar">
    <div class="topbar-title">$safeTitle 文件助手</div>
    <div id="connBadge" class="status-pill status-warn">连接中...</div>
  </div>
  <div class="device-bar">
    <span>设备名:</span>
    <input id="deviceNameInput" type="text" maxlength="32" placeholder="输入本机设备名称" />
    <button id="saveNameBtn" type="button">更新</button>
  </div>
  <div id="filterStrip" class="filter-strip"></div>
  <div id="chatList" class="chat-list"></div>

  <div class="input-bar">
    <input id="fileInput" type="file" style="display:none;" />
    <input id="msgInput" type="text" placeholder="输入消息（长按发送可传文件）..." />
    <button id="sendBtn" type="button" class="btn-primary">发送</button>
  </div>

  <div id="copyToast" class="copy-toast">已复制</div>

  <div id="mediaModal" class="modal-mask">
    <div class="modal-card" style="max-width:520px;align-items:center;">
      <div id="mediaTitle" style="font-weight:600;font-size:14px;width:100%;">媒体预览</div>
      <div id="mediaBody" style="width:100%;display:flex;justify-content:center;"></div>
      <button id="mediaClose" type="button" style="text-align:center;width:100%;">关闭预览</button>
    </div>
  </div>

  <div id="actionModal" class="modal-mask">
    <div class="modal-card">
      <div id="modalTitle" style="font-weight:600;font-size:14px;">消息操作</div>
      <button id="actCopy" type="button">复制文本</button>
      <button id="actPreview" type="button" style="display:none;">预览内容</button>
      <button id="actDownload" type="button" style="display:none;">下载文件（支持断点续传）</button>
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
  const TEXT_EXTS = [
    ".txt", ".md", ".markdown", ".json", ".log", ".csv",
    ".xml", ".yaml", ".yml", ".ini", ".conf", ".toml",
    ".html", ".htm", ".css", ".js", ".ts", ".kt", ".java", ".py", ".sh", ".sql"
  ];
  const OFFICE_EXTS = [".docx", ".xlsx", ".doc", ".xls", ".pptx", ".ppt"];

  function hashKey(str) {
    const s = String(str || "");
    let h = 2166136261;
    for (let i = 0; i < s.length; i++) {
      h ^= s.charCodeAt(i);
      h = Math.imul(h, 16777619);
    }
    return h >>> 0;
  }

  function formatMsgTime(m) {
    if (!m) return "";
    const raw = m.timestamp || m.createdAt || m.time || m.sentAt;
    if (raw) {
      const d = new Date(raw);
      if (!isNaN(d.getTime())) {
        const hh = String(d.getHours()).padStart(2, "0");
        const mm = String(d.getMinutes()).padStart(2, "0");
        const ss = String(d.getSeconds()).padStart(2, "0");
        return hh + ":" + mm + ":" + ss;
      }
      if (typeof raw === "string" && raw.trim()) return raw.trim();
    }
    if (m._seenAt) {
      const d = new Date(m._seenAt);
      if (!isNaN(d.getTime())) {
        const hh = String(d.getHours()).padStart(2, "0");
        const mm = String(d.getMinutes()).padStart(2, "0");
        const ss = String(d.getSeconds()).padStart(2, "0");
        return hh + ":" + mm + ":" + ss;
      }
    }
    return "";
  }

  function attachSeenTime(m) {
    if (!m) return m;
    if (!m.timestamp && !m.createdAt && !m.time && !m.sentAt && !m._seenAt) {
      m._seenAt = Date.now();
    }
    return m;
  }

  function getThemeBySender(senderSide, peerDeviceId, peerDeviceName) {
    if (senderSide === "SERVER") {
      return { bg: "#2563eb", fg: "#ffffff", border: "#1d4ed8" };
    }
    const key = peerDeviceId || peerDeviceName || "web_default";
    const idx = hashKey(key) % WEB_PALETTE.length;
    return WEB_PALETTE[idx];
  }

  function getBubbleTheme(m) {
    if (m && m.kind === "RECALLED") {
      return { bg: "#e5e7eb", fg: "#6b7280", border: "#d1d5db" };
    }
    return getThemeBySender(
      m && m.senderSide,
      m && m.peerDeviceId,
      m && m.peerDeviceName
    );
  }

  function getMsgDeviceKey(m) {
    if (!m) return "web_default";
    if (m.senderSide === "SERVER") return "SERVER";
    return m.peerDeviceId || m.peerDeviceName || "web_default";
  }

  let deviceId = localStorage.getItem(DEVICE_ID_KEY);
  if (!deviceId) {
    deviceId = "web_" + Math.random().toString(36).slice(2, 10) + "_" + Date.now().toString(36);
    localStorage.setItem(DEVICE_ID_KEY, deviceId);
  }
  let deviceName = localStorage.getItem(DEVICE_NAME_KEY) || ("浏览器-" + deviceId.slice(-4));
  localStorage.setItem(DEVICE_NAME_KEY, deviceName);

  const nameInput = document.getElementById("deviceNameInput");
  nameInput.value = deviceName;

  let authStatus = "PENDING";
  let messages = [];
  let serverDevices = [];
  const hiddenDeviceKeys = new Set();
  let ws = null;
  let reconnectTimer = null;
  let reconnectDelay = 1000;
  let activeMsg = null;
  let toastTimer = null;

  const connBadge = document.getElementById("connBadge");
  const filterStrip = document.getElementById("filterStrip");
  const chatList = document.getElementById("chatList");
  const msgInput = document.getElementById("msgInput");
  const fileInput = document.getElementById("fileInput");
  const sendBtn = document.getElementById("sendBtn");
  const actionModal = document.getElementById("actionModal");
  const mediaModal = document.getElementById("mediaModal");
  const mediaBody = document.getElementById("mediaBody");
  const copyToast = document.getElementById("copyToast");

  function showToast(text) {
    copyToast.textContent = text || "已复制";
    copyToast.style.display = "block";
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(function() {
      copyToast.style.display = "none";
    }, 1600);
  }

  function toggleDeviceHidden(devKey, labelText) {
    if (!devKey) return;
    if (hiddenDeviceKeys.has(devKey)) {
      hiddenDeviceKeys.delete(devKey);
      showToast("已恢复显示「" + labelText + "」的消息");
    } else {
      hiddenDeviceKeys.add(devKey);
      showToast("已隐藏「" + labelText + "」的消息");
    }
    renderFilterStrip();
    renderMessages();
  }

  function buildDeviceEntries() {
    const map = new Map();
    map.set("SERVER", {
      key: "SERVER",
      label: "服务端",
      senderSide: "SERVER",
      peerDeviceId: "",
      peerDeviceName: "服务端",
      online: true
    });

    if (Array.isArray(serverDevices)) {
      serverDevices.forEach(function(d) {
        if (!d) return;
        const k = d.deviceId || d.deviceName;
        if (!k) return;
        map.set(k, {
          key: k,
          label: d.deviceName || k,
          senderSide: "WEB",
          peerDeviceId: d.deviceId || "",
          peerDeviceName: d.deviceName || k,
          online: !!d.online
        });
      });
    }

    if (deviceId) {
      if (!map.has(deviceId)) {
        map.set(deviceId, {
          key: deviceId,
          label: deviceName || deviceId,
          senderSide: "WEB",
          peerDeviceId: deviceId,
          peerDeviceName: deviceName || deviceId,
          online: true
        });
      } else {
        const cur = map.get(deviceId);
        cur.label = deviceName || cur.label;
        cur.peerDeviceName = deviceName || cur.peerDeviceName;
      }
    }

    messages.forEach(function(m) {
      if (!m || m.senderSide === "SERVER") return;
      const k = m.peerDeviceId || m.peerDeviceName;
      if (!k) return;
      if (!map.has(k)) {
        map.set(k, {
          key: k,
          label: m.peerDeviceName || k,
          senderSide: "WEB",
          peerDeviceId: m.peerDeviceId || "",
          peerDeviceName: m.peerDeviceName || k,
          online: false
        });
      } else if (m.peerDeviceName) {
        map.get(k).label = m.peerDeviceName;
        map.get(k).peerDeviceName = m.peerDeviceName;
      }
    });

    return Array.from(map.values());
  }

  function renderFilterStrip() {
    filterStrip.innerHTML = "";
    const entries = buildDeviceEntries();
    if (entries.length === 0) return;

    entries.forEach(function(entry) {
      const isHidden = hiddenDeviceKeys.has(entry.key);
      const theme = getThemeBySender(entry.senderSide, entry.peerDeviceId, entry.peerDeviceName);
      const chip = document.createElement("button");
      chip.type = "button";
      chip.className = "dev-chip" + (isHidden ? " hidden-dev" : "");
      chip.style.backgroundColor = theme.bg;
      chip.style.color = theme.fg;
      chip.style.border = "1px solid " + theme.border;

      const icon = document.createElement("span");
      icon.textContent = isHidden ? "🙈" : "👁";

      const txt = document.createElement("span");
      txt.textContent = isHidden ? (entry.label + " [已隐藏]") : entry.label;

      chip.appendChild(icon);
      chip.appendChild(txt);
      chip.addEventListener("click", function() {
        toggleDeviceHidden(entry.key, entry.label);
      });
      filterStrip.appendChild(chip);
    });
  }

  function fallbackCopyText(text) {
    try {
      const ta = document.createElement("textarea");
      ta.value = text;
      ta.setAttribute("readonly", "");
      ta.style.position = "fixed";
      ta.style.top = "0";
      ta.style.left = "0";
      ta.style.opacity = "0";
      document.body.appendChild(ta);
      ta.focus();
      ta.select();
      try { ta.setSelectionRange(0, text.length); } catch (e) {}
      const ok = document.execCommand("copy");
      ta.remove();
      return !!ok;
    } catch (e) {
      return false;
    }
  }

  function copyText(text) {
    const val = (text == null) ? "" : String(text);
    if (!val) {
      showToast("没有可复制的内容");
      return;
    }
    if (navigator.clipboard && typeof navigator.clipboard.writeText === "function") {
      navigator.clipboard.writeText(val).then(function() {
        showToast("已复制");
      }).catch(function() {
        showToast(fallbackCopyText(val) ? "已复制" : "复制失败");
      });
    } else {
      showToast(fallbackCopyText(val) ? "已复制" : "复制失败");
    }
  }

  function formatCompactFileLabel(sc) {
    const name = (sc && sc.displayName) ? String(sc.displayName) : "";
    const dot = name.lastIndexOf(".");
    if (dot > 0 && dot < name.length - 1) {
      const ext = name.slice(dot + 1).toLowerCase().replace(/[^a-z0-9]/g, "");
      if (ext) return ext + "文件";
    }
    return "文件";
  }

  function getMsgCopyValue(m) {
    if (!m) return "";
    if (m.kind === "RECALLED") return m.text || "已撤回";
    if (m.kind === "FILE" && m.fileShortcut) {
      return m.fileShortcut.displayName || m.text || "";
    }
    return m.text || "";
  }

  function isImageFile(sc) {
    if (!sc) return false;
    const name = (sc.displayName || "").toLowerCase();
    const mime = (sc.mimeType || "").toLowerCase();
    return mime.startsWith("image/") || IMAGE_EXTS.some(e => name.endsWith(e));
  }

  function isAudioFile(sc) {
    if (!sc) return false;
    const name = (sc.displayName || "").toLowerCase();
    const mime = (sc.mimeType || "").toLowerCase();
    return mime.startsWith("audio/") || AUDIO_EXTS.some(e => name.endsWith(e));
  }

  function isVideoFile(sc) {
    if (!sc) return false;
    const name = (sc.displayName || "").toLowerCase();
    const mime = (sc.mimeType || "").toLowerCase();
    return mime.startsWith("video/") || VIDEO_EXTS.some(e => name.endsWith(e));
  }

  function isPdfFile(sc) {
    if (!sc) return false;
    const name = (sc.displayName || "").toLowerCase();
    const mime = (sc.mimeType || "").toLowerCase();
    return mime === "application/pdf" || name.endsWith(".pdf");
  }

  function isTextLikeFile(sc) {
    if (!sc) return false;
    const name = (sc.displayName || "").toLowerCase();
    const mime = (sc.mimeType || "").toLowerCase();
    return mime.startsWith("text/") || TEXT_EXTS.some(e => name.endsWith(e));
  }

  function isOfficeFile(sc) {
    if (!sc) return false;
    const name = (sc.displayName || "").toLowerCase();
    return OFFICE_EXTS.some(e => name.endsWith(e));
  }

  function isImageOrMedia(sc) {
    return isImageFile(sc) || isAudioFile(sc) || isVideoFile(sc);
  }

  async function openTextPreviewModal(sc) {
    if (!sc) return;
    const url = "/api/file/" + encodeURIComponent(sc.fileId);
    document.getElementById("mediaTitle").textContent = sc.displayName || "文本预览";
    mediaBody.innerHTML = "";
    const pre = document.createElement("pre");
    pre.className = "text-modal-pre";
    pre.textContent = "加载中...";
    mediaBody.appendChild(pre);
    mediaModal.style.display = "flex";
    try {
      const resp = await fetch(url);
      const txt = await resp.text();
      pre.textContent = txt.slice(0, 8000) + (txt.length > 8000 ? "\n...(已截断)" : "");
    } catch (e) {
      pre.textContent = "文本读取失败";
    }
  }

  function openMediaPreview(sc) {
    if (!sc) return;
    if (isTextLikeFile(sc)) {
      openTextPreviewModal(sc);
      return;
    }
    const url = "/api/file/" + encodeURIComponent(sc.fileId);
    document.getElementById("mediaTitle").textContent = sc.displayName || "媒体预览";
    mediaBody.innerHTML = "";

    if (isAudioFile(sc)) {
      const au = document.createElement("audio");
      au.src = url;
      au.controls = true;
      au.autoplay = true;
      au.style.width = "100%";
      mediaBody.appendChild(au);
    } else if (isVideoFile(sc)) {
      const vid = document.createElement("video");
      vid.src = url;
      vid.controls = true;
      vid.autoplay = true;
      vid.className = "media-stage";
      mediaBody.appendChild(vid);
    } else {
      const img = document.createElement("img");
      img.src = url;
      img.className = "media-stage";
      mediaBody.appendChild(img);
    }
    mediaModal.style.display = "flex";
  }

  function setStatus(text, cls) {
    connBadge.textContent = text;
    connBadge.className = "status-pill " + (cls || "");
  }

  function connectWs() {
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }
    const proto = location.protocol === "https:" ? "wss:" : "ws:";
    const url = proto + "//" + location.host + "/";
    setStatus("连接中...", "status-warn");

    try {
      ws = new WebSocket(url);
    } catch (e) {
      scheduleReconnect();
      return;
    }

    ws.onopen = function() {
      reconnectDelay = 1000;
      setStatus("已连接", "status-ok");
      ws.send(JSON.stringify({
        type: "hello",
        deviceId: deviceId,
        deviceName: deviceName
      }));
    };

    ws.onmessage = function(ev) {
      let data = null;
      try { data = JSON.parse(ev.data); } catch (e) { return; }
      if (!data || !data.type) return;

      if (Array.isArray(data.devices)) {
        serverDevices = data.devices;
      }

      if (data.type === "auth_state") {
        authStatus = data.status || "PENDING";
        if (data.deviceName) {
          deviceName = data.deviceName;
          localStorage.setItem(DEVICE_NAME_KEY, deviceName);
          nameInput.value = deviceName;
        }
        if (authStatus === "PENDING") setStatus("等待手机授权", "status-warn");
        else if (authStatus === "REVOKED") setStatus("授权已撤销，请重新配对", "status-warn");
        else if (authStatus === "APPROVED") setStatus("已授权连接", "status-ok");
        renderFilterStrip();
        renderMessages();
      } else if (data.type === "device_renamed") {
        if (data.deviceName) {
          deviceName = data.deviceName;
          localStorage.setItem(DEVICE_NAME_KEY, deviceName);
          nameInput.value = deviceName;
        }
        renderFilterStrip();
        renderMessages();
      } else if (data.type === "snapshot") {
        authStatus = "APPROVED";
        if (data.deviceName) {
          deviceName = data.deviceName;
          localStorage.setItem(DEVICE_NAME_KEY, deviceName);
          nameInput.value = deviceName;
        }
        messages = Array.isArray(data.messages) ? data.messages.map(attachSeenTime) : [];
        setStatus("已授权连接", "status-ok");
        renderFilterStrip();
        renderMessages();
      } else if (data.type === "message") {
        if (data.message && !data.message.deleted) {
          const incoming = attachSeenTime(data.message);
          const idx = messages.findIndex(m => m.msgId === incoming.msgId);
          if (idx >= 0) {
            incoming._seenAt = messages[idx]._seenAt || incoming._seenAt;
            messages[idx] = incoming;
          } else {
            messages.push(incoming);
          }
          renderFilterStrip();
          renderMessages();
        }
      } else if (data.type === "recalled") {
        if (data.message) {
          const incoming = attachSeenTime(data.message);
          const idx = messages.findIndex(m => m.msgId === incoming.msgId);
          if (idx >= 0) {
            incoming._seenAt = messages[idx]._seenAt || incoming._seenAt;
            messages[idx] = incoming;
          }
          renderMessages();
        }
      } else if (data.type === "deleted") {
        if (data.msgId) {
          messages = messages.filter(m => m.msgId !== data.msgId);
          renderMessages();
        }
      } else if (data.type === "cache_cleared") {
        messages = [];
        renderMessages();
      }
    };

    ws.onclose = function() {
      setStatus("已断开，自动重连...", "status-warn");
      scheduleReconnect();
    };

    ws.onerror = function() {
      try { ws.close(); } catch (e) {}
    };
  }

  function scheduleReconnect() {
    if (reconnectTimer) return;
    reconnectTimer = setTimeout(function() {
      reconnectTimer = null;
      connectWs();
    }, reconnectDelay);
    reconnectDelay = Math.min(reconnectDelay * 1.5, 8000);
  }

  async function renderInlinePreview(container, sc) {
    const url = "/api/file/" + encodeURIComponent(sc.fileId);

    try {
      if (isImageFile(sc)) {
        container.className = "preview-box img-crop-box";
        const img = document.createElement("img");
        img.src = url;
        container.innerHTML = "";
        container.appendChild(img);
      } else if (isTextLikeFile(sc)) {
        container.className = "preview-box";
        container.textContent = "加载预览中...";
        const resp = await fetch(url);
        const txt = await resp.text();
        container.textContent = txt.slice(0, 800) + (txt.length > 800 ? "\n...(已截断)" : "");
      } else if (isPdfFile(sc)) {
        container.className = "preview-card-btn";
        container.innerHTML = "<div>📄 PDF 文档</div><div style='opacity:0.75;font-size:11px;'>点按打开查看</div>";
        container.addEventListener("click", function(e) {
          e.stopPropagation();
          window.open(url, "_blank");
        });
      } else if (isAudioFile(sc)) {
        container.className = "preview-card-btn";
        container.innerHTML = "<div>🎵 音频文件</div><div style='opacity:0.75;font-size:11px;'>点按播放预览</div>";
        container.addEventListener("click", function(e) {
          e.stopPropagation();
          openMediaPreview(sc);
        });
      } else if (isVideoFile(sc)) {
        container.className = "preview-card-btn";
        container.innerHTML = "<div>🎬 视频文件</div><div style='opacity:0.75;font-size:11px;'>点按播放预览</div>";
        container.addEventListener("click", function(e) {
          e.stopPropagation();
          openMediaPreview(sc);
        });
      } else if (isOfficeFile(sc)) {
        container.className = "preview-card-btn";
        container.innerHTML = "<div>📑 文档文件</div><div style='opacity:0.75;font-size:11px;'>长按可下载或打开</div>";
      } else {
        container.className = "preview-card-btn";
        container.innerHTML = "<div>📎 附件</div><div style='opacity:0.75;font-size:11px;'>长按可下载文件</div>";
      }
    } catch (e) {
      container.className = "preview-box";
      container.textContent = "预览加载失败，可长按下载";
    }
  }

  async function downloadWithResume(sc) {
    const url = "/api/file/" + encodeURIComponent(sc.fileId);
    let offset = 0;
    const chunks = [];
    while (true) {
      const headers = {};
      if (offset > 0) headers["Range"] = "bytes=" + offset + "-";
      const resp = await fetch(url, { headers: headers });
      if (!resp.ok && resp.status !== 206) break;
      const buf = new Uint8Array(await resp.arrayBuffer());
      if (buf.length === 0) break;
      chunks.push(buf);
      offset += buf.length;
      if (sc.sizeBytes > 0 && offset >= sc.sizeBytes) break;
      if (resp.status === 200) break;
    }
    const blob = new Blob(chunks, { type: sc.mimeType || "application/octet-stream" });
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = sc.displayName || "download.bin";
    document.body.appendChild(a);
    a.click();
    setTimeout(() => { URL.revokeObjectURL(a.href); a.remove(); }, 1000);
  }

  async function uploadSelectedFile(file) {
    if (!file) return;
    if (authStatus !== "APPROVED") {
      alert("请先在手机服务端授权当前网页设备");
      return;
    }
    showToast("正在发送文件...");
    setStatus("上传文件中...", "status-warn");
    try {
      const resp = await fetch("/api/upload", {
        method: "POST",
        headers: {
          "Content-Type": "application/octet-stream",
          "X-Device-Id": encodeURIComponent(deviceId),
          "X-File-Name": encodeURIComponent(file.name || "上传文件"),
          "X-File-Mime": encodeURIComponent(file.type || "application/octet-stream")
        },
        body: file
      });
      if (resp.ok) {
        showToast("文件已发送");
        setStatus("已授权连接", "status-ok");
      } else {
        showToast("文件发送失败");
        setStatus("上传失败", "status-warn");
      }
    } catch (e) {
      showToast("文件发送出错");
      setStatus("上传出错", "status-warn");
    }
  }

  function renderMessages() {
    chatList.innerHTML = "";
    if (authStatus !== "APPROVED") {
      const tip = document.createElement("div");
      tip.style.cssText = "text-align:center;color:#6b7280;margin-top:32px;font-size:14px;";
      tip.textContent = authStatus === "REVOKED"
        ? "当前设备授权已被移除，请在手机端重新授权后刷新或等待连接。"
        : "设备尚未通过手机端授权，请在手机端确认接入。";
      chatList.appendChild(tip);
      return;
    }

    const visibleMessages = messages.filter(function(m) {
      return !hiddenDeviceKeys.has(getMsgDeviceKey(m));
    });

    if (visibleMessages.length === 0 && messages.length > 0) {
      const tip = document.createElement("div");
      tip.style.cssText = "text-align:center;color:#6b7280;margin-top:24px;font-size:13px;";
      tip.textContent = "当前所有设备消息均已隐藏，点击上方设备名可恢复显示。";
      chatList.appendChild(tip);
      return;
    }

    visibleMessages.forEach(function(m) {
      const side = (m.senderSide === "SERVER") ? "server" : "web";
      const devKey = getMsgDeviceKey(m);
      const senderLabelText = (side === "server") ? "服务端" : (m.peerDeviceName || "网页设备");
      const senderTheme = getThemeBySender(m.senderSide, m.peerDeviceId, m.peerDeviceName);
      const bubbleTheme = getBubbleTheme(m);
      const timeStr = formatMsgTime(m);

      const row = document.createElement("div");
      row.className = "msg-row " + side;

      const header = document.createElement("div");
      header.className = "msg-header";

      const meta = document.createElement("div");
      meta.className = "msg-meta";
      meta.style.backgroundColor = senderTheme.bg;
      meta.style.color = senderTheme.fg;
      meta.style.border = "1px solid " + senderTheme.border;
      meta.textContent = "👁 " + senderLabelText;
      meta.addEventListener("click", function(e) {
        e.stopPropagation();
        toggleDeviceHidden(devKey, senderLabelText);
      });
      header.appendChild(meta);

      if (timeStr) {
        const timeEl = document.createElement("span");
        timeEl.className = "msg-time";
        timeEl.textContent = timeStr;
        header.appendChild(timeEl);
      }

      row.appendChild(header);

      const bubble = document.createElement("div");
      bubble.className = "bubble";
      bubble.style.backgroundColor = bubbleTheme.bg;
      bubble.style.color = bubbleTheme.fg;
      bubble.style.border = "1px solid " + bubbleTheme.border;

      if (m.kind === "RECALLED") {
        const sp = document.createElement("span");
        sp.className = "recalled";
        sp.textContent = m.text || "已撤回";
        bubble.appendChild(sp);
      } else if (m.kind === "FILE" && m.fileShortcut) {
        const fInfo = document.createElement("div");
        fInfo.className = "file-card";
        fInfo.textContent = formatCompactFileLabel(m.fileShortcut);
        bubble.appendChild(fInfo);

        const pBox = document.createElement("div");
        pBox.className = "preview-box";
        bubble.appendChild(pBox);
        renderInlinePreview(pBox, m.fileShortcut);
      } else {
        const txtDiv = document.createElement("div");
        txtDiv.textContent = m.text || "";
        bubble.appendChild(txtDiv);
      }

      let pressTimer = null;
      const openMenu = function(e) {
        if (e) e.preventDefault();
        activeMsg = m;
        document.getElementById("modalTitle").textContent = "操作消息";
        const hasFile = (m.kind === "FILE" && m.fileShortcut);
        document.getElementById("actCopy").style.display = (m.kind !== "RECALLED") ? "block" : "none";
        document.getElementById("actPreview").style.display = hasFile ? "block" : "none";
        document.getElementById("actDownload").style.display = hasFile ? "block" : "none";
        actionModal.style.display = "flex";
      };

      bubble.addEventListener("click", function() {
        if (m.kind === "FILE" && m.fileShortcut) {
          if (isImageOrMedia(m.fileShortcut) || isTextLikeFile(m.fileShortcut)) {
            openMediaPreview(m.fileShortcut);
            return;
          }
          if (isPdfFile(m.fileShortcut)) {
            window.open("/api/file/" + encodeURIComponent(m.fileShortcut.fileId), "_blank");
            return;
          }
        }
        if (m.kind !== "RECALLED") {
          copyText(getMsgCopyValue(m));
        }
      });

      bubble.addEventListener("contextmenu", openMenu);
      bubble.addEventListener("touchstart", function(e) {
        pressTimer = setTimeout(() => openMenu(e), 600);
      });
      bubble.addEventListener("touchmove", function() {
        if (pressTimer) { clearTimeout(pressTimer); pressTimer = null; }
      });
      bubble.addEventListener("touchend", function() {
        if (pressTimer) { clearTimeout(pressTimer); pressTimer = null; }
      });

      row.appendChild(bubble);
      chatList.appendChild(row);
    });

    chatList.scrollTop = chatList.scrollHeight;
  }

  document.getElementById("saveNameBtn").addEventListener("click", function() {
    const val = nameInput.value.trim();
    if (!val) return;
    deviceName = val;
    localStorage.setItem(DEVICE_NAME_KEY, deviceName);
    renderFilterStrip();
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: "hello", deviceId: deviceId, deviceName: deviceName }));
    }
  });

  let sendPressTimer = null;
  let sendLongTriggered = false;
  const triggerPickAndAutoSend = function(e) {
    if (e) e.preventDefault();
    sendLongTriggered = true;
    if (authStatus !== "APPROVED") {
      alert("请先在手机服务端授权当前网页设备");
      return;
    }
    fileInput.value = "";
    fileInput.click();
  };

  sendBtn.addEventListener("contextmenu", triggerPickAndAutoSend);
  sendBtn.addEventListener("touchstart", function(e) {
    sendLongTriggered = false;
    sendPressTimer = setTimeout(() => triggerPickAndAutoSend(e), 550);
  });
  sendBtn.addEventListener("touchend", function() {
    if (sendPressTimer) { clearTimeout(sendPressTimer); sendPressTimer = null; }
  });

  fileInput.addEventListener("change", function() {
    const f = fileInput.files && fileInput.files[0];
    if (f) uploadSelectedFile(f);
  });

  function sendCurrentText() {
    if (sendLongTriggered) {
      sendLongTriggered = false;
      return;
    }
    const txt = msgInput.value.trim();
    if (!txt) return;
    if (authStatus !== "APPROVED") {
      alert("请先在手机服务端授权当前网页设备");
      return;
    }
    if (!ws || ws.readyState !== WebSocket.OPEN) {
      alert("当前未连接服务端，请稍候自动重连");
      return;
    }
    ws.send(JSON.stringify({ type: "send_text", text: txt }));
    msgInput.value = "";
  }

  sendBtn.addEventListener("click", sendCurrentText);
  msgInput.addEventListener("keydown", function(e) {
    if (e.key === "Enter") sendCurrentText();
  });

  document.getElementById("mediaClose").addEventListener("click", function() {
    mediaBody.innerHTML = "";
    mediaModal.style.display = "none";
  });

  document.getElementById("actCopy").addEventListener("click", function() {
    if (activeMsg) {
      copyText(getMsgCopyValue(activeMsg));
    }
    actionModal.style.display = "none";
  });

  document.getElementById("actClose").addEventListener("click", function() {
    actionModal.style.display = "none";
    activeMsg = null;
  });

  document.getElementById("actRecall").addEventListener("click", function() {
    if (activeMsg && ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: "recall", msgId: activeMsg.msgId }));
    }
    actionModal.style.display = "none";
  });

  document.getElementById("actDelete").addEventListener("click", function() {
    if (activeMsg && ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: "delete", msgId: activeMsg.msgId }));
    }
    actionModal.style.display = "none";
  });

  document.getElementById("actDownload").addEventListener("click", function() {
    if (activeMsg && activeMsg.fileShortcut) {
      downloadWithResume(activeMsg.fileShortcut);
    }
    actionModal.style.display = "none";
  });

  document.getElementById("actPreview").addEventListener("click", function() {
    if (activeMsg && activeMsg.fileShortcut) {
      if (isImageOrMedia(activeMsg.fileShortcut) || isTextLikeFile(activeMsg.fileShortcut)) {
        openMediaPreview(activeMsg.fileShortcut);
      } else {
        window.open("/api/file/" + encodeURIComponent(activeMsg.fileShortcut.fileId), "_blank");
      }
    }
    actionModal.style.display = "none";
  });

  renderFilterStrip();
  connectWs();
})();
</script>
</body>
</html>
        """.trimIndent()
    }
}
