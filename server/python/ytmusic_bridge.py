#!/usr/bin/env python
"""ytmusicapi bridge for the YT Music Remote server.

Protocol: newline-delimited JSON on stdin/stdout, one long-lived process.

  request  {"method": "search", "params": {...}, "cookies": "<raw Cookie header|null>", "id": 1}
  response {"id": 1, "result": {...}}
           {"id": 1, "error": {"code": "UNAUTHENTICATED", "message": "..."}}

Every response carries the request `id` so the TypeScript side can correlate
concurrent calls. stdout is reserved for protocol lines; anything else (warnings,
tracebacks) goes to stderr.
"""

import json
import os
import re
import sys
import time
import traceback
from hashlib import sha256
from urllib.parse import parse_qs, urlparse

from ytmusicapi import YTMusic
from ytmusicapi.exceptions import YTMusicError, YTMusicUserError
from ytmusicapi.helpers import initialize_headers

try:  # yt-dlp is what makes a *playable* stream URL possible, see _stream_info.
    import yt_dlp
except ImportError:  # pragma: no cover - reported as INTERNAL_ERROR per request
    yt_dlp = None

YTM_ORIGIN = "https://music.youtube.com"

# ytmusicapi instances are cached by cookie header: constructing one costs a
# visitor-id round trip to music.youtube.com.
_ytm_cache: dict[str, YTMusic] = {}


class BridgeError(Exception):
    """Carries a spec error code (`docs/.../ytmusic-native-api-contract.md`)."""

    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


# --------------------------------------------------------------------------- helpers


def _browser_headers(cookies: str | None) -> dict[str, str] | None:
    """Turn the extension's raw `Cookie:` header into ytmusicapi browser auth."""
    if not cookies or "__Secure-3PAPISID" not in cookies:
        return None
    headers = dict(initialize_headers())
    headers["cookie"] = cookies
    headers["origin"] = YTM_ORIGIN
    # Value is recomputed per request by ytmusicapi; only the SAPISIDHASH marker
    # selects browser auth in determine_auth_type().
    headers["authorization"] = "SAPISIDHASH 0_0"
    return headers


def get_client(cookies: str | None) -> YTMusic:
    headers = _browser_headers(cookies)
    key = sha256(json.dumps(headers, sort_keys=True).encode()).hexdigest() if headers else "anonymous"
    client = _ytm_cache.get(key)
    if client is None:
        client = YTMusic(auth=json.dumps(headers)) if headers else YTMusic()
        # Keep the cache tiny; a new cookie header replaces the old client.
        _ytm_cache.clear()
        _ytm_cache[key] = client
    return client


def _require_auth(cookies: str | None) -> YTMusic:
    if not _browser_headers(cookies):
        raise BridgeError("UNAUTHENTICATED", "No valid cookies (missing __Secure-3PAPISID)")
    return get_client(cookies)


def _duration_seconds(track: dict) -> int | None:
    if isinstance(track.get("duration_seconds"), int):
        return track["duration_seconds"]
    duration = track.get("duration")
    if isinstance(duration, str) and duration.count(":") == 1:
        minutes, seconds = duration.split(":")
        if minutes.isdigit() and seconds.isdigit():
            return int(minutes) * 60 + int(seconds)
    length = track.get("length")  # watch-playlist uses `length`
    if isinstance(length, str) and length.count(":") == 1:
        minutes, seconds = length.split(":")
        if minutes.isdigit() and seconds.isdigit():
            return int(minutes) * 60 + int(seconds)
    return None


def normalize_track(track: dict) -> dict:
    """Map a ytmusicapi row onto the spec's track shape."""
    duration_seconds = _duration_seconds(track)
    out: dict = {
        "videoId": track.get("videoId"),
        "title": track.get("title"),
    }
    artists = track.get("artists") or []
    out["artists"] = [{"name": a.get("name"), "id": a.get("id")} for a in artists if isinstance(a, dict)]
    album = track.get("album")
    out["album"] = {"name": album.get("name"), "id": album.get("id")} if isinstance(album, dict) else None
    out["duration"] = track.get("duration") or track.get("length")
    out["durationSeconds"] = duration_seconds
    out["thumbnails"] = track.get("thumbnails") or []
    out["isExplicit"] = track.get("isExplicit")
    if "likeStatus" in track:
        out["likeStatus"] = track["likeStatus"]
    if "feedbackTokens" in track:
        out["feedbackTokens"] = track["feedbackTokens"]
    if "setVideoId" in track:
        out["setVideoId"] = track["setVideoId"]
    return out


def _paginate(items: list, limit: int, page: int) -> list:
    start = max(0, (page - 1) * limit)
    return items[start : start + limit]


def normalize_playlist(playlist: dict) -> dict:
    author = playlist.get("author")
    if isinstance(author, dict):
        author_name = author.get("name")
    else:
        author_name = author
    return {
        "playlistId": playlist.get("playlistId"),
        "title": playlist.get("title"),
        "description": playlist.get("description"),
        "thumbnails": playlist.get("thumbnails") or [],
        "trackCount": playlist.get("count") or playlist.get("trackCount"),
        "author": author_name,
        "isOwner": bool(playlist.get("isOwned") or playlist.get("isOwner")),
    }


# --------------------------------------------------------------------------- methods


def method_search(params: dict, cookies: str | None) -> dict:
    client = get_client(cookies)
    query = params.get("query") or ""
    if not query:
        raise BridgeError("INTERNAL_ERROR", "search requires a non-empty query")
    search_filter = params.get("filter") or "songs"
    limit = int(params.get("limit") or 20)
    page = int(params.get("page") or 1)

    # ytmusicapi has no page parameter: over-fetch, then slice.
    raw = client.search(query, filter=search_filter, limit=min(limit * page, 200))
    tracks = [normalize_track(item) for item in raw if isinstance(item, dict)]
    return {
        "results": _paginate(tracks, limit, page),
        "totalResults": len(tracks),
    }


def method_get_liked_songs(params: dict, cookies: str | None) -> dict:
    client = _require_auth(cookies)
    limit = int(params.get("limit") or 50)
    page = int(params.get("page") or 1)
    raw = client.get_library_songs(limit=min(limit * page, 500))
    tracks = [normalize_track(item) for item in raw if isinstance(item, dict)]
    return {"tracks": _paginate(tracks, limit, page), "total": len(tracks)}


def method_get_library_playlists(params: dict, cookies: str | None) -> dict:
    client = _require_auth(cookies)
    limit = params.get("limit")
    raw = client.get_library_playlists(limit=int(limit) if limit else None)
    return {"playlists": [normalize_playlist(p) for p in raw if isinstance(p, dict)]}


def method_get_playlist(params: dict, cookies: str | None) -> dict:
    client = get_client(cookies)
    playlist_id = params.get("playlistId")
    if not playlist_id:
        raise BridgeError("INTERNAL_ERROR", "get_playlist requires playlistId")
    limit = int(params.get("limit") or 100)
    page = int(params.get("page") or 1)
    try:
        raw = client.get_playlist(playlist_id, limit=min(limit * page, 500))
    except Exception as err:  # ytmusicapi raises KeyError/YTMusicServerError for bad ids
        if _looks_like_missing(err):
            raise BridgeError("PLAYLIST_NOT_FOUND", f"Playlist not found: {playlist_id}") from err
        raise
    tracks = [normalize_track(item) for item in raw.get("tracks", []) if isinstance(item, dict)]
    return {
        "playlistId": raw.get("id") or playlist_id,
        "title": raw.get("title"),
        "tracks": _paginate(tracks, limit, page),
        "totalTracks": raw.get("trackCount", len(tracks)),
    }


def method_get_stream_url(params: dict, cookies: str | None) -> dict:
    """Resolve a playable audio URL.

    ytmusicapi's `get_song()` exposes adaptive formats only as `signatureCipher`
    (no usable URL, and the cipher URL answers 403), and yt-dlp already owns the
    n-signature/JS-player solving this requires, so yt-dlp does the resolution.
    """
    video_id = params.get("videoId")
    if not video_id:
        raise BridgeError("INTERNAL_ERROR", "get_stream_url requires videoId")
    if yt_dlp is None:
        raise BridgeError("INTERNAL_ERROR", "yt-dlp is not installed (pip install yt-dlp)")

    cookie_file = _write_cookie_file(cookies)
    options = {
        "quiet": True,
        "no_warnings": True,
        "noplaylist": True,
        "format": "bestaudio/best",
        "skip_download": True,
    }
    if cookie_file:
        options["cookiefile"] = cookie_file

    try:
        with yt_dlp.YoutubeDL(options) as ydl:
            info = ydl.extract_info(f"{YTM_ORIGIN}/watch?v={video_id}", download=False)
    except yt_dlp.utils.DownloadError as err:
        message = str(err)
        if "unavailable" in message.lower() or "private" in message.lower():
            raise BridgeError("TRACK_UNAVAILABLE", f"Track unavailable: {video_id}") from err
        if "429" in message or "too many requests" in message.lower():
            raise BridgeError("RATE_LIMITED", "YouTube rate limited the stream request") from err
        raise BridgeError("INTERNAL_ERROR", message) from err
    finally:
        if cookie_file:
            try:
                os.remove(cookie_file)
            except OSError:
                pass

    if not info or not info.get("url"):
        raise BridgeError("TRACK_UNAVAILABLE", f"No audio stream for {video_id}")

    expires_in = _expires_in(info["url"])
    abr = info.get("abr") or 0
    quality = "high" if abr >= 192 else "medium" if abr >= 96 else "low"
    ext = info.get("ext") or "webm"
    return {
        "url": info["url"],
        "expiresIn": expires_in,
        "quality": quality,
        "mimeType": f"audio/{'mp4' if ext == 'm4a' else ext}",
        # Not in the spec, but ExoPlayer needs the UA that YouTube issued the URL to.
        "userAgent": (info.get("http_headers") or {}).get("User-Agent"),
    }


def method_get_watch_playlist(params: dict, cookies: str | None) -> dict:
    client = get_client(cookies)
    video_id = params.get("videoId")
    if not video_id:
        raise BridgeError("INTERNAL_ERROR", "get_watch_playlist requires videoId")
    raw = client.get_watch_playlist(
        videoId=video_id,
        limit=int(params.get("limit") or 25),
        radio=bool(params.get("radio")),
    )
    tracks = [normalize_track(item) for item in raw.get("tracks", []) if isinstance(item, dict)]
    return {"tracks": tracks}


def method_create_playlist(params: dict, cookies: str | None) -> dict:
    client = _require_auth(cookies)
    title = params.get("title")
    if not title:
        raise BridgeError("INTERNAL_ERROR", "create_playlist requires a title")
    playlist_id = client.create_playlist(
        title=title,
        description=params.get("description") or "",
        privacy_status=params.get("privacyStatus") or "PRIVATE",
        source_playlist=params.get("sourcePlaylistId"),
    )
    if not isinstance(playlist_id, str):
        raise BridgeError("INTERNAL_ERROR", f"Unexpected create_playlist response: {playlist_id}")
    return {"playlistId": playlist_id, "title": title}


def method_add_playlist_items(params: dict, cookies: str | None) -> dict:
    client = _require_auth(cookies)
    playlist_id = params.get("playlistId")
    video_ids = params.get("videoIds") or []
    if not playlist_id or not video_ids:
        raise BridgeError("INTERNAL_ERROR", "add_playlist_items requires playlistId and videoIds")
    client.add_playlist_items(playlist_id, video_ids, source_playlist=params.get("sourcePlaylistId"))
    return {"success": True}


def method_remove_playlist_items(params: dict, cookies: str | None) -> dict:
    client = _require_auth(cookies)
    playlist_id = params.get("playlistId")
    set_video_ids = params.get("setVideoIds") or []
    if not playlist_id or not set_video_ids:
        raise BridgeError("INTERNAL_ERROR", "remove_playlist_items requires playlistId and setVideoIds")
    # ytmusicapi infers setVideoId/videoId from the playlist when only the former is present.
    client.remove_playlist_items(playlist_id, [{"setVideoId": sid} for sid in set_video_ids])
    return {"success": True}


def method_reorder_playlist(params: dict, cookies: str | None) -> dict:
    client = _require_auth(cookies)
    playlist_id = params.get("playlistId")
    moves = params.get("trackMoves") or []
    if not playlist_id or not moves:
        raise BridgeError("INTERNAL_ERROR", "reorder_playlist requires playlistId and trackMoves")
    # edit_playlist moves one item per call: `moveItem=(setVideoId, predecessorSetVideoId)`.
    ordered = sorted(moves, key=lambda move: int(move.get("newIndex", 0)))
    predecessor = ""
    for move in ordered:
        client.edit_playlist(playlist_id, moveItem=(move["setVideoId"], predecessor))
        predecessor = move["setVideoId"]
    return {"success": True}


def method_get_artist(params: dict, cookies: str | None) -> dict:
    return get_client(cookies).get_artist(params.get("browseId"))


def method_get_album(params: dict, cookies: str | None) -> dict:
    return get_client(cookies).get_album(params.get("browseId"))


def method_get_home(params: dict, cookies: str | None) -> dict:
    return {"sections": get_client(cookies).get_home()}


def method_get_search_suggestions(params: dict, cookies: str | None) -> dict:
    return {"suggestions": get_client(cookies).get_search_suggestions(params.get("query") or "")}


METHODS = {
    "search": method_search,
    "get_liked_songs": method_get_liked_songs,
    "get_library_playlists": method_get_library_playlists,
    "get_playlist": method_get_playlist,
    "get_stream_url": method_get_stream_url,
    "get_watch_playlist": method_get_watch_playlist,
    "create_playlist": method_create_playlist,
    "add_playlist_items": method_add_playlist_items,
    "remove_playlist_items": method_remove_playlist_items,
    "reorder_playlist": method_reorder_playlist,
    "get_artist": method_get_artist,
    "get_album": method_get_album,
    "get_home": method_get_home,
    "get_search_suggestions": method_get_search_suggestions,
}


# --------------------------------------------------------------------------- plumbing


def _looks_like_missing(err: Exception) -> bool:
    text = f"{type(err).__name__}: {err}".lower()
    return any(token in text for token in ("not found", "playlistnotfound", "keyerror", "nonexistent"))


def _expires_in(url: str) -> int:
    """Read `expire=<epoch>` from a googlevideo URL; fall back to the usual 6h."""
    try:
        query = parse_qs(urlparse(url).query)
        expire = int(query["expire"][0])
        return max(0, expire - int(time.time()))
    except (KeyError, ValueError, IndexError):
        return 21600


def _write_cookie_file(cookies: str | None) -> str | None:
    """Materialise the Cookie header as a Netscape cookie jar for yt-dlp."""
    if not cookies:
        return None
    domains = (".youtube.com", ".music.youtube.com")
    lines = ["# Netscape HTTP Cookie File", ""]
    for pair in cookies.split(";"):
        if "=" not in pair:
            continue
        name, value = pair.split("=", 1)
        name, value = name.strip(), value.strip()
        if not name:
            continue
        for domain in domains:
            lines.append("\t".join([domain, "TRUE", "/", "TRUE", "2147483647", name, value]))
    path = os.path.join(os.environ.get("TEMP", "."), f"ytm-cookies-{os.getpid()}.txt")
    with open(path, "w", encoding="utf-8") as handle:
        handle.write("\n".join(lines) + "\n")
    return path


def _error_code(err: Exception) -> str:
    if isinstance(err, BridgeError):
        return err.code
    if isinstance(err, YTMusicUserError):
        return "UNAUTHENTICATED"
    if isinstance(err, YTMusicError):
        return "INTERNAL_ERROR"
    status = getattr(getattr(err, "response", None), "status_code", None)
    if status in (401, 403):
        return "UNAUTHENTICATED"
    if status == 429:
        return "RATE_LIMITED"
    if status == 404:
        return "TRACK_UNAVAILABLE"
    if isinstance(err, KeyError) and "playlist" in str(err).lower():
        return "PLAYLIST_NOT_FOUND"
    return "INTERNAL_ERROR"


def handle(request: dict) -> dict:
    request_id = request.get("id")
    method_name = request.get("method")
    handler = METHODS.get(method_name)
    if handler is None:
        return {"id": request_id, "error": {"code": "INTERNAL_ERROR", "message": f"Unknown method: {method_name}"}}
    try:
        result = handler(request.get("params") or {}, request.get("cookies"))
        return {"id": request_id, "result": result}
    except Exception as err:  # every failure becomes a protocol error line
        code = _error_code(err)
        message = err.message if isinstance(err, BridgeError) else str(err) or type(err).__name__
        if code == "INTERNAL_ERROR":
            print(f"[bridge] {method_name} failed: {traceback.format_exc()}", file=sys.stderr, flush=True)
        return {"id": request_id, "error": {"code": code, "message": message}}


def main() -> None:
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            request = json.loads(line)
        except json.JSONDecodeError as err:
            print(f"[bridge] malformed request: {err}", file=sys.stderr, flush=True)
            continue
        response = handle(request)
        sys.stdout.write(json.dumps(response) + "\n")
        sys.stdout.flush()


if __name__ == "__main__":
    main()
