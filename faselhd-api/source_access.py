"""Read-only validation of the replacement publisher before importing its data."""
import json
from urllib.parse import urljoin, urlparse
import httpx
from bs4 import BeautifulSoup

SOURCE_BASE = "https://web12112x.faselhdx.buzz/"

def inspect_source():
    result = {"source": SOURCE_BASE, "pages": [], "ready_for_adapter": False}
    paths = ["/", "/main", "/robots.txt", "/sitemap_index.xml", "/?s=skam"]
    try:
        with httpx.Client(timeout=20, follow_redirects=True,
                          headers={"User-Agent": "FaselHD-Catalog/0.6 (source validation)"}) as client:
            for path in paths:
                url = urljoin(SOURCE_BASE, path)
                response = client.get(url)
                url = str(response.url)
                soup = BeautifulSoup(response.text[:500000], "html.parser")
                title = soup.title.get_text(" ", strip=True) if soup.title else ""
                text = soup.get_text(" ", strip=True)
                markers = ("Just a moment", "Checking your browser", "Attention Required",
                           "cf-chl-", "challenge-platform", "verify you are human")
                challenge = any(m.lower() in response.text.lower() for m in markers)
                page = {"path": path, "status": response.status_code, "title": title[:180],
                        "url": url, "content_type": response.headers.get("content-type", ""),
                        "challenge": challenge}
                if response.is_redirect:
                    location = urljoin(url, response.headers.get("location", ""))
                    parsed = urlparse(location)
                    page["redirect"] = parsed.scheme + "://" + parsed.netloc + parsed.path
                if response.status_code == 200 and not challenge:
                    links = []
                    for a in soup.select("a[href]"):
                        link = urljoin(url, a["href"])
                        parsed = urlparse(link)
                        if parsed.hostname == urlparse(url).hostname:
                            label = a.get_text(" ", strip=True)
                            if label and len(links) < 35:
                                links.append({"url": link, "label": label[:120],
                                              "class": a.get("class", [])})
                    page["links"] = links
                    page["text_excerpt"] = text[:1800]
                    page["player_elements"] = len(soup.select("video, source, iframe"))
                    if path == "/":
                        result["ready_for_adapter"] = True
                result["pages"].append(page)
                print("SOURCE_ACCESS " + json.dumps(page, ensure_ascii=False), flush=True)
                if challenge or (path == "/" and response.status_code != 200):
                    result["ready_for_adapter"] = False
                    result["blocked_path"] = path
                    result["blocked_status"] = response.status_code
                    # Do not retry protected pages or change request identity.
                    break
    except Exception as error:
        result["error_type"] = type(error).__name__
        print("SOURCE_ACCESS " + json.dumps({"error_type":type(error).__name__}), flush=True)
    return result
