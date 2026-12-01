"""Catalog operations shared by HTTP imports and the refresh worker."""
import os
import threading
import time
import logging
import httpx
from fastapi import HTTPException
from pydantic import BaseModel, Field

log = logging.getLogger(__name__)
lock = threading.Lock()

class ImportBatch(BaseModel):
    titles: list[dict] = Field(default_factory=list, max_length=500)
    episodes: list[dict] = Field(default_factory=list, max_length=10000)
    sources: list[dict] = Field(default_factory=list, max_length=10000)

class TMDBImport(BaseModel):
    kind: str = Field(pattern='^(movie|series)$')
    tmdb_id: int = Field(gt=0)


def tmdb(path, **params):
    token = os.getenv('TMDB_ACCESS_TOKEN')
    api_key = os.getenv('TMDB_API_KEY')
    if not token and not api_key:
        raise HTTPException(503, 'Configure TMDB_ACCESS_TOKEN or TMDB_API_KEY')
    params['language'] = 'ar-SA'
    if not token:
        params['api_key'] = api_key
    try:
        with httpx.Client(timeout=30) as client:
            response = client.get('https://api.themoviedb.org/3/' + path,
                                  params=params,
                                  headers={'Authorization': 'Bearer ' + token} if token else {})
        if response.status_code == 404:
            raise HTTPException(404, 'TMDB item not found')
        if response.status_code != 200:
            raise HTTPException(502, f'TMDB returned HTTP {response.status_code}')
        return response.json()
    except (httpx.HTTPError, ValueError):
        raise HTTPException(502, 'TMDB request failed') from None


def tmdb_batch(kind, tmdb_id):
    media = 'movie' if kind == 'movie' else 'tv'
    data = tmdb(f'{media}/{tmdb_id}')
    item_id = f'tmdb-{kind}-{tmdb_id}'
    date = data.get('release_date') or data.get('first_air_date') or ''
    title = {'id': item_id, 'kind': kind, 'tmdb_id': tmdb_id,
             'title': data.get('title') or data.get('name') or data.get('original_name'),
             'year': int(date[:4]) if date[:4].isdigit() else None,
             'overview': data.get('overview'), 'poster_path': data.get('poster_path'),
             'backdrop_path': data.get('backdrop_path'),
             'original_title': data.get('original_title') or data.get('original_name')}
    episodes = []
    if kind == 'series':
        for season in data.get('seasons', []):
            number = season['season_number']
            details = tmdb(f'tv/{tmdb_id}/season/{number}')
            for episode in details.get('episodes', []):
                n = episode['episode_number']
                episodes.append({'id': f'{item_id}-s{number}-e{n}', 'series_id': item_id,
                                 'season': number, 'episode': n,
                                 'title': episode.get('name') or f'Episode {n}'})
    return ImportBatch(titles=[title], episodes=episodes)


def scheduler(stop, refresh):
    try:
        interval = max(300, int(os.getenv('SYNC_INTERVAL_SECONDS', '21600')))
    except ValueError:
        log.error('Invalid SYNC_INTERVAL_SECONDS; using six hours')
        interval = 21600
    while not stop.wait(interval):
        try:
            refresh()
        except Exception:
            # Never log remote responses, credentials or feed URLs.
            log.error('Catalog refresh failed; inspect /api/v1/admin/status')
