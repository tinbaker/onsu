import json, urllib.request

body = json.dumps({
    "context": {
        "client": {"clientName": "WEB_REMIX", "clientVersion": "1.20240709.01.00", "gl": "US", "hl": "en"},
        "request": {"internalExperimentFlags": [], "useSsl": True},
        "user": {"lockedSafetyMode": False},
    },
    "query": "son tung MTP",
    "params": "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D",
}).encode()

req = urllib.request.Request(
    "https://music.youtube.com/youtubei/v1/search?prettyPrint=false",
    data=body,
    headers={
        "Content-Type": "application/json",
        "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0",
        "x-youtube-client-name": "67",
        "x-youtube-client-version": "1.20240709.01.00",
        "x-origin": "https://music.youtube.com",
        "referer": "https://music.youtube.com/",
    },
)
d = json.load(urllib.request.urlopen(req, timeout=30))
tabs = d["contents"]["tabbedSearchResultsRenderer"]["tabs"]
secs = tabs[0]["tabRenderer"]["content"]["sectionListRenderer"]["contents"]
print("SECTION KEYS:", [list(s.keys()) for s in secs])
items = secs[0]["musicShelfRenderer"]["contents"]
row = items[0]["musicResponsiveListItemRenderer"]
print("ROW KEYS:", list(row.keys()))
print("FLEX:", json.dumps(row.get("flexColumns"), ensure_ascii=False)[:2500])
print("FIXED:", json.dumps(row.get("fixedColumns"), ensure_ascii=False)[:1200])
vid = row["overlay"]["musicItemThumbnailOverlayRenderer"]["content"]["musicPlayButtonRenderer"]["playNavigationEndpoint"]["watchEndpoint"]["videoId"]
print("VIDEOID:", vid)
