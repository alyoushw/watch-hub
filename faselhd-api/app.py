import os
import secrets
from typing import Literal
from fastapi import FastAPI, HTTPException, Header, Depends, Query
from pydantic import BaseModel, HttpUrl, Field, field_validator
from sqlalchemy import create_engine, text, inspect
from contextlib import asynccontextmanager
import threading
from source_access import SOURCE_BASE, inspect_source
from catalog import ImportBatch, TMDBImport, tmdb, tmdb_batch, scheduler, lock

url = os.getenv("DATABASE_URL", "sqlite:///catalog.db")
if url.startswith("postgres://"): url = url.replace("postgres://", "postgresql+psycopg://", 1)
elif url.startswith("postgresql://"): url = url.replace("postgresql://", "postgresql+psycopg://", 1)
engine = create_engine(url, pool_pre_ping=True)
@asynccontextmanager
async def lifespan(app):
    with engine.begin() as c:
        c.execute(text("CREATE TABLE IF NOT EXISTS titles (id VARCHAR(128) PRIMARY KEY, kind VARCHAR(10) NOT NULL, title TEXT NOT NULL, year INTEGER, tmdb_id INTEGER)"))
        c.execute(text("CREATE TABLE IF NOT EXISTS episodes (id VARCHAR(128) PRIMARY KEY, series_id VARCHAR(128) NOT NULL REFERENCES titles(id), season INTEGER NOT NULL, episode INTEGER NOT NULL, title TEXT NOT NULL)"))
        c.execute(text("CREATE TABLE IF NOT EXISTS sources (id VARCHAR(128) PRIMARY KEY, item_id VARCHAR(128) NOT NULL, url TEXT NOT NULL, rights_reference TEXT NOT NULL)"))
        columns = {column['name'] for column in inspect(c).get_columns('titles')}
        for name in ('overview', 'poster_path', 'backdrop_path', 'original_title', 'source_url', 'metadata_provider'):
            if name not in columns:
                c.execute(text(f'ALTER TABLE titles ADD COLUMN {name} TEXT'))
        c.execute(text("CREATE UNIQUE INDEX IF NOT EXISTS titles_tmdb_unique ON titles(kind, tmdb_id)"))
        c.execute(text("CREATE UNIQUE INDEX IF NOT EXISTS episodes_number_unique ON episodes(series_id, season, episode)"))
        c.execute(text("CREATE UNIQUE INDEX IF NOT EXISTS sources_url_unique ON sources(item_id, url)"))
        c.execute(text('CREATE TABLE IF NOT EXISTS site_updates (url TEXT PRIMARY KEY, queued_at TEXT NOT NULL, last_error TEXT)'))
        c.execute(text('CREATE TABLE IF NOT EXISTS site_visibility (url TEXT PRIMARY KEY, visible INTEGER NOT NULL)'))
        c.execute(text('CREATE TABLE IF NOT EXISTS site_maps (url TEXT PRIMARY KEY, modified TEXT NOT NULL)'))
        c.execute(text('CREATE TABLE IF NOT EXISTS site_versions (url TEXT PRIMARY KEY, sitemap TEXT NOT NULL, modified TEXT NOT NULL)'))
        c.execute(text('CREATE TABLE IF NOT EXISTS site_scan_state (id INTEGER PRIMARY KEY, last_scan TEXT NOT NULL)'))
        c.execute(text('CREATE TABLE IF NOT EXISTS source_validation (id INTEGER PRIMARY KEY, payload TEXT NOT NULL)'))
        source_columns = {column['name'] for column in inspect(c).get_columns('sources')}
        for name in ('transport', 'provider', 'label', 'referer', 'managed_by'):
            if name not in source_columns:
                c.execute(text(f'ALTER TABLE sources ADD COLUMN {name} TEXT'))
        c.execute(text('CREATE TABLE IF NOT EXISTS playback_pages (item_id VARCHAR(128) PRIMARY KEY, last_checked TEXT NOT NULL, last_error TEXT)'))
        episode_columns = {column['name'] for column in inspect(c).get_columns('episodes')}
        if 'source_url' not in episode_columns:
            c.execute(text('ALTER TABLE episodes ADD COLUMN source_url TEXT'))
        c.execute(text('CREATE TABLE IF NOT EXISTS reference_pages (url TEXT PRIMARY KEY, last_checked TEXT NOT NULL)'))
        c.execute(text("CREATE TABLE IF NOT EXISTS sync_state (id INTEGER PRIMARY KEY, last_success TEXT, last_error TEXT)"))
    stop = threading.Event()
    worker = threading.Thread(target=scheduler, args=(stop, refresh_catalog, refresh_due, process_site_updates), daemon=True)
    worker.start()
    if os.getenv('SOURCE_PROBE_ENABLED') == 'true':
        threading.Thread(target=validate_replacement_source, daemon=True).start()
    yield
    stop.set()
    worker.join(timeout=1)
    if not worker.is_alive():
        engine.dispose()
app = FastAPI(title="Independent media catalog", version="0.6.0", lifespan=lifespan)
def admin(x_api_key: str = Header(default="")):
    key = os.getenv("ADMIN_API_KEY")
    if not key or not secrets.compare_digest(key, x_api_key): raise HTTPException(401)
class Title(BaseModel):
    id: str = Field(min_length=1, max_length=128)
    kind: Literal["movie","series"]
    title: str = Field(min_length=1, max_length=1000)
    year: int | None = None
    tmdb_id: int | None = Field(default=None, gt=0)
    overview: str | None = None
    poster_path: str | None = None
    backdrop_path: str | None = None
    original_title: str | None = None
    source_url: HttpUrl | None = None
    metadata_provider: str | None = None
class Episode(BaseModel):
    id: str = Field(min_length=1, max_length=128)
    series_id: str
    season: int = Field(ge=0)
    episode: int = Field(ge=1)
    source_url: HttpUrl | None = None
    title: str = Field(min_length=1, max_length=1000)
class Source(BaseModel):
    id: str = Field(min_length=1, max_length=128)
    item_id: str
    url: HttpUrl
    rights_reference: str = Field(min_length=1, max_length=2000)
    transport: Literal['embed', 'video', 'hls'] | None = None
    provider: str | None = None
    label: str | None = None
    referer: HttpUrl | None = None
    managed_by: str | None = None
    @field_validator("rights_reference")
    @classmethod
    def rights_not_blank(cls, value):
        if not value.strip():
            raise ValueError("Rights reference required")
        return value.strip()
    @field_validator("url")
    @classmethod
    def secure_url(cls, value):
        if value.scheme != "https":
            raise ValueError("HTTPS playback URL required")
        return value
def rows(sql, params=None):
    with engine.connect() as c: return [dict(r) for r in c.execute(text(sql), params or {}).mappings()]
@app.get("/health")
def health():
    rows("SELECT 1")
    persistent = engine.dialect.name == "postgresql" or os.getenv("PERSISTENT_STORAGE") == "true"
    return {"status":"ok", "database":engine.dialect.name, "persistent":persistent,
            "configured_source":SOURCE_BASE, "source_migration_pending":migration_pending(),
            "source_validation":source_access_status(),
            "tmdb_configured":bool(os.getenv("TMDB_ACCESS_TOKEN") or os.getenv("TMDB_API_KEY")),
            "site_change_scan_seconds":300,
            "auto_refresh_seconds":os.getenv("SYNC_INTERVAL_SECONDS", "21600"),
            "database_expires_at":os.getenv("DATABASE_EXPIRES_AT"),
            "reference_sync_enabled":os.getenv("REFERENCE_SYNC_ENABLED") == "true"}
@app.get("/api/v1/titles")
def titles(kind: Literal["movie","series"] | None = None, q: str = "", limit: int = Query(50,ge=1,le=100), offset: int = Query(0,ge=0)):
    require_active_catalog()
    condition = "kind=:kind AND " if kind else ""
    return rows("SELECT * FROM titles WHERE " + condition + "NOT EXISTS (SELECT 1 FROM site_visibility v WHERE v.url=titles.source_url AND v.visible=0) AND LOWER(title) LIKE LOWER(:q) ORDER BY id LIMIT :lim OFFSET :off", {"kind":kind,"q":"%"+q+"%","lim":limit,"off":offset})
@app.get("/api/v1/series/{id}/episodes")
def episodes(id: str):
    if title_detail(id)["kind"] != "series":
        raise HTTPException(404, "Series not found")
    return rows("SELECT * FROM episodes WHERE series_id=:id AND NOT EXISTS (SELECT 1 FROM site_visibility v WHERE v.url=episodes.source_url AND v.visible=0) ORDER BY season,episode",{"id":id})
@app.get("/api/v1/playback/{id}", dependencies=[Depends(admin)])
def playback(id: str, refresh: bool = False):
    from datetime import datetime, timezone
    item = playback_item(id)
    checked = rows('SELECT last_checked FROM playback_pages WHERE item_id=:id', {'id': id})
    stale = not checked or (datetime.now(timezone.utc)-datetime.fromisoformat(checked[0]['last_checked'])).total_seconds() > 900
    if item['source_url'] and (refresh or stale):
        try:
            refresh_playback_item(item)
        except Exception as e:
            if page_removed(e):
                hide_site_page(item['source_url'])
                raise HTTPException(404, 'Item is no longer published')
            # Keep the last known records on transient network/parse failures.
            pass
    return playback_records(id)

@app.post('/api/v1/playback/{id}/resolve', dependencies=[Depends(admin)])
def resolve_playback(id: str, source_id: str):
    from playback import resolve_embed
    playback_item(id)
    sources = rows('SELECT * FROM sources WHERE id=:source_id AND item_id=:id', {'source_id': source_id, 'id': id})
    if not sources:
        raise HTTPException(404, 'Source not found')
    source = sources[0]
    if source['transport'] != 'embed':
        from playback import media_info
        try:
            info = media_info(source['url'], source.get('referer') or 'https://faselhd.courses/')
        except Exception:
            info = None
        return {'sources': [{**source, **info}] if info else [], 'fallback': None}
    try:
        direct = resolve_embed(source['url'])
    except Exception:
        direct = []
    return {'sources': direct, 'fallback': source, 'expires': 'Provider URLs may expire; resolve again on playback failure'}
@app.put("/api/v1/admin/titles", dependencies=[Depends(admin)])
def put_title(item: Title): return import_batch(ImportBatch(titles=[item.model_dump()]))
@app.put("/api/v1/admin/episodes", dependencies=[Depends(admin)])
def put_episode(item: Episode):
    return import_batch(ImportBatch(episodes=[item.model_dump()]))
@app.put("/api/v1/admin/sources", dependencies=[Depends(admin)])
def put_source(item: Source):
    return import_batch(ImportBatch(sources=[item.model_dump(mode="json")]))

@app.get('/api/v1/stats')
def stats():
    counts = {name: rows(f'SELECT COUNT(*) AS count FROM {name}')[0]['count']
              for name in ('titles', 'episodes', 'sources')}
    counts['movies'] = rows("SELECT COUNT(*) AS count FROM titles WHERE kind='movie'")[0]['count']
    counts['series'] = counts['titles'] - counts['movies']
    counts['seasons'] = rows('SELECT COUNT(*) AS count FROM (SELECT DISTINCT series_id,season FROM episodes) AS seasons')[0]['count']
    counts['items_with_sources'] = rows('SELECT COUNT(DISTINCT item_id) AS count FROM sources')[0]['count']
    counts['embed_sources'] = rows("SELECT COUNT(*) AS count FROM sources WHERE transport='embed'")[0]['count']
    counts['direct_sources'] = rows("SELECT COUNT(*) AS count FROM sources WHERE transport IN ('video','hls')")[0]['count']
    counts['playback_pages_checked'] = rows('SELECT COUNT(*) AS count FROM playback_pages')[0]['count']
    if migration_pending():
        return {"status":"source_migration_pending","source":SOURCE_BASE,
                **{k:0 for k in counts}, "legacy_archive_counts":counts,
                "legacy_archive_source":"https://faselhd.courses/"}
    return counts

@app.get('/api/v1/titles/{id}')
def title_detail(id: str):
    require_active_catalog()
    found = rows('SELECT * FROM titles WHERE id=:id', {'id': id})
    if not found or rows('SELECT url FROM site_visibility WHERE url=:url AND visible=0', {'url':found[0]['source_url']}):
        raise HTTPException(404, 'Title not found')
    return found[0]

@app.get('/api/v1/series/{id}/seasons')
def seasons(id: str):
    if title_detail(id)['kind'] != 'series':
        raise HTTPException(404, 'Series not found')
    return rows('SELECT season, COUNT(*) AS episode_count FROM episodes WHERE series_id=:id GROUP BY season ORDER BY season', {'id': id})

@app.get('/api/v1/series/{id}/seasons/{season}/episodes')
def season_episodes(id: str, season: int):
    seasons(id)
    return rows('SELECT * FROM episodes WHERE series_id=:id AND season=:season AND NOT EXISTS (SELECT 1 FROM site_visibility v WHERE v.url=episodes.source_url AND v.visible=0) ORDER BY episode', {'id': id, 'season': season})

@app.get('/api/v1/admin/status', dependencies=[Depends(admin)])
def admin_status():
    return {'counts': stats(), 'sync': rows('SELECT * FROM sync_state ORDER BY id'),
            'refresh_running': lock.locked(), 'playback_sync_running': playback_lock.locked(), 'site_updates_pending': rows('SELECT COUNT(*) AS count FROM site_updates')[0]['count'], 'site_scan': rows('SELECT last_scan FROM site_scan_state WHERE id=1')}


def import_batch(batch: ImportBatch):
    from pydantic import ValidationError
    from sqlalchemy.exc import IntegrityError
    try:
        titles_data = [Title.model_validate(item).model_dump(mode="json") for item in batch.titles]
        episodes_data = [Episode.model_validate(item).model_dump(mode="json") for item in batch.episodes]
        sources_data = [Source.model_validate(item).model_dump(mode='json') for item in batch.sources]
    except ValidationError:
        raise HTTPException(422, 'Invalid import record; check title, episode and HTTPS source schemas') from None
    counts = {'inserted': 0, 'updated': 0, 'titles': len(titles_data), 'episodes': len(episodes_data), 'sources': len(sources_data)}
    aliases = {}
    try:
        with engine.begin() as c:
            for table, items in [('titles', titles_data), ('episodes', episodes_data), ('sources', sources_data)]:
                for data in items:
                    original_id = data['id']
                    if table == 'titles':
                        if c.execute(text('SELECT id FROM episodes WHERE id=:id'), data).scalar():
                            raise HTTPException(409, 'ID already belongs to an episode')
                        existing = c.execute(text('SELECT id,kind,tmdb_id FROM titles WHERE id=:id'), data).mappings().first()
                        if existing and (existing['kind'] != data['kind'] or (existing['tmdb_id'] and existing['tmdb_id'] != data['tmdb_id'])):
                            raise HTTPException(409, 'Title ID already belongs to another content identity')
                        natural = c.execute(text('SELECT id FROM titles WHERE kind=:kind AND tmdb_id=:tmdb_id'), data).scalar() if data['tmdb_id'] else None
                    elif table == 'episodes':
                        if c.execute(text('SELECT id FROM titles WHERE id=:id'), data).scalar():
                            raise HTTPException(409, 'ID already belongs to a title')
                        data['series_id'] = aliases.get(data['series_id'], data['series_id'])
                        if not c.execute(text("SELECT id FROM titles WHERE id=:series_id AND kind='series'"), data).scalar():
                            raise HTTPException(404, 'Series not found')
                        natural = c.execute(text('SELECT id FROM episodes WHERE series_id=:series_id AND season=:season AND episode=:episode'), data).scalar()
                    else:
                        data['item_id'] = aliases.get(data['item_id'], data['item_id'])
                        title_kind = c.execute(text('SELECT kind FROM titles WHERE id=:item_id'), data).scalar()
                        episode_exists = c.execute(text('SELECT id FROM episodes WHERE id=:item_id'), data).scalar()
                        if title_kind != 'movie' and not episode_exists:
                            raise HTTPException(404, 'Playback requires a movie or episode')
                        natural = c.execute(text('SELECT id FROM sources WHERE item_id=:item_id AND url=:url'), data).scalar()
                    if natural:
                        data['id'] = natural
                    aliases[original_id] = data['id']
                    exists = c.execute(text(f'SELECT id FROM {table} WHERE id=:id'), data).scalar()
                    if exists and table == 'episodes':
                        old = c.execute(text('SELECT series_id,season,episode FROM episodes WHERE id=:id'),data).mappings().one()
                        if any(old[k] != data[k] for k in ('series_id','season','episode')):
                            raise HTTPException(409, 'Episode ID already belongs to another episode')
                    if exists and table == 'sources':
                        old = c.execute(text('SELECT item_id FROM sources WHERE id=:id'),data).scalar()
                        if old != data['item_id']:
                            raise HTTPException(409, 'Source ID already belongs to another item')
                    keys = list(data)
                    sql = f"INSERT INTO {table} ({','.join(keys)}) VALUES ({','.join(':'+k for k in keys)}) ON CONFLICT(id) DO UPDATE SET " + ','.join(k+'=excluded.'+k for k in keys if k != 'id')
                    c.execute(text(sql), data)
                    counts['updated' if exists else 'inserted'] += 1
    except IntegrityError:
        raise HTTPException(409, 'Conflicting content identity; import rolled back') from None
    return {**counts, 'ids': aliases}

@app.post('/api/v1/admin/import', dependencies=[Depends(admin)])
def batch_import(batch: ImportBatch):
    return import_batch(batch)

@app.get('/api/v1/admin/tmdb/search', dependencies=[Depends(admin)])
def tmdb_search(q: str = Query(min_length=1, max_length=200), kind: Literal['movie','series'] = 'movie'):
    return tmdb('search/' + ('movie' if kind == 'movie' else 'tv'), query=q)

@app.post('/api/v1/admin/tmdb/import', dependencies=[Depends(admin)])
def tmdb_import(item: TMDBImport):
    return import_batch(tmdb_batch(item.kind, item.tmdb_id))


def refresh_catalog():
    if migration_pending():
        return {'status': 'source_migration_pending', 'source': SOURCE_BASE}
    from datetime import datetime, timezone
    if not lock.acquire(blocking=False):
        raise HTTPException(409, 'Refresh already running')
    try:
        results = []
        reference_result = reference_sync_unlocked(int(os.getenv('REFERENCE_SYNC_LIMIT', '50'))) if os.getenv('REFERENCE_SYNC_ENABLED') == 'true' else None
        for item in rows('SELECT kind,tmdb_id FROM titles WHERE tmdb_id IS NOT NULL'):
            results.append(import_batch(tmdb_batch(item['kind'], item['tmdb_id'])))
        with engine.begin() as c:
            c.execute(text('INSERT INTO sync_state (id,last_success,last_error) VALUES (1,:now,NULL) ON CONFLICT(id) DO UPDATE SET last_success=excluded.last_success,last_error=NULL'), {'now': datetime.now(timezone.utc).isoformat()})
        playback_result = sync_playback_unlocked(100)
        return {'refreshed': len(results), 'reference': reference_result, 'playback': playback_result}
    except Exception:
        with engine.begin() as c:
            c.execute(text("INSERT INTO sync_state (id,last_error) VALUES (1,'Refresh failed; inspect configuration and retry') ON CONFLICT(id) DO UPDATE SET last_error=excluded.last_error"))
        raise
    finally:
        lock.release()

@app.post('/api/v1/admin/sync', dependencies=[Depends(admin)])
def sync():
    return refresh_catalog()


def reference_sync_unlocked(limit):
    require_active_catalog()
    from datetime import datetime, timezone
    import httpx
    from reference import catalog_urls, get, parse_page
    now = datetime.now(timezone.utc).isoformat()
    with httpx.Client(timeout=30, follow_redirects=False) as client:
        urls = catalog_urls(client)
        checked = {r['url']: r['last_checked'] for r in rows('SELECT url,last_checked FROM reference_pages')}
        urls.sort(key=lambda url: (checked.get(url, ''), url))
        selected = urls[:max(1, min(limit, 100))]
        total = {'discovered': len(urls), 'processed': 0, 'inserted': 0, 'updated': 0, 'episodes': 0, 'failed': 0}
        from concurrent.futures import ThreadPoolExecutor
        def fetch_metadata(url):
            import time
            time.sleep(.2)
            try:
                return parse_page(url, get(client, url))
            except (HTTPException, ValueError, httpx.HTTPError):
                return None
        with ThreadPoolExecutor(max_workers=2) as pool:
            fetched = list(pool.map(fetch_metadata, selected))
        for url, batch in zip(selected, fetched):
            try:
                if batch is None:
                    raise ValueError('Metadata page could not be read')
                existing = rows('SELECT * FROM titles WHERE id=:id', {'id': batch.titles[0]['id']})
                if existing and existing[0]['tmdb_id']:
                    batch.titles[0] = {**existing[0], 'source_url': url}
                result = import_batch(batch)
                for key in ('inserted', 'updated', 'episodes'):
                    total[key] += result[key]
                total['processed'] += 1
            except (HTTPException, ValueError, httpx.HTTPError):
                total['failed'] += 1
            with engine.begin() as c:
                c.execute(text('INSERT INTO reference_pages (url,last_checked) VALUES (:url,:now) ON CONFLICT(url) DO UPDATE SET last_checked=excluded.last_checked'), {'url': url, 'now': now})
        with engine.begin() as c:
            import json
            c.execute(text('INSERT INTO sync_state (id,last_success,last_error) VALUES (2,:now,:summary) ON CONFLICT(id) DO UPDATE SET last_success=excluded.last_success,last_error=excluded.last_error'), {'now': now, 'summary': json.dumps(total)})
        return total

@app.post('/api/v1/admin/reference/sync', dependencies=[Depends(admin)])
def reference_sync(limit: int = Query(50, ge=1, le=100)):
    if not lock.acquire(blocking=False):
        raise HTTPException(409, 'Refresh already running')
    try:
        return reference_sync_unlocked(limit)
    finally:
        lock.release()


@app.get('/api/v1/admin/export', dependencies=[Depends(admin)])
def export_catalog():
    return {table: rows(f'SELECT * FROM {table} ORDER BY id') for table in ('titles', 'episodes', 'sources')}


def refresh_due():
    from datetime import datetime, timezone
    try:
        interval = max(300, int(os.getenv('SYNC_INTERVAL_SECONDS', '21600')))
    except ValueError:
        interval = 21600
    successes = [r['last_success'] for r in rows('SELECT last_success FROM sync_state WHERE last_success IS NOT NULL')]
    if not successes:
        return True
    latest = datetime.fromisoformat(max(successes))
    return (datetime.now(timezone.utc) - latest).total_seconds() >= interval


playback_lock = threading.Lock()

def playback_item(id):
    require_active_catalog()
    found = rows("SELECT id,source_url FROM titles WHERE id=:id AND kind='movie' UNION ALL SELECT id,source_url FROM episodes WHERE id=:id", {'id': id})
    if not found:
        raise HTTPException(404, 'Movie or episode not found')
    urls = [found[0]['source_url']] + [r['source_url'] for r in rows('SELECT t.source_url FROM titles t JOIN episodes e ON e.series_id=t.id WHERE e.id=:id', {'id':id})]
    if any(rows('SELECT url FROM site_visibility WHERE url=:url AND visible=0', {'url':u}) for u in urls if u):
        raise HTTPException(404, 'Item is no longer published')
    return found[0]

def playback_records(id):
    return rows("SELECT id,item_id,url,transport,provider,label,referer,rights_reference FROM sources WHERE item_id=:id ORDER BY CASE WHEN transport IN ('video','hls') THEN 0 ELSE 1 END,id", {'id': id})

def refresh_playback_item(item, client=None):
    from datetime import datetime, timezone
    import httpx
    from reference import get
    from playback import extract, source_record
    now = datetime.now(timezone.utc).isoformat()
    def run(c):
        return extract(item['source_url'], get(c, item['source_url']))
    if client is None:
        with httpx.Client(timeout=25, follow_redirects=False) as c:
            found = run(c)
    else:
        found = run(client)
    # Empty or changed layouts must not silently erase known working players.
    if not found:
        raise ValueError('No published players found')
    records = [source_record(item['id'], f) for f in found]
    from sqlalchemy import bindparam
    with engine.begin() as c:
        c.execute(text('INSERT INTO site_visibility (url,visible) VALUES (:url,1) ON CONFLICT(url) DO UPDATE SET visible=1'), {'url':item['source_url']})
        for data in records:
            data['managed_by'] = 'faselhd.courses'
            keys = list(data)
            sql = f"INSERT INTO sources ({','.join(keys)}) VALUES ({','.join(':'+k for k in keys)}) ON CONFLICT(item_id,url) DO UPDATE SET " + ','.join(k+'=excluded.'+k for k in keys if k not in ('id','item_id','url'))
            c.execute(text(sql), data)
        remove = text("DELETE FROM sources WHERE item_id=:item_id AND managed_by='faselhd.courses' AND url NOT IN :urls").bindparams(bindparam('urls', expanding=True))
        c.execute(remove, {'item_id': item['id'], 'urls': [r['url'] for r in records]})
        c.execute(text('INSERT INTO playback_pages (item_id,last_checked,last_error) VALUES (:id,:now,NULL) ON CONFLICT(item_id) DO UPDATE SET last_checked=excluded.last_checked,last_error=NULL'), {'id': item['id'], 'now': now})
    return len(records)

def sync_playback_unlocked(limit):
    require_active_catalog()
    import httpx
    from concurrent.futures import ThreadPoolExecutor
    from datetime import datetime, timezone
    if not playback_lock.acquire(blocking=False):
        raise HTTPException(409, 'Playback sync already running')
    try:
        items = rows("SELECT x.id,x.source_url FROM (SELECT id,source_url FROM titles WHERE kind='movie' UNION ALL SELECT id,source_url FROM episodes) AS x LEFT JOIN playback_pages p ON p.item_id=x.id WHERE x.source_url IS NOT NULL ORDER BY COALESCE(p.last_checked,''),x.id LIMIT :lim", {'lim': limit})
        def fetch(item):
            try:
                return {'ok': True, 'sources': refresh_playback_item(item, shared_client)}
            except Exception:
                with engine.begin() as c:
                    c.execute(text("INSERT INTO playback_pages (item_id,last_checked,last_error) VALUES (:id,:now,'Page could not be refreshed') ON CONFLICT(item_id) DO UPDATE SET last_checked=excluded.last_checked,last_error=excluded.last_error"), {'id': item['id'], 'now': datetime.now(timezone.utc).isoformat()})
                return {'ok': False, 'sources': 0}
        with httpx.Client(timeout=25, follow_redirects=False) as client:
            shared_client = client
            with ThreadPoolExecutor(max_workers=4) as pool:
                results = list(pool.map(fetch, items))
        return {'processed': len(items), 'succeeded': sum(r['ok'] for r in results), 'failed': sum(not r['ok'] for r in results), 'sources_seen': sum(r['sources'] for r in results)}
    finally:
        playback_lock.release()

@app.post('/api/v1/admin/playback/sync', dependencies=[Depends(admin)])
def sync_playback(limit: int = Query(100, ge=1, le=200)):
    return sync_playback_unlocked(limit)

class SiteUpdate(BaseModel):
    url: HttpUrl

@app.post('/api/v1/admin/site-update', dependencies=[Depends(admin)])
def site_update(event: SiteUpdate):
    require_active_catalog()
    from reference import valid_url
    url = str(event.url)
    if not any(valid_url(url, section) for section in ('movies','series','episode')):
        raise HTTPException(422, 'Only FaselHD movie, series and episode URLs are accepted')
    queue_site_update(url)
    return {'status': 'queued', 'url': url}

def queue_site_update(url):
    from datetime import datetime, timezone
    with engine.begin() as c:
        c.execute(text('INSERT INTO site_updates (url,queued_at,last_error) VALUES (:url,:now,NULL) ON CONFLICT(url) DO UPDATE SET queued_at=excluded.queued_at,last_error=NULL'), {'url': url, 'now': datetime.now(timezone.utc).isoformat()})

def process_site_updates():
    if migration_pending():
        return
    if os.getenv('REFERENCE_SYNC_ENABLED') == 'true':
        scan_site_changes()
    import httpx
    from bs4 import BeautifulSoup
    from reference import get, parse_page, identity, valid_url
    from datetime import datetime, timezone, timedelta
    pending = rows('SELECT * FROM site_updates WHERE queued_at<=:now ORDER BY queued_at LIMIT 3', {'now': datetime.now(timezone.utc).isoformat()})
    for job in pending:
        try:
            url = job['url']
            with httpx.Client(timeout=25, follow_redirects=False) as client:
                content = get(client, url)
                if valid_url(url, 'episode'):
                    soup = BeautifulSoup(content, 'html.parser')
                    parent = next((a.get('href') for a in soup.select('.fho-watch a[href]') if 'العودة إلى المسلسل' in a.get_text()), None)
                    if parent and valid_url(parent, 'series'):
                        import_batch(parse_page(parent, get(client, parent)))
                    item = playback_item(identity(url))
                    refresh_playback_item(item, client)
                else:
                    batch = parse_page(url, content)
                    existing = rows('SELECT * FROM titles WHERE id=:id', {'id': batch.titles[0]['id']})
                    if existing and existing[0]['tmdb_id']:
                        batch.titles[0] = {**existing[0], 'source_url': url}
                    import_batch(batch)
                    if batch.titles[0]['kind'] == 'movie':
                        refresh_playback_item(playback_item(batch.titles[0]['id']), client)
                    else:
                        for episode in batch.episodes:
                            queue_site_update(episode['source_url'])
            with engine.begin() as c:
                c.execute(text('INSERT INTO site_visibility (url,visible) VALUES (:url,1) ON CONFLICT(url) DO UPDATE SET visible=1'), {'url':url})
                c.execute(text('DELETE FROM site_updates WHERE url=:url AND queued_at=:queued_at'), job)
        except Exception as error:
            if page_removed(error):
                hide_site_page(job['url'])
                with engine.begin() as c:
                    c.execute(text('DELETE FROM site_updates WHERE url=:url AND queued_at=:queued_at'), job)
                continue
            with engine.begin() as c:
                c.execute(text("UPDATE site_updates SET last_error='Refresh failed; will retry',queued_at=:retry WHERE url=:url AND queued_at=:queued_at"), {**job, "retry": (datetime.now(timezone.utc)+timedelta(minutes=5)).isoformat()})


@app.get('/api/v1/watch/{id}')
def public_watch(id: str):
    sources = playback(id)
    return {'item_id': id, 'sources': [{**{k:s[k] for k in ('id','label','provider','transport')}, 'embed_url':s['url'] if s['transport']=='embed' else None} for s in sources]}

@app.post('/api/v1/watch/{id}/resolve')
def public_watch_resolve(id: str, source_id: str):
    # Read-only public playback; management credentials never leave the server.
    result = resolve_playback(id, source_id)
    return {'item_id':id, 'source_id':source_id, 'sources':result['sources'],
            'status':'ready' if result['sources'] else 'unavailable',
            'message':None if result['sources'] else 'لم يتوفر رابط مباشر صالح للمشغّل الداخلي من هذا السيرفر'}


def hide_site_page(url):
    with engine.begin() as c:
        c.execute(text('INSERT INTO site_visibility (url,visible) VALUES (:url,0) ON CONFLICT(url) DO UPDATE SET visible=0'), {'url': url})
        c.execute(text("DELETE FROM sources WHERE managed_by='faselhd.courses' AND item_id IN (SELECT id FROM titles WHERE source_url=:url UNION SELECT id FROM episodes WHERE source_url=:url)"), {'url': url})

def page_removed(error):
    return isinstance(error, HTTPException) and error.detail in ('Reference site returned HTTP 404','Reference site returned HTTP 410')

def scan_site_changes():
    from datetime import datetime, timezone
    import httpx
    import xml.etree.ElementTree as ET
    from reference import BASE, NS, get, valid_url
    now = datetime.now(timezone.utc)
    last = rows('SELECT last_scan FROM site_scan_state WHERE id=1')
    if last and (now-datetime.fromisoformat(last[0]['last_scan'])).total_seconds()<300:
        return
    known_items = {r['source_url'] for r in rows('SELECT source_url FROM titles UNION SELECT source_url FROM episodes') if r['source_url']}
    maps = {r['url']:r['modified'] for r in rows('SELECT * FROM site_maps')}
    versions = {r['url']:r for r in rows('SELECT * FROM site_versions')}
    with httpx.Client(timeout=25, follow_redirects=False) as client:
        index = ET.fromstring(get(client, BASE+'sitemap_index.xml'))
        for node in index.findall('s:sitemap', NS):
            map_url=node.findtext('s:loc',namespaces=NS)
            modified=node.findtext('s:lastmod',default='',namespaces=NS)
            if not map_url or not any('/fho_'+kind+'-sitemap' in map_url for kind in ('movie','series','episode')):
                continue
            if map_url in maps and maps[map_url]==modified:
                continue
            page=ET.fromstring(get(client,map_url)); current=set()
            with engine.begin() as c:
                for entry in page.findall('s:url',NS):
                    url=entry.findtext('s:loc',namespaces=NS)
                    stamp=entry.findtext('s:lastmod',default='',namespaces=NS)
                    if not url or not any(valid_url(url,k) for k in ('movies','series','episode')):
                        continue
                    current.add(url)
                    old=versions.get(url)
                    if (old and old['modified']!=stamp) or (not old and url not in known_items):
                        c.execute(text('INSERT INTO site_updates (url,queued_at,last_error) VALUES (:url,:now,NULL) ON CONFLICT(url) DO UPDATE SET queued_at=excluded.queued_at,last_error=NULL'), {'url':url,'now':now.isoformat()})
                    c.execute(text('INSERT INTO site_versions (url,sitemap,modified) VALUES (:url,:map,:modified) ON CONFLICT(url) DO UPDATE SET sitemap=excluded.sitemap,modified=excluded.modified'), {'url':url,'map':map_url,'modified':stamp})
                for url,old in versions.items():
                    if old['sitemap']==map_url and url not in current:
                        c.execute(text('INSERT INTO site_updates (url,queued_at,last_error) VALUES (:url,:now,NULL) ON CONFLICT(url) DO UPDATE SET queued_at=excluded.queued_at,last_error=NULL'), {'url':url,'now':now.isoformat()})
                c.execute(text('INSERT INTO site_maps (url,modified) VALUES (:url,:modified) ON CONFLICT(url) DO UPDATE SET modified=excluded.modified'), {'url':map_url,'modified':modified})
    with engine.begin() as c:
        c.execute(text('INSERT INTO site_scan_state (id,last_scan) VALUES (1,:now) ON CONFLICT(id) DO UPDATE SET last_scan=excluded.last_scan'), {'now':now.isoformat()})


def migration_pending():
    return os.getenv("SOURCE_MIGRATION_PENDING") == "true"

def require_active_catalog():
    if migration_pending():
        raise HTTPException(503, "Publisher replacement in progress; previous publisher is disabled")

def source_access_status():
    import json
    found = rows("SELECT payload FROM source_validation WHERE id=1")
    return json.loads(found[0]["payload"]) if found else None

def validate_replacement_source():
    import json
    result = inspect_source()
    with engine.begin() as c:
        c.execute(text("INSERT INTO source_validation (id,payload) VALUES (1,:payload) ON CONFLICT(id) DO UPDATE SET payload=excluded.payload"),
                  {"payload":json.dumps(result, ensure_ascii=False)})
