// Background Service Worker - local server WebSocket client
importScripts('lib/translator.js');
const T = globalThis.YtmTranslator;

const DEFAULT_SERVER_URL = 'http://127.0.0.1:8765';
const CS_PORT_NAME = 'ytm-remote-cs';
const KEEPALIVE_ALARM = 'ytm-keepalive';
const KEEPALIVE_PERIOD_MIN = 0.5;
const BACKOFF_BASE_MS = 1000;
const BACKOFF_MAX_MS = 30000;
const HEALTH_POLL_MS = 5000;
const COOKIE_REFRESH_MS = 10 * 60 * 1000;
const COOKIE_DEBOUNCE_MS = 2000;

let roomId = '';
let serverUrl = DEFAULT_SERVER_URL;
let ws = null;
let reconnectAttempt = 0;
let reconnectTimer = null;
let contentPort = null;
let cachedFlatState = null;
let cachedServerState = null;
let lastSentStateJson = null;
let phoneConnected = false;
let serverReachable = false;
let pairingUrls = [];
let lastAuthPushAt = 0;
let cookieDebounceTimer = null;
let pairingWarned = false;

// Load configuration once so every consumer can wait for the same promise
const configReady = loadConfig();

// Generate clean unique room ID
function generateRoomId() {
  const chars = 'abcdefghjkmnpqrstuvwxyz23456789';
  let id = '';
  for (let i = 0; i < 6; i++) {
    id += chars.charAt(Math.floor(Math.random() * chars.length));
  }
  return 'ytm_' + id;
}

// Load configuration
function loadConfig() {
  return new Promise((resolve) => {
    chrome.storage.local.get(['roomId', 'serverUrl'], (res) => {
      const stored = res || {};
      serverUrl = (stored.serverUrl || DEFAULT_SERVER_URL).replace(/\/+$/, '');
      if (!stored.roomId) {
        roomId = generateRoomId();
        chrome.storage.local.set({ roomId }, () => {
          resolve();
        });
      } else {
        roomId = stored.roomId;
        resolve();
      }
    });
  });
}

// Open the control WebSocket to the local server
function ensureConnected() {
  if (!roomId) return;
  if (ws && (ws.readyState === WebSocket.CONNECTING || ws.readyState === WebSocket.OPEN)) {
    return;
  }
  if (reconnectTimer) {
    clearTimeout(reconnectTimer);
    reconnectTimer = null;
  }

  let socket;
  try {
    socket = new WebSocket(T.wsUrlFor(serverUrl, roomId));
  } catch (err) {
    console.warn('[Background] WebSocket creation failed:', err);
    ws = null;
    scheduleReconnect();
    return;
  }
  ws = socket;

  socket.onopen = () => {
    reconnectAttempt = 0;
    pushAuthHeaders();
    if (cachedFlatState) {
      publishState(cachedFlatState, true);
    }
    pollServer();
  };

  socket.onmessage = (event) => {
    let msg;
    try {
      msg = JSON.parse(event.data);
    } catch (err) {
      console.warn('[Background] Failed to parse server message:', err);
      return;
    }
    if (!msg) return;
    if (msg.type === 'COMMAND') {
      forwardCommand(msg.command, msg.payload);
    } else if (msg.type === 'ERROR') {
      console.warn('[Background] Server reported an error:', msg.payload || msg.message || msg);
    }
  };

  socket.onclose = () => {
    if (ws === socket) {
      ws = null;
      scheduleReconnect();
    }
  };

  socket.onerror = (err) => {
    console.warn('[Background] WebSocket error:', err);
  };
}

// Retry with exponential backoff, one timer at a time
function scheduleReconnect() {
  if (reconnectTimer) return;
  const delay = Math.min(BACKOFF_MAX_MS, BACKOFF_BASE_MS * 2 ** reconnectAttempt);
  reconnectAttempt += 1;
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null;
    ensureConnected();
  }, delay);
}

// Send a JSON message when the socket is open
function sendIfOpen(message) {
  if (ws && ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify(message));
    return true;
  }
  return false;
}

// Forward YouTube cookies to the server
function pushAuthHeaders() {
  chrome.cookies.getAll({ domain: 'youtube.com' }, (cookies) => {
    const header = T.buildCookieHeader(cookies || []);
    if (!header) {
      console.warn('[Background] No YouTube cookies available');
      return;
    }
    if (sendIfOpen({ type: 'AUTH_HEADERS', payload: { headers: header } })) {
      lastAuthPushAt = Date.now();
    }
  });
}

// Publish the translated player state to the server
function publishState(flat, force) {
  cachedFlatState = flat;
  cachedServerState = T.translateState(flat);
  const json = JSON.stringify(cachedServerState);
  if (!ws || ws.readyState !== WebSocket.OPEN) return;
  if (!force && json === lastSentStateJson) return;
  sendIfOpen({ type: 'STATE_UPDATE', payload: cachedServerState });
  lastSentStateJson = json;
}

// Relay a server command to the YouTube Music tab
function forwardCommand(command, payload) {
  if (contentPort) {
    const port = contentPort;
    try {
      port.postMessage({
        type: 'COMMAND',
        command,
        payload: payload || {},
      });
    } catch (err) {
      console.warn('[Background] Failed to forward command to content script:', err);
      if (contentPort === port) {
        contentPort = null;
      }
    }
  } else {
    console.warn('[Background] No YouTube Music tab connected, dropping command:', command);
  }
}

// Check whether the server and a phone client are reachable
async function pollHealth() {
  try {
    const res = await fetch(serverUrl + '/api/health');
    if (!res.ok) throw new Error('health request failed: ' + res.status);
    const body = (await res.json()) || {};
    serverReachable = true;
    phoneConnected = ((body.mobiles || 0) > 0);
  } catch (err) {
    serverReachable = false;
    phoneConnected = false;
  }
}

// Refresh the list of pairing URLs advertised by the server
function refreshPairing() {
  return fetch(serverUrl + '/api/pairing')
    .then((res) => {
      if (!res.ok) throw new Error('pairing request failed: ' + res.status);
      return res.json();
    })
    .then((body) => {
      const data = body || {};
      pairingUrls = Array.isArray(data.serverUrls)
        ? data.serverUrls.filter((u) => typeof u === 'string')
        : [];
      pairingWarned = false;
      return pairingUrls;
    })
    .catch((err) => {
      if (!pairingWarned) {
        console.warn('[Background] Pairing refresh failed:', err);
        pairingWarned = true;
      }
      pairingUrls = [];
      return pairingUrls;
    });
}

// Refresh both server status and pairing URLs
function pollServer() {
  pollHealth();
  refreshPairing();
}

// Port connection to the YouTube Music content script
chrome.runtime.onConnect.addListener((port) => {
  if (port.name !== CS_PORT_NAME) return;
  if (contentPort && contentPort !== port) {
    try {
      contentPort.disconnect();
    } catch {}
  }
  contentPort = port;
  ensureConnected();

  port.onMessage.addListener((msg) => {
    if (msg && msg.type === 'STATE_UPDATE') {
      publishState(msg.payload, false);
    }
  });

  port.onDisconnect.addListener(() => {
    if (contentPort === port) {
      contentPort = null;
    }
  });
});

// Refresh auth headers shortly after YouTube cookies change
chrome.cookies.onChanged.addListener((change) => {
  const cookie = change && change.cookie;
  if (!cookie) return;
  const domain = cookie.domain || '';
  if (!(domain === 'youtube.com' || domain.endsWith('.youtube.com'))) return;
  if (cookieDebounceTimer) {
    clearTimeout(cookieDebounceTimer);
  }
  cookieDebounceTimer = setTimeout(() => {
    cookieDebounceTimer = null;
    pushAuthHeaders();
  }, COOKIE_DEBOUNCE_MS);
});

// Messages from the popup and the content script
chrome.runtime.onMessage.addListener((request, sender, sendResponse) => {
  if (!request) return false;

  if (request.action === 'GET_STATUS') {
    configReady.then(() => {
      const wsConnected = !!(ws && ws.readyState === WebSocket.OPEN);
      sendResponse({
        wsConnected,
        isConnected: wsConnected,
        serverUrl,
        roomId,
        ytmConnected: contentPort !== null,
        phoneConnected,
        serverReachable,
        pairingUrls,
        lastState: cachedFlatState,
      });
    });
    return true;
  }

  if (request.action === 'CONTENT_SCRIPT_STATE') {
    publishState(request.payload, false);
    sendResponse({ received: true });
    return false;
  }

  if (request.action === 'REFRESH_PAIRING') {
    refreshPairing().then((urls) => {
      sendResponse({ pairingUrls: urls });
    });
    return true;
  }

  return false;
});

// Keep the socket alive and refresh server status
chrome.alarms.create(KEEPALIVE_ALARM, { periodInMinutes: KEEPALIVE_PERIOD_MIN });

chrome.alarms.onAlarm.addListener((alarm) => {
  if (!alarm || alarm.name !== KEEPALIVE_ALARM) return;
  ensureConnected();
  if (
    ws &&
    ws.readyState === WebSocket.OPEN &&
    Date.now() - lastAuthPushAt >= COOKIE_REFRESH_MS
  ) {
    pushAuthHeaders();
  }
  pollServer();
});

// Initialize
configReady.then(() => {
  ensureConnected();
  pollServer();
  setInterval(pollServer, HEALTH_POLL_MS);
});
