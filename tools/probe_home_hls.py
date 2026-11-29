#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Probe 2 tính năng mới: HLS manifest (chữa stream bị cắt ~1MiB) và FEmusic_home (gợi ý cá nhân hoá).

Chạy: python -X utf8 probe_home_hls.py [videoId]
"""
import json, re, sys, http.cookiejar, urllib.request, urllib.error

UA_ANDROID = "com.google.android.youtube/20.10.38 (Linux; U; Android 14; en_US) gzip"
UA_IOS = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X;)"
UA_SAFARI = ("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 "
             "(KHTML, like Gecko) Version/18.0 Safari/605.1.15")
UA_CHROME = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
             "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")

CJ = http.cookiejar.CookieJar()
OPENER = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(CJ))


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


def warm():
    """Mở youtube.com + trang embed để lấy VISITOR_INFO1_LIVE + visitorData."""
    req("https://www.youtube.com/", {"User-Agent": UA_CHROME})
    st, _, body = req("https://www.youtube.com/embed/dQw4w9WgXcQ", {"User-Agent": UA_CHROME})
    m = re.search(r'"visitorData":"([^"]+)"', body.decode("utf-8", "replace"))
    return (m.group(1) if m else None), {c.name: c.value for c in CJ}


def player_client(video_id, key, name, version, cid, ua, extra, vd, cookies):
    ctx = {"clientName": name, "clientVersion": version, "gl": "VN", "hl": "vi", "userAgent": ua}
    ctx.update(extra)
    if vd:
        ctx["visitorData"] = vd
    body = {"context": {"client": ctx}, "videoId": video_id,
            "contentCheckOk": True, "racyCheckOk": True}
    cookie = "; ".join(f"{k}={v}" for k, v in cookies.items())
    headers = {
        "Content-Type": "application/json", "User-Agent": ua,
        "x-youtube-client-name": cid, "x-youtube-client-version": version,
        "x-origin": "https://www.youtube.com", "referer": "https://www.youtube.com/",
        "origin": "https://www.youtube.com",
        "X-Youtube-Bootstrap-Logged-In": "false", "X-Goog-AuthUser": "0",
        "X-Goog-Visitor-Id": vd or "", "Cookie": cookie,
        "Accept-Language": "vi-VN,vi;q=0.9,en;q=0.8",
    }
    st, _, resp = req("https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                      headers, method="POST", data=json.dumps(body).encode())
    if st != 200:
        return {"client": key, "http": st}
    d = json.loads(resp.decode("utf-8", "replace"))
    ps = (d.get("playabilityStatus") or {}).get("status")
    sd = d.get("streamingData") or {}
    fmts = (sd.get("adaptiveFormats") or []) + (sd.get("formats") or [])
    direct = [f for f in fmts if f.get("url")]
    cipher = [f for f in fmts if f.get("signatureCipher")]
    hls = sd.get("hlsManifestUrl")
    return {
        "client": key, "status": ps, "hls": bool(hls),
        "hls_url_head": (hls or "")[:110],
        "direct_formats": len(direct), "cipher_formats": len(cipher),
        "itag_sample": [f.get("itag") for f in (direct or cipher)][:4],
        "expires": sd.get("expiresInSeconds"),
    }


def browse_home(vd, cookies):
    """FEmusic_home trên music.youtube.com bằng client WEB_REMIX (ẩn danh — chỉ kiểm tra shape)."""
    ctx = {"clientName": "WEB_REMIX", "clientVersion": "1.20240709.01.00",
           "gl": "VN", "hl": "vi"}
    body = {"context": {"client": ctx}, "browseId": "FEmusic_home"}
    cookie = "; ".join(f"{k}={v}" for k, v in cookies.items())
    headers = {
        "Content-Type": "application/json", "User-Agent": UA_CHROME,
        "x-youtube-client-name": "67", "x-youtube-client-version": "1.20240709.01.00",
        "x-origin": "https://music.youtube.com", "referer": "https://music.youtube.com/",
        "origin": "https://music.youtube.com",
        "X-Youtube-Bootstrap-Logged-In": "false", "X-Goog-AuthUser": "0",
        "X-Goog-Visitor-Id": vd or "", "Cookie": cookie,
        "Accept-Language": "vi-VN,vi;q=0.9,en;q=0.8",
    }
    st, _, resp = req("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
                      headers, method="POST", data=json.dumps(body).encode())
    if st != 200:
        return {"http": st, "len": 0, "shelves": 0, "video_rows": 0}
    d = json.loads(resp.decode("utf-8", "replace"))
    txt = resp.decode("utf-8", "replace")
    shelves = txt.count('"musicShelfRenderer"')
    rows = txt.count('"musicResponsiveListItemRenderer"')
    video_ids = set(re.findall(r'"videoId": "([A-Za-z0-9_-]{11})"', txt))
    titles = re.findall(r'"title": "([^"]{4,60})"', txt)[:6]
    return {"http": st, "len": len(txt), "shelves": shelves, "video_rows": rows,
            "distinct_video_ids": len(video_ids), "sample_titles": titles}


def main():
    video = sys.argv[1] if len(sys.argv) > 1 else "dQw4w9WgXcQ"
    vd, cookies = warm()
    print("visitorData:", (vd or "NONE")[:40])
    print()
    print("== A. HLS manifest trong /player ==")
    for spec in [
        ("VISIONOS", "VISIONOS", "0.1", "101", UA_SAFARI,
         {"osName": "visionOS", "osVersion": "1.3.21O771", "deviceMake": "Apple",
          "deviceModel": "RealityDevice14,1", "friendlyName": "visionOS"}),
        ("ANDROID", "ANDROID", "20.10.38", "3", UA_ANDROID,
         {"osName": "Android", "osVersion": "14", "androidSdkVersion": "34"}),
        ("IOS", "IOS", "20.10.4", "5", UA_IOS,
         {"osName": "iOS", "osVersion": "18.2.22C152", "deviceMake": "Apple",
          "deviceModel": "iPhone16,2"}),
    ]:
        r = player_client(video, *spec, vd=vd, cookies=cookies)
        print(json.dumps(r, ensure_ascii=False))
    print()
    print("== B. FEmusic_home (ẩn danh — kiểm tra shape) ==")
    print(json.dumps(browse_home(vd, cookies), ensure_ascii=False, indent=1))


main()
