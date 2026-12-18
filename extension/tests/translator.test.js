const test = require('node:test');
const assert = require('node:assert/strict');
const T = require('../lib/translator.js');

const fullFlat = {
  title: 'Never Gonna Give You Up',
  artist: 'Rick Astley',
  album: 'Whenever You Need Somebody',
  artwork: 'https://img.example/cover.jpg',
  videoId: 'dQw4w9WgXcQ',
  currentTime: 45.3,
  duration: 213.4,
  isPlaying: true,
  volume: 0.8,
  isMuted: false,
  isLiked: true,
  isDisliked: false,
  isShuffle: true,
  repeatMode: 'ALL',
  hasMedia: true,
};

test('translateState maps a playing track to the contract payload', () => {
  const out = T.translateState(fullFlat);
  assert.deepEqual(out, {
    track: {
      videoId: 'dQw4w9WgXcQ',
      title: 'Never Gonna Give You Up',
      artists: [{ name: 'Rick Astley' }],
      album: { name: 'Whenever You Need Somebody' },
      thumbnails: [{ url: 'https://img.example/cover.jpg' }],
      durationSeconds: 213,
    },
    playback: { isPlaying: true, positionMs: 45300, volume: 0.8, muted: false, shuffle: true, repeatMode: 'ALL' },
    feedback: { likeStatus: 'LIKE' },
  });
  assert.equal('queue' in out, false);
});

test('translateState sends track:null for the placeholder title but keeps playback and feedback', () => {
  const out = T.translateState({
    title: 'No track playing', videoId: 'dQw4w9WgXcQ', currentTime: 0, duration: 0,
    isPlaying: false, volume: 0.5, isMuted: true, isShuffle: false, repeatMode: 'ONE',
    isLiked: false, isDisliked: true,
  });
  assert.deepEqual(out, {
    track: null,
    playback: { isPlaying: false, positionMs: 0, volume: 0.5, muted: true, shuffle: false, repeatMode: 'ONE' },
    feedback: { likeStatus: 'DISLIKE' },
  });
  assert.equal('queue' in out, false);
});

test('translateState sends track:null when videoId is missing or empty', () => {
  for (const videoId of [undefined, null, '']) {
    assert.equal(T.translateState({ ...fullFlat, videoId }).track, null);
  }
  assert.equal(T.translateState({}).track, null);
  assert.equal(T.translateState(null).track, null);
});

test('translateState omits empty optional fields and an unknown duration', () => {
  const out = T.translateState({ ...fullFlat, artist: '', album: '', artwork: '', duration: NaN, isLiked: false });
  assert.deepEqual(out.track, { videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up', artists: [], album: null, thumbnails: [] });
  assert.equal('durationSeconds' in out.track, false);
  assert.equal('durationSeconds' in T.translateState({ ...fullFlat, duration: 0 }).track, false);
  assert.deepEqual(out.feedback, { likeStatus: 'INDIFFERENT' });
});

test('translateState clamps volume and sanitizes numbers and modes', () => {
  const high = T.translateState({ ...fullFlat, volume: 1.7, currentTime: -3, repeatMode: 'SOMETIMES' });
  assert.equal(high.playback.volume, 1);
  assert.equal(high.playback.positionMs, 0);
  assert.equal(high.playback.repeatMode, 'NONE');

  const low = T.translateState({ ...fullFlat, volume: -0.4, repeatMode: 'ONE' });
  assert.equal(low.playback.volume, 0);
  assert.equal(low.playback.repeatMode, 'ONE');

  assert.deepEqual(T.translateState({}), {
    track: null,
    playback: { isPlaying: false, positionMs: 0, volume: 1, muted: false, shuffle: false, repeatMode: 'NONE' },
    feedback: { likeStatus: 'INDIFFERENT' },
  });
});

test('translateState prefers LIKE when both flags are set', () => {
  assert.equal(T.translateState({ ...fullFlat, isLiked: true, isDisliked: true }).feedback.likeStatus, 'LIKE');
  assert.equal(T.translateState({ ...fullFlat, isLiked: false, isDisliked: false }).feedback.likeStatus, 'INDIFFERENT');
});

test('buildCookieHeader joins name=value pairs and skips empty entries', () => {
  assert.equal(T.buildCookieHeader([{ name: 'SID', value: 'abc' }, { name: 'HSID', value: 'def' }]), 'SID=abc; HSID=def');
  assert.equal(
    T.buildCookieHeader([{ name: 'SID', value: 'abc' }, null, { name: '', value: 'x' }, { name: 'EMPTY', value: '' }, { value: 'y' }, { name: 'HSID', value: 'def' }]),
    'SID=abc; HSID=def',
  );
  assert.equal(T.buildCookieHeader([]), '');
  assert.equal(T.buildCookieHeader(null), '');
});

test('buildPairingUrl builds the QR URL from server URL and room', () => {
  assert.equal(T.buildPairingUrl('http://192.168.1.50:8766', 'ytm_abc123'), 'http://192.168.1.50:8766/#room=ytm_abc123');
  assert.equal(T.buildPairingUrl('http://192.168.1.50:8766/', 'ytm_abc123'), 'http://192.168.1.50:8766/#room=ytm_abc123');
  assert.equal(T.buildPairingUrl('', 'ytm_abc123'), null);
  assert.equal(T.buildPairingUrl('http://192.168.1.50:8766', ''), null);
  assert.equal(T.buildPairingUrl(null, null), null);
});

test('wsUrlFor derives the extension WebSocket URL', () => {
  assert.equal(T.wsUrlFor('http://127.0.0.1:8766', 'ytm_abc123'), 'ws://127.0.0.1:8766/ws/control?role=extension&roomId=ytm_abc123');
  assert.equal(T.wsUrlFor('http://127.0.0.1:8766/', 'ytm_abc123'), 'ws://127.0.0.1:8766/ws/control?role=extension&roomId=ytm_abc123');
  assert.equal(T.wsUrlFor('https://desk.local:8766', 'ytm_abc123'), 'wss://desk.local:8766/ws/control?role=extension&roomId=ytm_abc123');
});
