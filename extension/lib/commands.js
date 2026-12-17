(function (root) {
  'use strict';

  function commandToLocation(command, payload) {
    if (typeof command !== 'string' || payload == null || typeof payload !== 'object') {
      return null;
    }

    if (command === 'play_track') {
      const videoId = payload.videoId;
      if (typeof videoId !== 'string' || videoId === '') return null;
      const encodedId = encodeURIComponent(videoId);
      const base = 'https://music.youtube.com/watch?v=' + encodedId;
      if (payload.playlistId && typeof payload.playlistId === 'string' && payload.playlistId !== '') {
        return { url: base + '&list=' + encodeURIComponent(payload.playlistId) };
      }
      return { url: base };
    }

    if (command === 'play_playlist') {
      const playlistId = payload.playlistId;
      if (typeof playlistId !== 'string' || playlistId === '') return null;
      return { url: 'https://music.youtube.com/playlist?list=' + encodeURIComponent(playlistId) };
    }

    if (command === 'play_radio') {
      const videoId = payload.videoId;
      if (typeof videoId !== 'string' || videoId === '') return null;
      const encodedId = encodeURIComponent(videoId);
      return { url: 'https://music.youtube.com/watch?v=' + encodedId + '&list=RDAMVM' + encodedId };
    }

    return null;
  }

  function repeatModeFromAria(ariaLabel, pressed) {
    const label = typeof ariaLabel === 'string' ? ariaLabel.toLowerCase() : '';
    if (label.includes('one')) return 'ONE';
    if (label.includes('all') || pressed === true || pressed === 'true') return 'ALL';
    return 'NONE';
  }

  function nextRepeatClicks(currentMode, targetMode) {
    const index = (mode) => {
      if (mode === 'NONE') return 0;
      if (mode === 'ALL') return 1;
      if (mode === 'ONE') return 2;
      return 0; // unknown mode counts as 0
    };
    const currentIdx = index(currentMode);
    const targetIdx = index(targetMode);
    return (targetIdx - currentIdx + 3) % 3;
  }

  const api = { commandToLocation, nextRepeatClicks, repeatModeFromAria };
  root.YtmCommands = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
})(typeof globalThis !== 'undefined' ? globalThis : this);
