"""Probe v3: ma tran client x (visitorData that + cookie that + sts) -> tim client phuc vu TRON file.

Voi san, dung cookie jar thu the VISITOR_INFO1_LIVE lam visitorData
va gui ca Cookie header kèm X-Goog-Visitor-Id.
"""
import json, re, urllib.request, urllib.error, urllib.parse, http.cookiejar, sys

UA_FIREFOX = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
UA_SAFARI = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"
UA_COBALT = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/25.lts.30.1034943-gold (unlike Gecko), Unknown_TV_Unknown_0/Unknown (Unknown, Unknown)"
UA_VR = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
UA_ANDROID = "com.google.android.youtube/20.10.38 (Linux; U; Android 14; en_US) gzip"
UA_IOS = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X;)"
UA_IOS_MUSIC = "com.google.ios.youtubemusic/7.01.05 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X;)"

CJ = http.cookiejar.CookieJar()
OPENER = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(CJ))

# key, clientName, version, clientId, ua, extra ctx, needs_sts, embedded
CLIENTS = [
    ("ANDROID", "ANDROID", "20.10.38", "3", UA_ANDROID,
     {"osName": "Android", "osVersion": "14", "androidSdkVersion": "34"}, False, False),
    ("IOS", "IOS", "20.10.4", "5", UA_IOS,
     {"osName": "iOS", "osVersion": "18.2.22C152", "deviceMake": "Apple", "deviceModel": "iPhone16,2"}, False, False),
    ("ANDROID_VR", "ANDROID_VR", "1.65.10", "28", UA_VR,
     {"osName": "Android", "osVersion": "12L", "deviceMake": "Oculus", "deviceModel": "Quest 3",
      "androidSdkVersion": "32", "buildId": "SQ3A.220605.009.A1",
      "packageName": "com.google.android.apps.youtube.vr.oculus"}, False, False),
    ("ANDROID_TESTSUITE", "ANDROID_TESTSUITE", "1.9", "30", UA_ANDROID,
     {"osName": "Android", "osVersion": "14", "androidSdkVersion": "34"}, False, False),
    ("ANDROID_MUSIC", "ANDROID_MUSIC", "7.27.52", "21", UA_ANDROID,
     {"osName": "Android", "osVersion": "14", "androidSdkVersion": "34"}, False, False),
    ("IOS_MUSIC", "IOS_MUSIC", "7.01.05", "26", UA_IOS_MUSIC,
     {"osName": "iOS", "osVersion": "18.2.22C152", "deviceMake": "Apple", "deviceModel": "iPhone16,2"}, False, False),
    ("VISIONOS", "VISIONOS", "0.1", "101", UA_SAFARI,
     {"osName": "visionOS", "osVersion": "1.3.21O771", "deviceMake": "Apple",
      "deviceModel": "RealityDevice14,1", "friendlyName": "visionOS"}, False, False),
    ("TVHTML5", "TVHTML5", "7.20260707.07.00", "7", UA_COBALT, {}, True, False),
    ("TVHTML5_SIMPLY", "TVHTML5_SIMPLY", "1.0", "75", UA_COBALT, {}, True, False),
    ("WEB", "WEB", "2.20261101.01.00", "1", UA_FIREFOX, {}, False, False),
    ("MWEB", "MWEB", "2.20241010.01.00", "2",
     "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.2 Mobile/15E148 Safari/604.1",
     {}, False, False),
    ("WEB_EMBEDDED", "WEB_EMBEDDED_PLAYER", "1.20241009.01.00", "56", UA_FIREFOX, {}, False, True),
    ("TV_EMBEDDED", "TVHTML5_SIMPLY_EMBEDDED_PLAYER", "2.0", "85", UA_COBALT, {}, True, True),
]


def req(url, headers=None, method="GET", data=None, timeout=25):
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


def get_sts():
    st, _, b = req("https://www.youtube.com/iframe_api", {"User-Agent": UA_FIREFOX})
    txt = b.decode("utf-8", "replace").replace(chr(92) + "/", "/")
    m = re.search(r"player/([0-9A-Za-z_-]{8,})/", txt)
    if not m:
        return None
    h = m.group(1)
    st, _, js = req(f"https://www.youtube.com/s/player/{h}/player_ias.vflset/en_GB/base.js",
                    {"User-Agent": UA_FIREFOX})
    js = js.decode("utf-8", "replace")
    mm = re.search(r'(?:signatureTimestamp|sts)"?[ ]*[:=][ ]*([0-9]{4,})', js)
    return int(mm.group(1)) if mm else None


def warm_cookies():
    """Mo youtube.com de lay VISITOR_INFO1_LIVE (visitorData) + YSC."""
    req("https://www.youtube.com/", {"User-Agent": UA_FIREFOX})
    st, _, b = req("https://www.youtube.com/embed/dQw4w9WgXcQ", {"User-Agent": UA_FIREFOX})
    txt = b.decode("utf-8", "replace")
    m = re.search(r'"visitorData":"([^"]+)"', txt)
    vd = m.group(1) if m else None
    cookies = {c.name: c.value for c in CJ}
    if not vd and "VISITOR_INFO1_LIVE" in cookies:
        vd = cookies["VISITOR_INFO1_LIVE"]
    return vd, cookies


def call(spec, video, sts, vd, cookie_header):
    key, name, version, cid, ua, extra, needs_sts, embedded = spec
    ctx = {"clientName": name, "clientVersion": version, "gl": "US", "hl": "en", "userAgent": ua}
    ctx.update(extra)
    if vd:
        ctx["visitorData"] = vd
    if embedded:
        ctx["clientScreen"] = "EMBED"
    body = {"context": {"client": ctx, "user": {"lockedSafetyMode": False}},
            "videoId": video, "contentCheckOk": True, "racyCheckOk": True}
    if embedded:
        body["context"]["thirdParty"] = {"embedUrl": f"https://www.youtube.com/watch?v={video}"}
    if needs_sts and sts:
        body["playbackContext"] = {"contentPlaybackContext": {"signatureTimestamp": sts}}
    host = "music.youtube.com" if name.endswith("MUSIC") else "www.youtube.com"
    headers = {"Content-Type": "application/json", "User-Agent": ua,
               "x-youtube-client-name": cid, "x-youtube-client-version": version,
               "x-origin": f"https://{host}", "referer": f"https://{host}/",
               "origin": f"https://{host}",
               "X-Youtube-Bootstrap-Logged-In": "false", "X-Goog-AuthUser": "0",
               "Accept-Language": "en-US,en;q=0.9"}
    if vd:
        headers["X-Goog-Visitor-Id"] = vd
    if cookie_header:
        headers["Cookie"] = cookie_header
    st, _, resp = req(f"https://{host}/youtubei/v1/player?prettyPrint=false", headers,
                       method="POST", data=json.dumps(body).encode())
    if st != 200:
        return {"key": key, "http": st}
    try:
        d = json.loads(resp.decode("utf-8", "replace"))
    except Exception:
        return {"key": key, "http": st, "err": "bad json"}
    ps = d.get("playabilityStatus") or {}
    sd = d.get("streamingData") or {}
    formats = (sd.get("adaptiveFormats") or []) + (sd.get("formats") or [])
    audio = [f for f in formats if str(f.get("mimeType", "")).startswith("audio/") and (f.get("url") or f.get("signatureCipher"))]
    out = {"key": key, "status": ps.get("status"), "reason": ps.get("reason")}
    if not audio:
        out["audio"] = 0
        return out
    def rank(f):
        q = {"AUDIO_QUALITY_HIGH": 3, "AUDIO_QUALITY_MEDIUM": 2, "AUDIO_QUALITY_LOW": 1}.get(f.get("audioQuality", ""), 0)
        return (q, f.get("audioChannels", 2), f.get("bitrate", 0))
    best = max(audio, key=rank)
    url = best.get("url")
    cipher = best.get("signatureCipher")
    pr = {}
    if not url and cipher:
        q = urllib.parse.parse_qs(cipher)
        url = q.get("url", [None])[0]
        pr = {k: v[0] for k, v in q.items() if k != "url"}
    out.update({"itag": best.get("itag"), "len": best.get("contentLength"),
                "cipher": bool(cipher), "url": url, "pr": pr})
    return out


def validate(url, length):
    if not url or not length:
        return {"tail": "?", "head": "?"}
    try:
        length = int(length)
    except Exception:
        return {"tail": "?", "head": "?"}
    start = max(0, length - 256)
    h = {"Range": f"bytes={start}-{length-1}", "Accept-Encoding": "identity",
         "User-Agent": UA_FIREFOX, "Referer": "https://www.youtube.com/"}
    st, hdrs, _ = req(url, h)
    st2, _, _ = req(url, {"User-Agent": UA_FIREFOX, "Referer": "https://www.youtube.com/"}, method="HEAD")
    return {"tail": st, "head": st2}


def main():
    video = sys.argv[1] if len(sys.argv) > 1 else "YtkgtlfKaxM"
    sts = get_sts()
    vd, cookies = warm_cookies()
    cookie_header = "; ".join(f"{k}={v}" for k, v in cookies.items())
    print("sts:", sts, "| visitorData:", (vd or "")[:50], "| cookies:", list(cookies.keys()), flush=True)
    rows = []
    for spec in CLIENTS:
        r = call(spec, video, sts, vd, cookie_header)
        if r.get("url"):
            r.update(validate(r["url"], r.get("len")))
            qs = dict(urllib.parse.parse_qsl(urllib.parse.urlparse(r["url"]).query))
            pr = r.get("pr") or {}
            r["has_n"] = "n" in qs or "n" in pr
            r["has_s"] = "s" in pr
            r["has_pot"] = "pot" in qs or "pot" in pr
        rows.append(r)
        print(json.dumps({k: v for k, v in r.items() if k not in ("url", "pr")}, ensure_ascii=False), flush=True)
    print("\n=== TOM TAT ===", flush=True)
    for r in rows:
        if r.get("url"):
            v = "TRON FILE" if r.get("tail") in (200, 206) else ("BI CAP" if r.get("tail") == 403 else "khac")
            print(f'{r["key"]:20} {str(r.get("status")):14} tail={r.get("tail")} head={r.get("head")} '
                  f'cipher={r.get("cipher")} n={r.get("has_n")} pot={r.get("has_pot")} -> {v}', flush=True)
    json.dump(rows, open("client_probe3.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)


main();
