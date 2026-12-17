document.addEventListener('DOMContentLoaded', () => {
  const statusDot = document.getElementById('statusDot');
  const statusText = document.getElementById('statusText');
  const serverUrl = document.getElementById('serverUrl');
  const qrWrapper = document.getElementById('qrWrapper');
  const qrHint = document.getElementById('qrHint');
  const qrCanvas = document.getElementById('qrCanvas');
  const openYtmBtn = document.getElementById('openYtmBtn');
  const miniPlayer = document.getElementById('miniPlayer');
  const miniThumb = document.getElementById('miniThumb');
  const miniTitle = document.getElementById('miniTitle');
  const miniArtist = document.getElementById('miniArtist');

  const T = globalThis.YtmTranslator || null;
  let renderedQrUrl = '';

  function renderQR(pairingUrl, roomId) {
    if (!T) return;
    const fullUrl = T.buildPairingUrl(pairingUrl, roomId);
    if (!fullUrl) {
      qrWrapper.style.display = 'none';
      qrHint.textContent = 'Start the local server on this PC';
      renderedQrUrl = '';
      return;
    }
    if (renderedQrUrl === fullUrl) return;
    renderedQrUrl = fullUrl;
    qrWrapper.style.display = 'flex';
    qrHint.textContent = 'Scan with phone camera to connect';
    if (window.QRCode && qrCanvas) {
      QRCode.toCanvas(qrCanvas, fullUrl, {
        width: 170,
        margin: 1,
        color: {
          dark: '#000000',
          light: '#ffffff'
        }
      }, (err) => {
        if (err) {
          console.error('QR Render error:', err);
          renderedQrUrl = '';
        }
      });
    }
  }

  function updateStatus(status) {
    if (!status) return;

    // 1. YouTube Music Tab is not open -> Red
    if (!status.ytmConnected) {
      statusDot.className = 'status-dot red';
      statusText.textContent = 'YouTube Music is not open';
    }
    // 2. YouTube Music is open, but server not reachable -> Red
    else if (!status.wsConnected) {
      statusDot.className = 'status-dot red';
      statusText.textContent = 'Server not reachable';
    }
    // 3. Server reachable, but phone has not connected -> Yellow
    else if (!status.phoneConnected) {
      statusDot.className = 'status-dot yellow';
      statusText.textContent = 'Not connected';
    }
    // 4. Phone is connected -> Green
    else {
      statusDot.className = 'status-dot green';
      statusText.textContent = 'Connected';
    }

    // Show local server address
    const serverUrlText = status.serverUrl || '';
    serverUrl.textContent = serverUrlText;
    serverUrl.style.display = serverUrlText ? 'block' : 'none';

    // Render QR Code
    const pairingUrl = Array.isArray(status.pairingUrls) ? status.pairingUrls[0] : null;
    if (T) renderQR(pairingUrl, status.roomId);

    // Mini Player
    if (status.lastState && status.lastState.title && status.lastState.title !== 'No track playing') {
      showMiniPlayer(status.lastState);
    } else {
      miniPlayer.style.display = 'none';
    }
  }

  function fetchStatus() {
    chrome.runtime.sendMessage({ action: 'GET_STATUS' }, (res) => {
      if (!chrome.runtime.lastError && res) {
        updateStatus(res);
      }
    });
  }

  function showMiniPlayer(state) {
    miniTitle.textContent = state.title;
    miniArtist.textContent = state.artist || 'YouTube Music';
    if (state.artwork) {
      miniThumb.src = state.artwork;
      miniThumb.style.display = 'block';
    } else {
      miniThumb.style.display = 'none';
    }
    miniPlayer.style.display = 'flex';
  }

  // Robust "Open YouTube Music" button handler
  openYtmBtn.addEventListener('click', (e) => {
    e.preventDefault();

    try {
      chrome.tabs.query({ url: '*://music.youtube.com/*' }, (tabs) => {
        if (chrome.runtime.lastError || !tabs || tabs.length === 0) {
          chrome.tabs.create({ url: 'https://music.youtube.com/' });
        } else {
          const targetTab = tabs[0];
          chrome.tabs.update(targetTab.id, { active: true }, () => {
            if (targetTab.windowId !== undefined) {
              chrome.windows.update(targetTab.windowId, { focused: true });
            }
          });
        }
      });
    } catch (err) {
      // Fallback
      window.open('https://music.youtube.com/', '_blank');
    }
  });

  // Initial fetch and poll
  fetchStatus();
  setInterval(fetchStatus, 1500);
});
