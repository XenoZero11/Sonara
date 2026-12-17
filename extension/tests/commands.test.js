const test = require('node:test');
const assert = require('node:assert/strict');
const Cmd = require('../lib/commands.js');

test('commandToLocation builds watch URLs for play_track', () => {
  assert.deepEqual(Cmd.commandToLocation('play_track', { videoId: 'dQw4w9WgXcQ' }), { url: 'https://music.youtube.com/watch?v=dQw4w9WgXcQ' });
  assert.deepEqual(Cmd.commandToLocation('play_track', { videoId: 'dQw4w9WgXcQ', playlistId: 'PL123' }), { url: 'https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123' });
  assert.deepEqual(Cmd.commandToLocation('play_track', { videoId: 'dQw4w9WgXcQ', playlistId: '' }), { url: 'https://music.youtube.com/watch?v=dQw4w9WgXcQ' });
});

test('commandToLocation builds playlist and radio URLs', () => {
  assert.deepEqual(Cmd.commandToLocation('play_playlist', { playlistId: 'PL123', shuffle: true, index: 4 }), { url: 'https://music.youtube.com/playlist?list=PL123' });
  assert.deepEqual(Cmd.commandToLocation('play_radio', { videoId: 'dQw4w9WgXcQ' }), { url: 'https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMdQw4w9WgXcQ' });
});

test('commandToLocation returns null for missing ids and non-navigation commands', () => {
  assert.equal(Cmd.commandToLocation('play_track', {}), null);
  assert.equal(Cmd.commandToLocation('play_track', undefined), null);
  assert.equal(Cmd.commandToLocation('play_playlist', { playlistId: '' }), null);
  assert.equal(Cmd.commandToLocation('play_radio', {}), null);
  assert.equal(Cmd.commandToLocation('toggle_play', {}), null);
});

test('repeatModeFromAria reads the current mode from label and pressed state', () => {
  assert.equal(Cmd.repeatModeFromAria('Repeat one', 'true'), 'ONE');
  assert.equal(Cmd.repeatModeFromAria('REPEAT ONE', 'true'), 'ONE');
  assert.equal(Cmd.repeatModeFromAria('Repeat all', 'false'), 'ALL');
  assert.equal(Cmd.repeatModeFromAria('Repeat off', 'true'), 'ALL');
  assert.equal(Cmd.repeatModeFromAria('Repeat off', 'false'), 'NONE');
  assert.equal(Cmd.repeatModeFromAria(undefined, undefined), 'NONE');
});

test('nextRepeatClicks walks the NONE -> ALL -> ONE -> NONE cycle', () => {
  const cases = [
    ['NONE', 'NONE', 0], ['NONE', 'ALL', 1], ['NONE', 'ONE', 2],
    ['ALL', 'ALL', 0], ['ALL', 'ONE', 1], ['ALL', 'NONE', 2],
    ['ONE', 'ONE', 0], ['ONE', 'NONE', 1], ['ONE', 'ALL', 2],
    ['bogus', 'ALL', 1], ['NONE', 'bogus', 0],
  ];
  for (const [current, target, clicks] of cases) {
    assert.equal(Cmd.nextRepeatClicks(current, target), clicks, `${current} -> ${target}`);
  }
});
