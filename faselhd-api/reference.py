"""Public catalog metadata only. Never inspect player scripts or extract video URLs."""
import hashlib
import json
import re
import time
from urllib.parse import urlparse, urljoin
import xml.etree.ElementTree as ET
import httpx
from bs4 import BeautifulSoup
from fastapi import HTTPException
from catalog import ImportBatch

BASE = 'https://faselhd.courses/'
NS = {'s': 'http://www.sitemaps.org/schemas/sitemap/0.9'}


def valid_url(url, section=None):
    p = urlparse(url)
    return p.scheme == 'https' and p.hostname == 'faselhd.courses' and not p.username and (not section or (p.path.startswith('/' + section + '/') and bool(p.path[len(section)+2:].strip('/'))))


def get(client, url):
    if not valid_url(url):
        raise ValueError('Unexpected metadata host')
    r = client.get(url)
    if r.status_code != 200:
        raise HTTPException(502, f'Reference site returned HTTP {r.status_code}')
    return r.text


def identity(url):
    return 'fasel-' + hashlib.sha256(url.rstrip('/').encode()).hexdigest()[:32]


def catalog_urls(client):
    root = ET.fromstring(get(client, BASE + 'sitemap_index.xml'))
    maps = [n.text for n in root.findall('s:sitemap/s:loc', NS)
            if n.text and re.search(r'/fho_(series|movie)-sitemap\d*\.xml$', n.text)]
    if not maps:
        raise ValueError('No supported metadata sitemaps')
    urls = set()
    for url in maps:
        page = ET.fromstring(get(client, url))
        for node in page.findall('s:url/s:loc', NS):
            if node.text and (valid_url(node.text, 'series') or valid_url(node.text, 'movies')):
                urls.add(node.text)
        time.sleep(.15)
    return sorted(urls)


def parse_page(url, html):
    soup = BeautifulSoup(html, 'html.parser')
    heading = soup.select_one('h1.entry-title') or soup.select_one('h1')
    if not heading:
        raise ValueError('Missing title heading')
    name = heading.get_text(' ', strip=True)
    if not name:
        raise ValueError('Empty title')
    kind = 'series' if valid_url(url, 'series') else 'movie'
    year_match = re.search(r'\b(19\d{2}|20\d{2})\b', name)
    item = {'id': identity(url), 'kind': kind, 'title': name,
            'year': int(year_match.group()) if year_match else None,
            'source_url': url, 'metadata_provider': 'faselhd.courses'}
    episodes = []
    for section in soup.select('section.fho-season') if kind == 'series' else []:
        h = section.select_one('h2')
        m = re.search(r'\d+', h.get_text()) if h else None
        if not m:
            continue  # Do not invent a season number.
        season = int(m.group())
        for a in section.select('a.fho-ep[href]'):
            episode_url = urljoin(BASE, a['href'])
            number = a.select_one('strong')
            number_match = re.fullmatch(r'\d+', number.get_text(strip=True)) if number else None
            if not valid_url(episode_url, 'episode') or not number_match:
                continue
            n = int(number_match.group())
            if n < 1:
                continue
            episodes.append({'id': identity(episode_url), 'series_id': item['id'], 'season': season,
                             'episode': n, 'title': f'الحلقة {n}', 'source_url': episode_url})
    return ImportBatch(titles=[item], episodes=episodes)
