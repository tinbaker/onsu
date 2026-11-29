#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
yt_probe.py - Cong cu kham pha YouTube (InnerTube) de hoc cach lay nhac.

Dung duoc chay truc tiep tren may (chi can Python 3.8+, khong can cai gi them):
    python yt_probe.py selftest
    python yt_probe.py search "son tung mtp"
    python yt_probe.py resolve dQw4w9WgXcQ
    python yt_probe.py download YtkgtlfKaxM out.opus

Ghi chu: day la cong cu HOC, khong phai la thu vien san xu dung duoc.
Muon dua vao app Android thi doc docs/HUONG-DAN-YOUTUBE.md.
"""

import json
import sys
import urllib.error
import urllib.request

UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")

# Client "ANDROID" (clientId 3) - da kiem chung la client duy nhat tra duoc
# URL audio truc tiep (khong can giai cipher) va vuot duoc bot-check
# tren dia chi IP Viet Nam. Client WEB_REMIX/VISIONOS bi chan "not a bot".
CLIENT_ANDROID = {
    "clientName": "ANDROID",
    "clientVersion": "20.10.38",
    "androidSdkVersion": 34,
    "osName": "Android",
    "osVersion": "14",
    "gl": "US",
    "hl": "en",
}

# Client "WEB_REMIX" (clientId 67) - dung de TIM KIEM tren music.youtube.com
# vi no tra musicCardShelfRenderer (co san title/artist/duration).
CLIENT_REMIX = {
    "clientName": "WEB_REMIX",
    "clientVersion": "1.20240709.01.00",
    "gl": "US",
    "hl": "en",
}

# Tham so "params" cua bo loc "chi bai hat" (base64 opaque - copy nguyen, khong tu sinh)
FILTER_SONG = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"


def post(host, path, body, client_id, client_version):
    url = "https://%s/youtubei/v1/%s?prettyPrint=false" % (host, path)
    headers = {
        "Content-Type": "application/json",
        "User-Agent": UA,
        "x-youtube-client-name": str(client_id),
        "x-youtube-client-version": client_version,
        "x-origin": "https://" + host,
        "referer": "https://" + host + "/",
    }
    req = urllib.request.Request(url, data=json.dumps(body).encode("utf-8"),
                                 headers=headers, method="POST")
    return json.loads(urllib.request.urlopen(req, timeout=30).read())


def make_context(client):
    return {
        "client": client,
        "request": {"internalExperimentFlags": [], "useSsl": True},
        "user": {"lockedSafetyMode": False},
    }


def _text(node):
    """Lay chuoi text tu mot node renderer (runs hoac simpleText)."""
    try:
        return node["text"]["runs"][0]["text"]
    except Exception:
        try:
            return node["text"]["simpleText"]
        except Exception:
            return ""


def search(query, limit=10):
    """Tim bai hat tren YouTube Music. Tra ve list dict {videoId, title, artist, duration}."""
    body = {"context": make_context(CLIENT_REMIX), "query": query, "params": FILTER_SONG}
    data = post("music.youtube.com", "search", body, 67, CLIENT_REMIX["clientVersion"])

    rows = []
    for tab in data["contents"]["tabbedSearchResultsRenderer"]["tabs"]:
        content = tab.get("tabRenderer", {}).get("content", {})
        sections = content.get("sectionListRenderer", {}).get("contents", [])
        for section in sections:
            for key in ("musicShelfRenderer", "musicCardShelfRenderer"):
                shelf = section.get(key)
                if not shelf:
                    continue
                for item in shelf.get("contents", []):
                    row = item.get("musicResponsiveListItemRenderer")
                    if not row:
                        continue
                    video_id = ""
                    try:
                        video_id = (row["overlay"]["musicItemThumbnailOverlayRenderer"]
                                    ["content"]["musicPlayButtonRenderer"]
                                    ["playNavigationEndpoint"]["watchEndpoint"]["videoId"])
                    except Exception:
                        pass
                    columns = row.get("flexColumns", [])
                    title = _text(columns[0]["musicResponsiveListItemFlexColumnRenderer"]) if columns else ""
                    artist = _text(columns[1]["musicResponsiveListItemFlexColumnRenderer"]) if len(columns) > 1 else ""
                    duration = ""
                    try:
                        duration = _text(row["fixedColumns"][0]["musicResponsiveListItemFixedColumnRenderer"])
                    except Exception:
                        pass
                    if video_id:
                        rows.append({"videoId": video_id, "title": title,
                                     "artist": artist, "duration": duration})
    return rows[:limit]


def resolve(video_id):
    """Lay danh sach format audio cua mot video. Tra ve (status, reason, expires, formats)."""
    body = {"context": make_context(CLIENT_ANDROID), "videoId": video_id,
            "contentCheckOk": True, "racyCheckOk": True}
    data = post("www.youtube.com", "player", body, 3, CLIENT_ANDROID["clientVersion"])
    status = data.get("playabilityStatus", {}).get("status", "?")
    reason = data.get("playabilityStatus", {}).get("reason", "")
    streaming = data.get("streamingData") or {}
    formats = []
    for fmt in streaming.get("adaptiveFormats", []):
        if not str(fmt.get("mimeType", "")).startswith("audio/"):
            continue
        formats.append({
            "itag": fmt.get("itag"),
            "mimeType": fmt.get("mimeType"),
            "quality": fmt.get("audioQuality"),
            "channels": fmt.get("audioChannels"),
            "bitrate": fmt.get("bitrate"),
            "sizeBytes": int(fmt.get("contentLength") or 0),
            "url": fmt.get("url", ""),
            "hasCipher": bool(fmt.get("signatureCipher")),
        })
    return status, reason, streaming.get("expiresInSeconds"), formats


# Xep hang dung thuoc tinh, KHONG hardcode itag (itag doi theo thoi gian).
QUALITY_ORDER = {"AUDIO_QUALITY_ULTRALOW": 0, "AUDIO_QUALITY_LOW": 1,
                 "AUDIO_QUALITY_MEDIUM": 2, "AUDIO_QUALITY_HIGH": 3}


def pick_best(formats, data_saver=False):
    """Chon format audio tot nhat theo thuoc tinh."""
    cands = [f for f in formats if f.get("url") and not f.get("hasCipher")]
    if not cands:
        return None
    if data_saver:
        cheap = [f for f in cands if (f.get("bitrate") or 0) <= 128000]
        cands = cheap or cands
    return max(cands, key=lambda f: (QUALITY_ORDER.get(f.get("quality"), 0),
                                     (f.get("channels") or 0),
                                     (f.get("bitrate") or 0)))


def download(url, out_path, chunk=65536):
    """
    Tai file audio theo tung chunk 64KB.

    QUAN TRONG (da kiem chung):
      - GET khong co Range header -> 403. Phai gui Range.
      - Range > 256KB -> 403. Nen chunk 64KB.
      - Voi mot so video, tong byte cho phep chi ~1MB (can poToken de het).
    """
    got = 0
    with open(out_path, "wb") as fh:
        pos = 0
        while True:
            end = pos + chunk - 1
            headers = {"User-Agent": UA, "referer": "https://www.youtube.com/",
                       "Range": "bytes=%d-%d" % (pos, end)}
            try:
                resp = urllib.request.urlopen(
                    urllib.request.Request(url, headers=headers), timeout=30)
                data = resp.read()
            except urllib.error.HTTPError as e:
                print("  [ dung tai byte %d: HTTP %s %s ]" % (pos, e.code, e.reason))
                break
            if not data:
                break
            fh.write(data)
            got += len(data)
            pos += len(data)
            cr = resp.headers.get("Content-Range")
            if cr and "/" in cr:
                total = int(cr.split("/")[-1])
                if pos >= total:
                    print("  [ hoan tat: %d byte ]" % got)
                    break
            else:
                print("  [ nhan duoc %d byte ]" % got)
                break
    return got


def cmd_search(args):
    query = " ".join(args)
    print("Tim kiem: %r" % query)
    for row in search(query):
        print("  %-14s %-40s %-24s %s" % (row["videoId"], row["title"][:40],
                                          row["artist"][:24], row["duration"]))


def cmd_resolve(args):
    video_id = args[0]
    status, reason, expires, formats = resolve(video_id)
    print("videoId   : %s" % video_id)
    print("status    : %s %s" % (status, ("- " + reason) if reason else ""))
    print("het han   : %s giay" % expires)
    for f in formats:
        print("  itag=%-5s %-30s %-20s br=%-8s size=%-10s %s" % (
            f["itag"], f["mimeType"], f["quality"], f["bitrate"], f["sizeBytes"],
            "URL OK" if f["url"] else ("CIPHER" if f["hasCipher"] else "KHONG CO URL")))
    best = pick_best(formats)
    if best:
        print("")
        print("Chon: itag=%s %s %s" % (best["itag"], best["mimeType"], best["quality"]))
        print("URL (chi dung ngay, het sau ~6 gio):")
        print(best["url"][:160] + " ...")


def cmd_download(args):
    video_id = args[0]
    out = args[1] if len(args) > 1 else video_id + ".opus"
    status, reason, expires, formats = resolve(video_id)
    print("status: %s %s" % (status, ("- " + reason) if reason else ""))
    best = pick_best(formats)
    if not best:
        print("Khong lay duoc URL audio truc tiep (can cipher hoac bi chan).")
        return
    print("Dung itag %s (%s, %s byte)" % (best["itag"], best["mimeType"], best["sizeBytes"]))
    got = download(best["url"], out)
    print("Da tai %d byte -> %s" % (got, out))


def cmd_selftest(args):
    print("=== 1. TIM KIEM ===")
    rows = search("son tung mtp", limit=3)
    for row in rows:
        print("  %-14s %-40s %s" % (row["videoId"], row["title"][:40], row["artist"][:24]))
    if not rows:
        print("  (khong co ket qua)")
        return
    video_id = rows[0]["videoId"]

    print("")
    print("=== 2. LAY URL AUDIO ===")
    status, reason, expires, formats = resolve(video_id)
    print("  status=%s %s | het han=%ss | %d format audio" % (
        status, ("- " + reason) if reason else "", expires, len(formats)))
    best = pick_best(formats)
    if not best:
        print("  Khong co URL truc tiep.")
        return
    print("  chon itag=%s %s %s bitrate=%s" % (best["itag"], best["mimeType"],
                                              best["quality"], best["bitrate"]))

    print("")
    print("=== 3. THU TAI VOI NHIEU KICH THUOC RANGE ===")
    url = best["url"]
    for label, rng in (("Range 0-2047", "bytes=0-2047"),
                        ("Range 0-65535", "bytes=0-65535"),
                        ("Range 0-1048575", "bytes=0-1048575")):
        headers = {"User-Agent": UA, "referer": "https://www.youtube.com/", "Range": rng}
        try:
            resp = urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=30)
            data = resp.read()
            print("  %-20s -> HTTP %s, %d byte, magic=%s" % (
                label, resp.status, len(data), data[:4].hex()))
        except urllib.error.HTTPError as e:
            print("  %-20s -> HTTP %s %s" % (label, e.code, e.reason))

    print("")
    print("=== 4. TAI TOAN FILE (chunk 64KB) ===")
    out = "yt_probe_output.opus"
    got = download(url, out)
    print("  da tai %d byte -> %s" % (got, out))
    if got < best["sizeBytes"]:
        print("  => File bi cat ngan. Ly do: thieu poToken (BotGuard).")
        print("     Video/nguon khac van tai duoc; xem docs/HUONG-DAN-YOUTUBE.md muc Gioi han.")


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return
    cmd = sys.argv[1]
    args = sys.argv[2:]
    if cmd == "search":
        cmd_search(args)
    elif cmd == "resolve":
        cmd_resolve(args)
    elif cmd == "download":
        cmd_download(args)
    elif cmd == "selftest":
        cmd_selftest(args)
    else:
        print("Khong biet lenh %r" % cmd)
        print(__doc__)


if __name__ == "__main__":
    main()
