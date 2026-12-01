import os
import secrets
from typing import Literal
from fastapi import FastAPI, HTTPException, Header, Depends, Query
from pydantic import BaseModel, HttpUrl
from sqlalchemy import create_engine, text
from contextlib import asynccontextmanager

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
    yield
app = FastAPI(title="Independent media catalog", lifespan=lifespan)
def admin(x_api_key: str = Header(default="")):
    key = os.getenv("ADMIN_API_KEY")
    if not key or not secrets.compare_digest(key, x_api_key): raise HTTPException(401)
class Title(BaseModel):
    id: str
    kind: Literal["movie","series"]
    title: str
    year: int | None = None
    tmdb_id: int | None = None
class Episode(BaseModel):
    id: str
    series_id: str
    season: int
    episode: int
    title: str
class Source(BaseModel):
    id: str
    item_id: str
    url: HttpUrl
    rights_reference: str
def rows(sql, params=None):
    with engine.connect() as c: return [dict(r) for r in c.execute(text(sql), params or {}).mappings()]
def save(table, data):
    keys = list(data)
    sql = f"INSERT INTO {table} ({','.join(keys)}) VALUES ({','.join(':'+k for k in keys)}) ON CONFLICT(id) DO UPDATE SET " + ",".join(k+"=excluded."+k for k in keys if k!="id")
    with engine.begin() as c: c.execute(text(sql), data)
    return {"id":data["id"]}
@app.get("/health")
def health():
    rows("SELECT 1")
    return {"status":"ok"}
@app.get("/api/v1/titles")
def titles(kind: Literal["movie","series"] | None = None, q: str = "", limit: int = Query(50,ge=1,le=100), offset: int = Query(0,ge=0)):
    return rows("SELECT * FROM titles WHERE (:kind IS NULL OR kind=:kind) AND LOWER(title) LIKE LOWER(:q) ORDER BY id LIMIT :lim OFFSET :off", {"kind":kind,"q":"%"+q+"%","lim":limit,"off":offset})
@app.get("/api/v1/series/{id}/episodes")
def episodes(id: str):
    return rows("SELECT * FROM episodes WHERE series_id=:id ORDER BY season,episode",{"id":id})
@app.get("/api/v1/playback/{id}", dependencies=[Depends(admin)])
def playback(id: str):
    return rows("SELECT id,item_id,url FROM sources WHERE item_id=:id",{"id":id})
@app.put("/api/v1/admin/titles", dependencies=[Depends(admin)])
def put_title(item: Title): return save("titles",item.model_dump())
@app.put("/api/v1/admin/episodes", dependencies=[Depends(admin)])
def put_episode(item: Episode):
    if not rows("SELECT id FROM titles WHERE id=:id AND kind='series'",{"id":item.series_id}): raise HTTPException(404,"Series not found")
    return save("episodes",item.model_dump())
@app.put("/api/v1/admin/sources", dependencies=[Depends(admin)])
def put_source(item: Source):
    if not item.rights_reference.strip(): raise HTTPException(400,"Rights reference required")
    if not rows("SELECT id FROM titles WHERE id=:id UNION SELECT id FROM episodes WHERE id=:id",{"id":item.item_id}): raise HTTPException(404,"Item not found")
    return save("sources",item.model_dump(mode="json"))
