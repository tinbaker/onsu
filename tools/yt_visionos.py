"""Xac minh VISIONOS + visitorData: tai TRON file audio, doi chieu contentLength."""
import json, re, sys, urllib.request, urllib.error, urllib.parse, http.cookiejar

UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"
CJ = http.cookiejar.CookieJar()
OPENER = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(CJ))


def req(url, headers=None, method="GET", data=None, timeout=30):
    r = urllib.request.Request(url, data=data, method=method)
    for k, v in (headers or {}).items():
        r.add_header(k, v)
    try:
        with OPENER.open(r, timeout=timeout) as resp:
            return resp.status, dict(resp.headers), resp.read()
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers or {}), e.read()
    except Exception as e:
        return 0, {}, str(e).encode()


def warm():
    req("https://www.youtube.com/", {"User-Agent": UA})
    st, _, b = req("https://www.youtube.com/embed/dQw4w9WgXcQ", {"User-Agent": UA})
    m = re.search(r'"visitorData":"([^"]+)"', b.decode("utf-8", "replace"))
    vd = m.group(1) if m else None
    cookies = {c.name: c.value for c in CJ}
    if not vd and "VISITOR_INFO1_LIVE" in cookies:
        vd = cookies["VISITOR_INFO1_LIVE"]
    return vd, cookies


def resolve(video, vd, cookies):
    ctx = {"clientName": "VISIONOS", "clientVersion": "0.1", "gl": "US", "hl": "en",
           "userAgent": UA, "osName": "visionOS", "osVersion": "1.3.21O771",
           "deviceMake": "Apple", "deviceModel": "RealityDevice14,1", "friendlyName": "visionOS"}
    if vd:
        ctx["visitorData"] = vd
    body = {"context": {"client": ctx, "user": {"lockedSafetyMode": False}},
            "videoId": video, "contentCheckOk": True, "racyCheckOk": True}
    headers = {"Content-Type": "application/json", "User-Agent": UA,
               "x-youtube-client-name": "101", "x-youtube-client-version": "0.1",
               "x-origin": "https://www.youtube.com", "referer": "https://www.youtube.com/",
               "origin": "https://www.youtube.com",
               "X-Youtube-Bootstrap-Logged-In": "false", "X-Goog-AuthUser": "0",
               "Accept-Language": "en-US,en;q=0.9"}
    if vd:
        headers["X-Goog-Visitor-Id"] = vd
    if cookies:
        headers["Cookie"] = "; ".join(f"{k}={v}" for k, v in cookies.items())
    st, _, b = req("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", headers,
                   method="POST", data=json.dumps(body).encode())
    d = json.loads(b.decode("utf-8", "replace"))
    ps = d.get("playabilityStatus") or {}
    print("status:", ps.get("status"), ps.get("reason"))
    fmts = ((d.get("streamingData") or {}).get("adaptiveFormats") or [])
    audio = [f for f in fmts if str(f.get("mimeType", "")).startswith("audio/")]
    def rank(f):
        q = {"AUDIO_QUALITY_HIGH": 3, "AUDIO_QUALITY_MEDIUM": 2, "AUDIO_QUALITY_LOW": 1}.get(f.get("audioQuality", ""), 0)
        return (q, f.get("audioChannels", 2), f.get("bitrate", 0))
    best = max(audio, key=rank)
    return best.get("url"), best.get("contentLength"), best.get("itag"), best.get("mimeType")


def main():
    video = sys.argv[1] if len(sys.argv) > 1 else "YtkgtlfKaxM"
    vd, cookies = warm()
    print("visitorData:", (vd or "")[:40], "cookies:", list(cookies.keys()))
    url, length, itag, mime = resolve(video, vd, cookies)
    print("itag:", itag, "mime:", mime, "len:", length)
    if not url:
        return
    total = 0
    pos = 0
    CH = 256 * 1024
    while True:
        end = min(pos + CH - 1, int(length) - 1)
        h = {"Range": f"bytes={pos}-{end}", "Accept-Encoding": "identity",
             "User-Agent": UA, "Referer": "https://www.youtube.com/"}
        st, hdrs, body = req(url, h)
        if st != 206:
            print("STOP at", pos, "status", st)
            break
        total += len(body)
        pos += len(body)
        if pos >= int(length):
            break
    print("DOWNLOADED bytes:", total, "/ expected", length, "-> ", "TRON FILE" if total == int(length) else "THIEU")
    st, _, head = req(url, {"Range": "bytes=0-63", "User-Agent": UA, "Referer": "https://www.youtube.com/"})
    print("first bytes:", head[:16].hex())


main();
