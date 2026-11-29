"""Chung minh co me giai n/s cua limusic (chay player.js that trong Chrome cua emulator).

Trang harness tu tinh sig + n transform roi POST ket qua ve may chu.
"""
import json, re, sys, time, threading, urllib.request, urllib.error, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
PORT = 8777
REGISTRIES = [
    "https://raw.githubusercontent.com/ZemerTeam/zemer-cipher/master/library/src/main/assets/player_configs.json",
    "https://raw.githubusercontent.com/MetrolistGroup/faraday/master/registry/player_configs.json",
]
STATE = {"cipher": None, "result": None, "player_js": "", "done": threading.Event()}


def req(url, headers=None, method="GET", data=None, timeout=25):
    r = urllib.request.Request(url, data=data, method=method)
    for k, v in (headers or {}).items():
        r.add_header(k, v)
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            return resp.status, dict(resp.headers), resp.read()
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers or {}), e.read()
    except Exception as e:
        return 0, {}, str(e).encode()


def player_js():
    st, _, b = req("https://www.youtube.com/iframe_api", {"User-Agent": UA})
    txt = b.decode("utf-8", "replace").replace(chr(92) + "/", "/")
    m = re.search(r"player/([0-9A-Za-z_-]{8,})/", txt)
    if not m:
        return None, None, None
    h = m.group(1)
    url = f"https://www.youtube.com/s/player/{h}/player_ias.vflset/en_GB/base.js"
    st, _, js = req(url, {"User-Agent": UA})
    js = js.decode("utf-8", "replace")
    sts = None
    mm = re.search(r'(?:signatureTimestamp|sts)"?[ ]*[:=][ ]*([0-9]{4,})', js)
    if mm:
        sts = int(mm.group(1))
    return h, sts, js


def configs():
    out = {}
    for u in REGISTRIES:
        st, _, b = req(u, {"User-Agent": UA})
        if st != 200:
            continue
        try:
            d = json.loads(b.decode("utf-8", "replace"))
        except Exception:
            continue
        for h, e in (d.get("players") or {}).items():
            out[h] = e
            for a in e.get("aliases", []):
                out[a] = e
    return out


def build_injection(js, cfg):
    exports = ";"
    if cfg:
        sig_call = cfg["sig"].replace("INPUT", "s")
        exports += ("try{window._cipherSigFunc=function(s){try{return " + sig_call +
                    ";}catch(e){return null;}};}catch(e){}")
        exports += ("try{window._nTransformFunc=function(n){try{"
                    "var u=new g." + cfg["nClass"] + "('https://x.googlevideo.com/videoplayback?n='+n,true);"
                    "var t=u.get('n');return(t&&t!==n)?t:n;"
                    "}catch(e){return n;}};}catch(e){}")
    TAIL = "})(_yt_player);"
    i = js.rfind(TAIL)
    if i >= 0:
        return js[:i] + exports + TAIL + js[i + len(TAIL):]
    return js + "\n" + exports


def player_cipher(video, sts):
    body = {"context": {"client": {"clientName": "WEB_REMIX", "clientVersion": "1.20260213.01.00",
                                    "gl": "US", "hl": "en", "userAgent": UA},
                         "user": {"lockedSafetyMode": False},
                         "thirdParty": {"embedUrl": f"https://www.youtube.com/watch?v={video}"}},
            "videoId": video, "contentCheckOk": True, "racyCheckOk": True}
    if sts:
        body["playbackContext"] = {"contentPlaybackContext": {"signatureTimestamp": sts}}
    st, _, b = req("https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
                   {"Content-Type": "application/json", "User-Agent": UA,
                    "x-youtube-client-name": "67", "x-youtube-client-version": "1.20260213.01.00",
                    "x-origin": "https://music.youtube.com", "referer": "https://music.youtube.com/",
                    "origin": "https://music.youtube.com",
                    "X-Youtube-Bootstrap-Logged-In": "false", "X-Goog-AuthUser": "0"},
                   method="POST", data=json.dumps(body).encode())
    d = json.loads(b.decode("utf-8", "replace"))
    ps = d.get("playabilityStatus") or {}
    print("player status:", ps.get("status"), ps.get("reason"), flush=True)
    fmts = ((d.get("streamingData") or {}).get("adaptiveFormats") or [])
    audio = [f for f in fmts if str(f.get("mimeType", "")).startswith("audio/")]
    if not audio:
        return None, None
    def rank(f):
        q = {"AUDIO_QUALITY_HIGH": 3, "AUDIO_QUALITY_MEDIUM": 2, "AUDIO_QUALITY_LOW": 1}.get(f.get("audioQuality", ""), 0)
        return (q, f.get("audioChannels", 2), f.get("bitrate", 0))
    best = max(audio, key=rank)
    return best.get("signatureCipher"), best.get("contentLength")


PREAMBLE = """<!doctype html><html><head><meta charset=utf-8></head><body>
<script>
window.__jserr=null;window._yt_player=window._yt_player||{};
window.addEventListener('error',function(e){window.__jserr=String((e&&e.message)||e);});
window.onunhandledrejection=function(e){window.__jserr=String((e.reason&&e.reason.message)||e.reason);};
window.__harness=1;
</script>
<pre id="out" style="font:11px monospace;white-space:pre-wrap;padding:8px;color:#111"></pre>
"""

POSTSCRIPT = """
<script>
(function(){
 function show(o){ try{ var p=document.getElementById('out'); if(p){ p.textContent=JSON.stringify(o); } }catch(e){} }
 function done(o){ show(o); try{ var x=new XMLHttpRequest(); x.open('POST','/result',true);
   x.setRequestHeader('Content-Type','application/json'); x.send(JSON.stringify(o)); }catch(e){} }
 function report(){
   var out={err:(window.__jserr===undefined?null:String(window.__jserr)), sig:null, url:null, note:null,
            hasSig:(typeof window._cipherSigFunc), hasN:(typeof window._nTransformFunc),
            playerJs:(typeof window._yt_player), href:String(location.href)};
   try{
     if(typeof window._cipherSigFunc!=='function'){ out.note='no _cipherSigFunc'; }
     else if(typeof window._nTransformFunc!=='function'){ out.note='no _nTransformFunc'; }
     else{
       fetch('/cipher').then(function(r){return r.text();}).then(function(t){
         try{
           var p=new URLSearchParams(t); var s=p.get('s'), sp=p.get('sp')||'sig', base=p.get('url');
           var sig=String(window._cipherSigFunc(s));
           var url=base+(base.indexOf('?')>=0?'&':'?')+sp+'='+encodeURIComponent(sig);
           var m=url.match(/[?&]n=([^&]*)/);
           if(m){ var dec=decodeURIComponent(m[1]); var t2=String(window._nTransformFunc(dec));
                  url=url.replace(m[0], m[0].split('=')[0]+'='+encodeURIComponent(t2)); }
           out.sig=sig; out.url=url; out.note='ok';
         }catch(e){ out.note='inner:'+String(e); }
         done(out);
       }).catch(function(e){ out.note='fetch:'+String(e); done(out); });
     }
   }catch(e){ out.note='outer:'+String(e); }
   done(out);
 }
 setTimeout(report, 300);
 setTimeout(report, 4000);
 setTimeout(report, 10000);
})();
</script></body></html>
"""


class H(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def do_GET(self):
        if self.path.startswith("/harness.html"):
            body = PREAMBLE + "<script>" + STATE["player_js"] + "</script>" + POSTSCRIPT
            data = body.encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
            print("served harness, bytes:", len(data), flush=True)
        elif self.path.startswith("/cipher"):
            data = (STATE["cipher"] or "").encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
        else:
            self.send_response(404)
            self.end_headers()

    def do_POST(self):
        n = int(self.headers.get("Content-Length", 0))
        body = self.rfile.read(n).decode("utf-8", "replace")
        print("POST /result body:", body[:500], flush=True)
        try:
            STATE["result"] = json.loads(body)
        except Exception:
            STATE["result"] = {"raw": body[:500]}
        STATE["done"].set()
        self.send_response(200)
        self.send_header("Content-Length", "2")
        self.end_headers()
        self.wfile.write(b"ok")


def main():
    video = sys.argv[1] if len(sys.argv) > 1 else "YtkgtlfKaxM"
    h, sts, js = player_js()
    cfgs = configs()
    cfg = cfgs.get(h)
    print("player hash:", h, "sts:", sts, "config:", cfg, flush=True)
    if not cfg:
        print("KHONG CO CONFIG -> het", flush=True)
        return
    cipher, length = player_cipher(video, sts)
    print("cipher:", (cipher or "")[:100], "len:", length, flush=True)
    if not cipher:
        return
    STATE["cipher"] = cipher
    STATE["player_js"] = build_injection(js, cfg)
    srv = ThreadingHTTPServer(("0.0.0.0", PORT), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    print("SERVER READY http://10.0.2.2:%d/harness.html" % PORT, flush=True)
    STATE["done"].wait(240)
    time.sleep(1)
    srv.shutdown()
    res = STATE["result"] or {}
    print("RESULT:", json.dumps(res, ensure_ascii=False)[:900], flush=True)
    url = res.get("url")
    if not url:
        print("=> KHONG co URL", flush=True)
        return
    q = dict(urllib.parse.parse_qsl(urllib.parse.urlparse(url).query))
    print("has n:", "n" in q, "| has sig:", "sig" in q, "| n len:", len(q.get("n", "")), flush=True)
    try:
        length = int(length)
    except Exception:
        length = 0
    if length:
        start = max(0, length - 256)
        h2 = {"Range": f"bytes={start}-{length-1}", "Accept-Encoding": "identity",
              "User-Agent": UA, "Referer": "https://www.youtube.com/"}
        st, hdrs, body = req(url, h2)
        print("TAIL PROBE:", st, hdrs.get("Content-Range", ""), "bytes:", len(body), flush=True)
        print("=> " + ("PHAT TRON FILE" if st in (200, 206) else ("VAN BI CAP" if st == 403 else "khac")), flush=True)
        h3 = {"Range": "bytes=0-65535", "Accept-Encoding": "identity",
              "User-Agent": UA, "Referer": "https://www.youtube.com/"}
        st3, _, b3 = req(url, h3)
        print("HEAD-CHUNK:", st3, "bytes:", len(b3), flush=True)


main();
