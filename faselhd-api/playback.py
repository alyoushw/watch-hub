"""Import the owner's published players; no DRM or challenge bypass."""
import hashlib
import html
import ipaddress
import re
import socket
from urllib.parse import urljoin, urlparse
from bs4 import BeautifulSoup
import httpx

OWNER_RIGHTS = 'Owner authorization in project conversation, 2026-12-01; published by faselhd.courses'


def public_https(url, allowed_ports=(443,)):
    try:
        p = urlparse(url)
        if p.scheme != 'https' or not p.hostname or p.username or p.password or (p.port or 443) not in allowed_ports:
            return False
        addresses = socket.getaddrinfo(p.hostname, 443, type=socket.SOCK_STREAM)
        return bool(addresses) and all(ipaddress.ip_address(a[4][0]).is_global for a in addresses)
    except (ValueError, OSError):
        return False


def transport(url):
    path = urlparse(url).path.lower()
    if path.endswith('.m3u8'):
        return 'hls'
    if path.endswith(('.mp4', '.m4v', '.webm', '.mkv', '.mov')):
        return 'video'
    return 'embed'


def extract(page_url, content):
    soup = BeautifulSoup(content, 'html.parser')
    # Deliberately restricted to the actual player, excluding ads and related cards.
    root = soup.select_one('.fho-watch')
    if root is None:
        raise ValueError('Player container not found; retain previous records')
    links = []
    for node in root.select('.fho-v2-btn[data-url], .fho-server[data-url], video[src], video source[src], .fho-source-btn[href]'):
        url = node.get('data-url') or node.get('src') or node.get('href')
        links.append((url, node.get_text(' ', strip=True) or 'فيديو'))
    for node in root.select('.fho-v2-video iframe, .fho-player iframe'):
        url = node.get('data-litespeed-src') or node.get('data-src') or node.get('src')
        links.append((url, 'المشغّل'))
    found = {}
    for raw, label in links:
        if not raw:
            continue
        url = urljoin(page_url, html.unescape(raw.strip()))
        p = urlparse(url)
        if p.scheme != 'https' or not p.hostname or p.username or p.password:
            continue
        if p.hostname in ('localhost',) or p.hostname.endswith('.local'):
            continue
        try:
            if not ipaddress.ip_address(p.hostname).is_global:
                continue
        except ValueError:
            pass
        if url not in found:
            found[url] = {'url': url, 'label': label[:150], 'provider': p.hostname,
                          'transport': transport(url), 'referer': page_url}
    return list(found.values())


def source_record(item_id, item):
    digest = hashlib.sha256((item_id + '\n' + item['url']).encode()).hexdigest()[:40]
    return {'id': 'published-' + digest, 'item_id': item_id,
            'rights_reference': OWNER_RIGHTS, **item}


def resolve_embed(url):
    # Only fetch a provider already stored for the requested item; never user URLs.
    # Follow no redirects, execute no scripts and do not solve host challenges.
    if not public_https(url):
        return []
    with httpx.Client(timeout=15, follow_redirects=False) as client:
        response = client.get(url, headers={'Referer': 'https://faselhd.courses/'})
        if response.status_code != 200 or len(response.content) > 2_000_000:
            return []
        content = response.text
    soup = BeautifulSoup(content, 'html.parser')
    candidates = [n.get('src') for n in soup.select('video[src], video source[src]')]
    # Public, literal player configuration only; no eval/unpacking/decryption.
    candidates += re.findall(r'''[\"']?(?:file|src)[\"']?\s*:\s*["'](https://[^"'\s<>]+\.(?:mp4|m3u8)(?:\?[^"'\s<>]*)?)["']''', content.replace('\\/', '/'), re.I)
    found = []
    for candidate in dict.fromkeys(candidates):
        if not candidate or transport(candidate) == 'embed':
            continue
        candidate = html.unescape(candidate)
        try:
            info = media_info(candidate, url)
        except (httpx.HTTPError, ValueError):
            info = None
        if info:
            variants = info.pop('variants', [])
            if variants:
                for variant in variants:
                    found.append({'referer':url,'provider':urlparse(url).hostname,**info,**variant})
            else:
                found.append({'url':candidate,'referer':url,'provider':urlparse(url).hostname,**info})
    return found


def media_info(url, referer):
    import struct
    if not public_https(url, (443, 183)):
        return None
    with httpx.Client(timeout=20, follow_redirects=False) as client:
        with client.stream('GET', url, headers={'Range':'bytes=0-65535','Referer':referer}) as r:
            if r.status_code not in (200,206):
                return None
            chunks = bytearray()
            for chunk in r.iter_bytes(8192):
                chunks.extend(chunk)
                if len(chunks)>=65536:
                    break
    data = bytes(chunks)
    if len(data)>=8 and data[4:8]==b'ftyp':
        height = width = None
        def boxes(start, end):
            nonlocal height, width
            pos=start
            while pos+8<=min(end,len(data)):
                size=int.from_bytes(data[pos:pos+4],'big'); kind=data[pos+4:pos+8]
                if size<8:break
                if kind in (b'moov',b'trak'):
                    boxes(pos+8,min(pos+size,len(data)))
                elif kind==b'tkhd' and pos+size<=len(data) and size>=84:
                    w,h=struct.unpack('>II',data[pos+size-8:pos+size])
                    if w>>16 and h>>16:width,height=w>>16,h>>16
                pos+=size
        boxes(0,len(data))
        return {'transport':'video','mime_type':'video/mp4','width':width,'height':height,
                'quality':f'{height}p' if height else None}
    if data.lstrip(b'\xef\xbb\xbf \r\n').startswith(b'#EXTM3U'):
        lines = data.decode('utf-8', errors='replace').splitlines()
        variants = []
        for index, line in enumerate(lines):
            if line.startswith('#EXT-X-STREAM-INF:'):
                resolution = re.search(r'RESOLUTION=(\d+)x(\d+)', line)
                child = next((v.strip() for v in lines[index+1:] if v.strip() and not v.startswith('#')), None)
                if child:
                    child_url = urljoin(url, child)
                    if urlparse(child_url).scheme == 'https':
                        variants.append({'url':child_url, 'height':int(resolution.group(2)) if resolution else None,
                                         'quality':resolution.group(2)+'p' if resolution else None})
        # Keep external audio groups attached to their master playlist.
        external_audio = any(line.startswith('#EXT-X-STREAM-INF:') and 'AUDIO=' in line for line in lines)
        return {'transport':'hls','mime_type':'application/x-mpegURL','quality':'متعدد' if external_audio else None, 'variants':[] if external_audio else variants}
    return None
