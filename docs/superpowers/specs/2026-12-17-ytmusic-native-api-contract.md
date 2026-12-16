# YT Music Native API Contract (OpenAPI 3.0)

> **Version:** 1.0.0  
> **Date:** 2026-12-17  
> **Scope:** Server ↔ Android App communication contract  
> **Excludes:** iOS (separate project)

---

## Server Information

- **Base URL (LAN):** `http://<DESKTOP_IP>:8765`
- **WebSocket:** `ws://<DESKTOP_IP>:8765/ws/control`
- **Protocol:** HTTP/1.1 + WebSocket (JSON)
- **Auth:** Cookie-based (extracted from Chrome extension)

---

## Authentication

### Cookie Header (Required for all REST endpoints)

```
Cookie: <youtube.com cookies from extension>
```

Extension extracts cookies from `music.youtube.com` and sends to server via WebSocket `AUTH_HEADERS` message on connect.

---

## REST Endpoints

### Search

#### Search Songs/Artists/Albums/Playlists

```
GET /api/search
```

**Query Parameters:**
| Name | Type | Required | Description |
|------|------|----------|-------------|
| `q` | string | ✅ | Search query |
| `filter` | string | ❌ | `songs` \| `artists` \| `albums` \| `playlists` \| `videos` (default: `songs`) |
| `limit` | integer | ❌ | Max results (default: 20, max: 50) |
| `page` | integer | ❌ | Pagination page (default: 1) |

**Response 200:**
```json
{
  "results": [
    {
      "type": "song",
      "videoId": "dQw4w9WgXcQ",
      "title": "Never Gonna Give You Up",
      "artists": [{"name": "Rick Astley", "id": "UC..."}],
      "album": {"name": "Whenever You Need Somebody", "id": "MPREb_..."},
      "duration": "3:32",
      "durationSeconds": 212,
      "thumbnails": [{"url": "https://...", "width": 1280, "height": 720}],
      "isExplicit": false
    }
  ],
  "totalResults": 150,
  "nextPageToken": "CAoQAA"
}
```

---

### Library

#### Get Liked Songs

```
GET /api/library/liked-songs
```

**Query:** `limit` (default: 50), `page` (default: 1)

**Response 200:**
```json
{
  "tracks": [
    {
      "videoId": "dQw4w9WgXcQ",
      "title": "Never Gonna Give You Up",
      "artists": [{"name": "Rick Astley", "id": "UC..."}],
      "album": {"name": "Whenever You Need Somebody", "id": "MPREb_..."},
      "duration": "3:32",
      "durationSeconds": 212,
      "thumbnails": [{"url": "https://...", "width": 1280, "height": 720}],
      "likeStatus": "LIKE",
      "feedbackTokens": {"add": "...", "remove": "..."}
    }
  ],
  "total": 1234
}
```

#### Get User Playlists

```
GET /api/library/playlists
```

**Response 200:**
```json
{
  "playlists": [
    {
      "playlistId": "PL...",
      "title": "My Favorites",
      "description": "Best tracks",
      "thumbnails": [{"url": "https://...", "width": 1280, "height": 720}],
      "trackCount": 42,
      "author": "Me",
      "isOwner": true
    }
  ]
}
```

#### Get Playlist Tracks

```
GET /api/library/playlists/{playlistId}
```

**Query:** `limit` (default: 100), `page` (default: 1)

**Response 200:**
```json
{
  "playlistId": "PL...",
  "title": "My Favorites",
  "tracks": [
    {
      "videoId": "dQw4w9WgXcQ",
      "title": "Never Gonna Give You Up",
      "artists": [{"name": "Rick Astley", "id": "UC..."}],
      "album": {"name": "Whenever You Need Somebody", "id": "MPREb_..."},
      "duration": "3:32",
      "durationSeconds": 212,
      "thumbnails": [{"url": "https://...", "width": 1280, "height": 720}],
      "setVideoId": "PL..._1"
    }
  ],
  "totalTracks": 42
}
```

---

### Playback

#### Get Stream URL

```
GET /api/playback/stream/{videoId}
```

**Response 200:**
```json
{
  "url": "https://manifest.googlevideo.com/api/manifest/...",
  "expiresIn": 21600,
  "quality": "high",
  "mimeType": "audio/mp4"
}
```

> Server uses `ytmusicapi` to get streaming data, signs URL, returns playable URL for ExoPlayer.

#### Get Watch Playlist (Queue/Up Next)

```
GET /api/playback/watch-playlist
```

**Query:** `videoId` (optional, current playing), `radio` (boolean, default: false), `limit` (default: 25)

**Response 200:**
```json
{
  "tracks": [
    {
      "videoId": "dQw4w9WgXcQ",
      "title": "Never Gonna Give You Up",
      "artists": [{"name": "Rick Astley"}],
      "thumbnails": [{"url": "https://..."}],
      "duration": "3:32",
      "durationSeconds": 212,
      "feedbackTokens": {"play": "...", "add": "..."}
    }
  ]
}
```

---

### Playlist CRUD

#### Create Playlist

```
POST /api/playlists
```

**Body:**
```json
{
  "title": "New Playlist",
  "description": "Created from Android",
  "privacyStatus": "PRIVATE",
  "sourcePlaylistId": "PL..."  // optional, clone from existing
}
```

**Response 201:**
```json
{
  "playlistId": "PLnew...",
  "title": "New Playlist"
}
```

#### Add Tracks to Playlist

```
POST /api/playlists/{playlistId}/tracks
```

**Body:**
```json
{
  "videoIds": ["dQw4w9WgXcQ", "..."],
  "sourcePlaylistId": "PL..."  // optional, move from another
}
```

**Response 200:** `{ "success": true }`

#### Remove Tracks from Playlist

```
DELETE /api/playlists/{playlistId}/tracks
```

**Body:**
```json
{
  "setVideoIds": ["PL..._1", "PL..._2"]
}
```

#### Reorder Playlist

```
PATCH /api/playlists/{playlistId}/reorder
```

**Body:**
```json
{
  "trackMoves": [
    {"setVideoId": "PL..._1", "newIndex": 0},
    {"setVideoId": "PL..._2", "newIndex": 1}
  ]
}
```

---

## WebSocket: `/ws/control`

### Connection

```
ws://<DESKTOP_IP>:8765/ws/control?role=mobile&roomId=ytm_xyz123
```

**Query Parameters:**
| Name | Type | Required | Description |
|------|------|----------|-------------|
| `role` | string | ✅ | `mobile` (Android app) |
| `roomId` | string | ✅ | Room ID from extension (format: `ytm_[a-z0-9]{6}`) |

### Message Format (All Messages)

```json
{
  "type": "MESSAGE_TYPE",
  "payload": { ... },
  "requestId": "optional-uuid-for-request-response"
}
```

---

### Mobile → Server (Commands)

#### Playback Control

```json
{ "type": "PLAY", "payload": {} }
{ "type": "PAUSE", "payload": {} }
{ "type": "TOGGLE_PLAY", "payload": {} }
{ "type": "NEXT", "payload": {} }
{ "type": "PREVIOUS", "payload": {} }
{ "type": "SEEK", "payload": { "positionMs": 45000 } }
{ "type": "SET_VOLUME", "payload": { "volume": 0.8 } }
{ "type": "SET_MUTED", "payload": { "muted": true } }
{ "type": "SET_SHUFFLE", "payload": { "enabled": true } }
{ "type": "SET_REPEAT", "payload": { "mode": "ALL" } }  // NONE, ONE, ALL
```

#### Playback Requests

```json
{ "type": "PLAY_TRACK", "payload": { "videoId": "dQw4w9WgXcQ", "playlistId": "PL...", "index": 0 } }
{ "type": "PLAY_PLAYLIST", "payload": { "playlistId": "PL...", "shuffle": false, "index": 0 } }
{ "type": "PLAY_RADIO", "payload": { "videoId": "dQw4w9WgXcQ" } }
```

#### Feedback

```json
{ "type": "LIKE", "payload": { "videoId": "dQw4w9WgXcQ" } }
{ "type": "DISLIKE", "payload": { "videoId": "dQw4w9WgXcQ" } }
```

#### State Sync

```json
{ "type": "REQUEST_STATE", "payload": {} }
{ "type": "PING", "payload": {} }
```

---

### Server → Mobile (State Updates)

#### Full State (on connect + periodic)

```json
{
  "type": "STATE",
  "payload": {
    "track": {
      "videoId": "dQw4w9WgXcQ",
      "title": "Never Gonna Give You Up",
      "artists": [{"name": "Rick Astley"}],
      "album": {"name": "Whenever You Need Somebody"},
      "thumbnails": [{"url": "https://..."}],
      "durationMs": 212000
    },
    "playback": {
      "isPlaying": true,
      "positionMs": 45000,
      "volume": 0.8,
      "muted": false,
      "shuffle": false,
      "repeatMode": "ALL"
    },
    "queue": {
      "currentIndex": 0,
      "tracks": [
        {"videoId": "dQw4w9WgXcQ", "title": "..."},
        {"videoId": "...", "title": "..."}
      ]
    },
    "feedback": {
      "likeStatus": "INDIFFERENT"
    }
  }
}
```

#### Playback State Delta (frequent)

```json
{
  "type": "PLAYBACK_UPDATE",
  "payload": {
    "isPlaying": true,
    "positionMs": 46500,
    "volume": 0.8
  }
}
```

#### Queue Update

```json
{
  "type": "QUEUE_UPDATE",
  "payload": {
    "currentIndex": 1,
    "tracks": [...]
  }
}
```

#### Error

```json
{
  "type": "ERROR",
  "payload": {
    "code": "TRACK_UNAVAILABLE",
    "message": "Video unavailable in your region"
  }
}
```

#### Pong

```json
{ "type": "PONG", "payload": { "timestamp": 1702800000000 } }
```

---

## Error Codes (REST + WS)

| Code | HTTP Status | Description |
|------|-------------|-------------|
| `UNAUTHENTICATED` | 401 | Cookie expired/invalid |
| `RATE_LIMITED` | 429 | Too many requests |
| `TRACK_UNAVAILABLE` | 404 | Video/region blocked |
| `PLAYLIST_NOT_FOUND` | 404 | Playlist ID invalid |
| `INTERNAL_ERROR` | 500 | ytmusicapi/server error |

---

## Versioning

- **v1** — Current (this spec)
- Breaking changes → new version in path: `/api/v2/...`
- WebSocket: backward compatible message types only

---

## Implementation Notes

1. **Server** implements all REST + WS endpoints
2. **Android** consumes REST for search/library/playlist, WS for real-time control
3. **Extension** acts as auth bridge: extracts cookies → sends to server via WS `AUTH_HEADERS`
4. **Stream URLs** expire ~6 hours; Android should re-fetch on 403/410
5. **Polling fallback:** If WS disconnects, Android can poll `/api/playback/state` every 2s