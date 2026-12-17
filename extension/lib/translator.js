(function (root) {
  'use strict';

  const NO_TRACK_TITLE = 'No track playing';

  function translateState(flat) {
    if (flat === null || flat === undefined) flat = {};

    // Determine if track should be non-null
    const videoId =
      typeof flat.videoId === 'string' && flat.videoId !== '';
    const title =
      typeof flat.title === 'string' &&
      flat.title !== '' &&
      flat.title !== NO_TRACK_TITLE;

    let track = null;
    if (videoId && title) {
      track = {
        videoId: flat.videoId,
        title: flat.title,
        artists: typeof flat.artist === 'string' && flat.artist !== ''
          ? [{ name: flat.artist }]
          : [],
        album: typeof flat.album === 'string' && flat.album !== ''
          ? { name: flat.album }
          : null,
        thumbnails: typeof flat.artwork === 'string' && flat.artwork !== ''
          ? [{ url: flat.artwork }]
          : [],
      };
      if (Number.isFinite(flat.duration) && flat.duration > 0) {
        track.durationSeconds = Math.round(flat.duration);
      }
    }

    // Build playback: always present
    const volume =
      typeof flat.volume === 'number' && Number.isFinite(flat.volume)
        ? Math.max(0, Math.min(1, flat.volume))
        : 1;

    const playback = {
      isPlaying: !!flat.isPlaying,
      positionMs: Math.max(0, Math.round((Number(flat.currentTime) || 0) * 1000)),
      volume,
      muted: !!flat.isMuted,
      shuffle: !!flat.isShuffle,
      repeatMode: (() => {
        if (['NONE', 'ONE', 'ALL'].includes(flat.repeatMode)) return flat.repeatMode;
        return 'NONE';
      })(),
    };

    // Build feedback
    let feedback;
    if (flat.isLiked) {
      feedback = { likeStatus: 'LIKE' };
    } else if (flat.isDisliked) {
      feedback = { likeStatus: 'DISLIKE' };
    } else {
      feedback = { likeStatus: 'INDIFFERENT' };
    }

    return { track, playback, feedback };
  }

  function buildCookieHeader(cookies) {
    if (!Array.isArray(cookies)) return '';
    return cookies
      .filter(
        (c) =>
          c != null && typeof c === 'object' &&
          typeof c.name === 'string' && c.name !== '' &&
          typeof c.value === 'string' && c.value !== ''
      )
      .map((c) => c.name + '=' + c.value)
      .join('; ');
  }

  function buildPairingUrl(serverUrl, roomId) {
    if (
      typeof serverUrl !== 'string' || serverUrl === '' ||
      typeof roomId !== 'string' || roomId === ''
    ) {
      return null;
    }
    return serverUrl.replace(/\/+$/, '') + '/#room=' + roomId;
  }

  function wsUrlFor(serverUrl, roomId) {
    return (
      serverUrl.replace(/\/+$/, '').replace(/^http/, 'ws') +
      '/ws/control?role=extension&roomId=' +
      encodeURIComponent(roomId)
    );
  }

  const api = { NO_TRACK_TITLE, translateState, buildCookieHeader, buildPairingUrl, wsUrlFor };
  root.YtmTranslator = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
})(typeof globalThis !== 'undefined' ? globalThis : this);
