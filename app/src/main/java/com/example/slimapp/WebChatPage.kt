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
  .chat-list { flex: 1; overflow-y: auto; padding: 14px; display: flex; flex-direction: column; gap: 10px; }
  .msg-row { display: flex; flex-direction: column; max-width: 82%; }
  .msg-row.server { align-self: flex-end; align-items: flex-end; }
  .msg-row.web { align-self: flex-start; align-items: flex-start; }
  .msg-meta { font-size: 11px; color: #6b7280; margin-bottom: 3px; }
  .bubble { padding: 9px 12px; border-radius: 10px; font-size: 14px; line-height: 1.45; word-break: break-word; overflow-wrap: anywhere; cursor: pointer; }
  .msg-row.server .bubble { border-bottom-right-radius: 3px; }
  .msg-row.web .bubble { border-bottom-left-radius: 3px; }
  .recalled { font-style: italic; opacity: 0.72; font-size: 13px; }
  .file-card { font-size: 12px; font-weight: 600; max-width: 160px; white-space: normal; word-break: break-all; }
  .preview-box { margin-top: 6px; padding: 6px; border-radius: 8px; background: rgba(0,0,0,0.06); font-size: 12px; width: 160px; max-height: 180px; overflow: auto; white-space: pre-wrap; }
  .preview-box.img-crop-box { width: 160px; height: 160px; padding: 0; overflow: hidden; border-radius: 8px; background: rgba(0,0,0,0.08); }
  .preview-box.img-crop-box img { width: 160px; height: 160px; object-fit: cover; object-position: top center; border-radius: 8px; display: block; }
  .input-bar { background: #fff; border-top: 1px solid #e5e7eb; padding: 10px 12px; display: flex; align-items: center; gap: 8px; }
  .input-bar input[type="text"] { flex: 1; min-width: 0; padding: 8px 10px; border: 1px solid #d1d5db; border-radius: 8px; font-size: 14px; }
  button.btn-primary { padding: 8px 14px; border: none; border-radius: 8px; background: #2563eb; color: #fff; font-size: 13px; font-weight: 600; cursor: pointer; user-select: none; }
  .modal-mask { position: fixed; inset: 0; background: rgba(0,0,0,0.45); display: none; align-items: center; justify-content: center; padding: 16px; z-index: 60; }
  .modal-card { background: #fff; border-radius: 10px; width: 100%; max-width: 360px; padding: 14px; display: flex; flex-direction: column; gap: 8px; }
  .modal-card button { padding: 9px 12px; border: 1px solid #e5e7eb; border-radius: 7px; background: #f9fafb; font-size: 14px; text-align: left; cursor: pointer; }
  .modal-card button.danger { color: #b91c1c; }
  .media-stage { max-width: 100%; max-height: 65vh; border-radius: 6px; object-fit: contain; }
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

  function hashKey(str) {
    const s = String(str || "");
    let h = 2166136261;
    for (let i = 0; i < s.length; i++) {
      h ^= s.charCodeAt(i);
      h = Math.imul(h, 16777619);
    }
    return h >>> 0;
  }

  function getBubbleTheme(m) {
    if (m && m.kind === "RECALLED") {
      return { bg: "#e5e7eb", fg: "#6b7280", border: "#d1d5db" };
    }
    if (m && m.senderSide === "SERVER") {
      return { bg: "#2563eb", fg: "#ffffff", border: "#1d4ed8" };
    }
    const key = (m && (m.peerDeviceId || m.peerDeviceName)) || "web_default";
    const idx = hashKey(key) % WEB_PALETTE.length;
    return WEB_PALETTE[idx];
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
  let ws = null;
  let reconnectTimer = null;
  let reconnectDelay = 1000;
  let activeMsg = null;
  let toastTimer = null;

  const connBadge = document.getElementById("connBadge");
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
    return mime.startsWith("image/") ||
      [".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp"].some(e => name.endsWith(e));
  }

  function isImageOrMedia(sc) {
    if (!sc) return false;
    const name = (sc.displayName || "").toLowerCase();
    const mime = (sc.mimeType || "").toLowerCase();
    if (mime.startsWith("image/") || mime.startsWith("audio/") || mime.startsWith("video/")) {
      return true;
    }
    const exts = [
      ".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp",
      ".mp3", ".wav", ".m4a", ".aac", ".ogg", ".flac", ".opus",
      ".mp4", ".mkv", ".mov", ".avi", ".webm", ".3gp"
    ];
    return exts.some(ext => name.endsWith(ext));
  }

  function openMediaPreview(sc) {
    if (!sc) return;
    const url = "/api/file/" + encodeURIComponent(sc.fileId);
    const name = (sc.displayName || "").toLowerCase();
    const mime = (sc.mimeType || "").toLowerCase();
    document.getElementById("mediaTitle").textContent = sc.displayName || "媒体预览";
    mediaBody.innerHTML = "";

    if (mime.startsWith("audio/") || [".mp3", ".wav", ".m4a", ".aac", ".ogg", ".flac", ".opus"].some(e => name.endsWith(e))) {
      const au = document.createElement("audio");
      au.src = url;
      au.controls = true;
      au.autoplay = true;
      au.style.width = "100%";
      mediaBody.appendChild(au);
    } else if (mime.startsWith("video/") || [".mp4", ".mkv", ".mov", ".avi", ".webm", ".3gp"].some(e => name.endsWith(e))) {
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
        renderMessages();
      } else if (data.type === "device_renamed") {
        if (data.deviceName) {
          deviceName = data.deviceName;
          localStorage.setItem(DEVICE_NAME_KEY, deviceName);
          nameInput.value = deviceName;
        }
        renderMessages();
      } else if (data.type === "snapshot") {
        authStatus = "APPROVED";
        if (data.deviceName) {
          deviceName = data.deviceName;
          localStorage.setItem(DEVICE_NAME_KEY, deviceName);
          nameInput.value = deviceName;
        }
        messages = Array.isArray(data.messages) ? data.messages : [];
        setStatus("已授权连接", "status-ok");
        renderMessages();
      } else if (data.type === "message") {
        if (data.message && !data.message.deleted) {
          const idx = messages.findIndex(m => m.msgId === data.message.msgId);
          if (idx >= 0) messages[idx] = data.message;
          else messages.push(data.message);
          renderMessages();
        }
      } else if (data.type === "recalled") {
        if (data.message) {
          const idx = messages.findIndex(m => m.msgId === data.message.msgId);
          if (idx >= 0) messages[idx] = data.message;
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

  function canInlinePreviewFile(sc) {
    if (!sc) return false;
    const name = (sc.displayName || "").toLowerCase();
    const mime = (sc.mimeType || "").toLowerCase();
    return isImageFile(sc) ||
      mime.startsWith("text/") ||
      mime === "application/pdf" ||
      name.endsWith(".pdf") ||
      name.endsWith(".txt") || name.endsWith(".md") || name.endsWith(".json") || name.endsWith(".log");
  }

  async function renderInlinePreview(container, sc) {
    const url = "/api/file/" + encodeURIComponent(sc.fileId);
    const name = (sc.displayName || "").toLowerCase();
    const mime = (sc.mimeType || "").toLowerCase();

    try {
      if (isImageFile(sc)) {
        container.classList.add("img-crop-box");
        const img = document.createElement("img");
        img.src = url;
        container.innerHTML = "";
        container.appendChild(img);
      } else if (mime === "application/pdf" || name.endsWith(".pdf")) {
        container.innerHTML = "加载预览中...";
        const iframe = document.createElement("iframe");
        iframe.src = url;
        iframe.style.width = "100%";
        iframe.style.height = "150px";
        iframe.style.border = "none";
        container.innerHTML = "";
        container.appendChild(iframe);
      } else {
        container.innerHTML = "加载预览中...";
        const resp = await fetch(url);
        const txt = await resp.text();
        container.textContent = txt.slice(0, 1200) + (txt.length > 1200 ? "\n...(已截断)" : "");
      }
    } catch (e) {
      container.textContent = "预览失败，请尝试下载文件";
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

    messages.forEach(function(m) {
      const side = (m.senderSide === "SERVER") ? "server" : "web";
      const theme = getBubbleTheme(m);

      const row = document.createElement("div");
      row.className = "msg-row " + side;

      const meta = document.createElement("div");
      meta.className = "msg-meta";
      meta.textContent = (side === "server") ? "手机服务端" : (m.peerDeviceName || "网页设备");
      row.appendChild(meta);

      const bubble = document.createElement("div");
      bubble.className = "bubble";
      bubble.style.backgroundColor = theme.bg;
      bubble.style.color = theme.fg;
      bubble.style.border = "1px solid " + theme.border;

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

        if (canInlinePreviewFile(m.fileShortcut)) {
          const pBox = document.createElement("div");
          pBox.className = "preview-box";
          bubble.appendChild(pBox);
          renderInlinePreview(pBox, m.fileShortcut);
        }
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
        if (m.kind === "FILE" && m.fileShortcut && isImageOrMedia(m.fileShortcut)) {
          openMediaPreview(m.fileShortcut);
          return;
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
      if (isImageOrMedia(activeMsg.fileShortcut)) {
        openMediaPreview(activeMsg.fileShortcut);
      } else {
        window.open("/api/file/" + encodeURIComponent(activeMsg.fileShortcut.fileId), "_blank");
      }
    }
    actionModal.style.display = "none";
  });

  connectWs();
})();
</script>
</body>
</html>
        """.trimIndent()
    }
}
