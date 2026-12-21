## Goal
- Fix season-specific TMDB poster/overview for anthology series with rate limiting

## Constraints & Preferences
- ADB device at `192.168.2.209:5555` (Amlogic-based Android TV box)
- App package: `com.kraat.lostfilmnewtv`, main activity: `.MainActivity`
- The Android app loads artwork directly from LostFilm and the TMDB image CDN

## Progress
### Done
- **Root cause found:** `tmdbCacheKey` strips season/episode from URL → all seasons of same series share cache → wrong poster/overview
- **TmdbPosterClient — added `getSeasonImages(tmdbId, seasonNumber)`** — calls `/tv/{id}/season/{N}/images` with ru→en→null fallback
- **TmdbPosterClient — added `getSeasonOverviewRu(tmdbId, seasonNumber)`** — calls `/tv/{id}/season/{N}?language=ru-RU`
- **`tmdbCacheKey` made season-aware** — now uses `/series/<slug>/season_N/` key when season present, `/series/<slug>/` for base URL
- **`performSearch` tries season images** — calls `getSeasonImages` first, merges with series images via `mergeSeasonAndSeriesImages`
- **`resolveSeriesOverview` tries season overview** — calls `getSeasonOverviewRu`, falls back to `getSeriesOverviewRu`
- **Cached paths no longer extra API calls** — Room stores per-season data via season-aware cacheKey; `seasonOverviewCache` memory LRU stores overviews; `seasonOverviewNegativeCache` (24h TTL) prevents retries on 404
- **In-memory cache path optimized** — when `seriesOverviewRu`/`movieOverviewRu` already in cached `TmdbImageUrls`, skip `resolveOverviews` re-fetch; only get episode overview if null
- **`resolveSeriesOverview` rate-limited** — `seasonOverviewMutex` with 150ms minimum gap to avoid TMDB 429
- **Global rate limiter in `TmdbPosterClient`** — companion object mutex enforces 300ms minimum between ALL TMDB API calls; 0 HTTP 429 observed in logs after deploy
- **`fetchImages`/`fetchOverview` made `suspend`** — to support `rateLimit()` call inside them
- All 472 Android unit tests pass

### In Progress
- (none)

### Blocked
- (none)

## Key Decisions
- Month-long `images` TTL for season images (same as series) since season posters rarely change
- 24h negative cache for season overview 404s — avoids retries; `resolveSeriesOverview` falls through to series-level overview
- 300ms global rate limiter in `TmdbPosterClient` companion object — serializes all TMDB requests to stay under 4 req/s TMDB limit; acceptable cold-start latency (~36s for 30 series × ~4 calls each)

## Next Steps
1. Verify on device that Террор S3 now shows correct poster and overview
2. Push feature branch and create PR

## Critical Context
- TMDB ID 75191 (Террор season 3) episode overviews return 404 even from direct TMDB API — not a proxy problem
- KP filmId 738318 has Террор S3 episode data but `synopsis=null` for most episodes
- `logcat -c` unreliable on this device — use `-d` with grep

## Relevant Files
- `app/src/main/java/com/kraat/lostfilmnewtv/data/network/TmdbPosterClient.kt` — `getSeasonImages()`, `getSeasonOverviewRu()`, `rateLimit()` companion object, suspend `fetchImages`/`fetchOverview`
- `app/src/main/java/com/kraat/lostfilmnewtv/data/poster/TmdbPosterResolver.kt` — season-aware `tmdbCacheKey`, season overview with rate limit + negative cache, in-memory cache shortcut, `seasonOverviewMutex`
