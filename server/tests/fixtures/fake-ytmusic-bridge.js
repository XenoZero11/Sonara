#!/usr/bin/env node
/**
 * Stand-in for python/ytmusic_bridge.py.
 *
 * Spawned by PythonBridge in place of the real interpreter so the unit tests
 * exercise the real wire protocol (newline-delimited JSON on stdin/stdout, one
 * process, request/response correlation by `id`) without depending on Python,
 * cookies or the YouTube network.
 *
 * Protocol: read {"method","params","id","cookies"} lines, write one line back:
 *   {"id", "result"} or {"id", "error": {"code","message"}}
 */
let buffer = '';

function reply(payload) {
  process.stdout.write(`${JSON.stringify(payload)}\n`);
}

/** Small deterministic delay so responses can land out of order. */
function delay(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function handle(req) {
  const { id, method, params = {}, cookies } = req;

  if (params.crash || params.query === 'crash') {
    // Die mid-request without answering, like the interpreter crashing on a
    // network error: the caller must reject rather than wait forever.
    setTimeout(() => process.exit(3), 10);
    return;
  }

  switch (method) {
    case 'search':
      // Echo the query so tests can prove each response was correlated to the
      // right request rather than simply being "some result".
      await delay(params.query === 'slow' ? 40 : 0);
      reply({ id, result: { results: [{ videoId: `v-${params.query}`, title: params.query }], echoCookies: cookies } });
      return;

    case 'get_liked_songs':
      reply({ id, result: { tracks: [{ videoId: 'liked-1' }], total: 1 } });
      return;

    case 'get_library_playlists':
      reply({ id, result: { playlists: [{ playlistId: 'PL1', title: 'One' }] } });
      return;

    case 'get_playlist':
      if (params.playlistId === 'missing') {
        reply({ id, error: { code: 'PLAYLIST_NOT_FOUND', message: 'Playlist not found' } });
        return;
      }
      reply({ id, result: { playlistId: params.playlistId, title: 'List', tracks: [{ videoId: 't1' }], totalTracks: 1 } });
      return;

    case 'get_stream_url':
      reply({
        id,
        result: {
          url: 'https://rr1---sn-fake.googlevideo.com/videoplayback?expire=1',
          expiresIn: 21000,
          quality: 'high',
          mimeType: 'audio/webm',
        },
      });
      return;

    case 'get_watch_playlist':
      reply({ id, result: { tracks: [{ videoId: params.videoId, title: 'wt' }] } });
      return;

    case 'create_playlist':
      reply({ id, result: { playlistId: 'PLnew', title: params.title } });
      return;

    case 'add_playlist_items':
    case 'remove_playlist_items':
      reply({ id, result: { success: true } });
      return;

    case 'reorder_playlist':
      reply({ id, result: { success: true } });
      return;

    default:
      reply({ id, error: { code: 'INTERNAL_ERROR', message: `Unknown method: ${method}` } });
  }
}

process.stdin.setEncoding('utf8');
process.stdin.on('data', (chunk) => {
  buffer += chunk;
  let newline = buffer.indexOf('\n');
  while (newline !== -1) {
    const line = buffer.slice(0, newline).trim();
    buffer = buffer.slice(newline + 1);
    if (line) {
      let req;
      try {
        req = JSON.parse(line);
      } catch {
        reply({ id: null, error: { code: 'INTERNAL_ERROR', message: 'Malformed JSON request' } });
        newline = buffer.indexOf('\n');
        continue;
      }
      handle(req).catch((err) => reply({ id: req.id, error: { code: 'INTERNAL_ERROR', message: String(err) } }));
    }
    newline = buffer.indexOf('\n');
  }
});
