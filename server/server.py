"""Private LAN camera receiver and viewer. Run: python server.py"""
import argparse, base64, hmac, io, json, os, re, secrets, threading, time
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit
from PIL import Image, ImageChops, ImageStat, UnidentifiedImageError
ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"
CAMERAS = {"camera1": "Entrance", "camera2": "Counter"}
MAX_FRAME = 1024 * 1024
lock = threading.RLock()
states = {k: {"jpeg": None, "last": 0, "gray": None, "score": 0, "last_event": 0} for k in CAMERAS}
CONFIG = {}
Image.MAX_IMAGE_PIXELS = 4_000_000

def config():
    DATA.mkdir(exist_ok=True)
    path = DATA / "config.json"
    if not path.exists():
        obj = {"viewer_user":"admin","viewer_password":secrets.token_urlsafe(16),
               "camera_tokens":{k:secrets.token_urlsafe(24) for k in CAMERAS},
               "motion_threshold":12,"snapshot_cooldown":10,"retention_days":7,
               "max_snapshots":500}
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        with os.fdopen(fd, "w") as f: json.dump(obj, f, indent=2)
    return json.loads(path.read_text())

def clean():
    snapshots = DATA / "snapshots"
    snapshots.mkdir(exist_ok=True)
    files = sorted(snapshots.glob("*.jpg"), key=lambda p:p.stat().st_mtime, reverse=True)
    cutoff = time.time() - 86400 * CONFIG["retention_days"]
    for i,p in enumerate(files):
        if i >= CONFIG["max_snapshots"] or p.stat().st_mtime < cutoff:
            p.unlink(missing_ok=True)

def accept_frame(cam, raw):
    with Image.open(io.BytesIO(raw)) as im:
        if im.format != "JPEG" or im.width * im.height > 4_000_000:
            raise ValueError("Invalid JPEG")
        im.load()
        gray = im.convert("L").resize((64,48))
    now = time.time()
    with lock:
        s = states[cam]
        if s["gray"] is not None and now-s["last"]<10:
            score = ImageStat.Stat(ImageChops.difference(s["gray"], gray)).mean[0]
        else: score = 0
        s.update(jpeg=raw, last=now, gray=gray, score=round(score,1))
        if score >= CONFIG["motion_threshold"] and now-s["last_event"] >= CONFIG["snapshot_cooldown"]:
            folder = DATA / "snapshots"
            folder.mkdir(exist_ok=True)
            (folder / (cam+"_"+str(int(now*1000))+".jpg")).write_bytes(raw)
            s["last_event"] = now
            clean()

class Handler(BaseHTTPRequestHandler):
    def setup(self):
        super().setup()
        self.connection.settimeout(10)
    def log_message(self, fmt, *args):
        pass
    def send(self, code, body=b"", kind="text/plain; charset=utf-8"):
        self.send_response(code)
        self.send_header("Content-Type",kind)
        self.send_header("Content-Length",str(len(body)))
        self.send_header("Cache-Control","no-store")
        self.send_header("X-Content-Type-Options","nosniff")
        self.send_header("X-Frame-Options","DENY")
        self.end_headers()
        self.wfile.write(body)
    def json(self, obj):
        self.send(200,json.dumps(obj).encode(),"application/json")
    def viewer(self):
        expected = "Basic "+base64.b64encode((CONFIG["viewer_user"]+":"+CONFIG["viewer_password"]).encode()).decode()
        if hmac.compare_digest(self.headers.get("Authorization","").encode(),expected.encode()):
            return True
        self.send_response(401)
        self.send_header("WWW-Authenticate",'Basic realm="Saketh CCTV"')
        self.send_header("Content-Length","0")
        self.end_headers()
        return False
    def do_POST(self):
        path = urlsplit(self.path).path
        m = re.fullmatch(r"/api/camera/(camera[12])/frame",path)
        if not m: return self.send(404)
        cam=m.group(1)
        expected=CONFIG["camera_tokens"][cam]
        if not hmac.compare_digest(self.headers.get("X-Camera-Token","").encode(),expected.encode()):
            return self.send(401,b"Invalid camera token")
        try: n=int(self.headers.get("Content-Length","0"))
        except ValueError: return self.send(400)
        if not 0<n<=MAX_FRAME: return self.send(413)
        try:
            raw=self.rfile.read(n)
            if len(raw)!=n: raise ValueError("Incomplete frame")
            accept_frame(cam, raw)
        except (ValueError, OSError, UnidentifiedImageError, Image.DecompressionBombError):
            return self.send(400,b"Invalid JPEG")
        self.send(204)
    def do_GET(self):
        if not self.viewer(): return
        path=urlsplit(self.path).path
        if path=="/":
            return self.send(200,(ROOT/"dashboard.html").read_bytes(),"text/html; charset=utf-8")
        if path=="/api/status":
            now=time.time()
            with lock:
                return self.json([{"id":k,"name":v,"online":now-s["last"]<8,
                    "last":s["last"],"motion":s["score"],"last_event":s["last_event"]}
                    for k,v in CAMERAS.items() for s in [states[k]]])
        if path=="/api/events":
            with lock:
                clean()
                files=sorted((DATA/"snapshots").glob("*.jpg"),key=lambda p:p.stat().st_mtime,reverse=True)[:100]
                return self.json([{"file":p.name,"camera":CAMERAS[p.name.split("_")[0]],
                                   "time":p.stat().st_mtime} for p in files])
        m=re.fullmatch(r"/api/camera/(camera[12])/latest",path)
        if m:
            with lock: s=states[m.group(1)]; raw=s["jpeg"] if time.time()-s["last"]<8 else None
            return self.send(200,raw,"image/jpeg") if raw else self.send(404)
        m=re.fullmatch(r"/snapshot/(camera[12]_\d+\.jpg)",path)
        if m:
            with lock:
                p=DATA/"snapshots"/m.group(1)
                if p.is_file(): return self.send(200,p.read_bytes(),"image/jpeg")
            return self.send(404)
        self.send(404)

def main():
    global CONFIG
    parser=argparse.ArgumentParser()
    parser.add_argument("--host",default="0.0.0.0")
    parser.add_argument("--port",type=int,default=8080)
    args=parser.parse_args()
    CONFIG=config()
    with lock: clean()
    server=ThreadingHTTPServer((args.host,args.port),Handler)
    print(f"Dashboard: http://localhost:{args.port}\nLAN: http://<your computer IP>:{args.port}")
    print("Viewer username:",CONFIG["viewer_user"],"\nViewer password:",CONFIG["viewer_password"])
    print("Camera tokens:",json.dumps(CONFIG["camera_tokens"],indent=2))
    print("Private network only; do not expose this HTTP server to the internet.")
    try: server.serve_forever()
    except KeyboardInterrupt: pass
    finally: server.server_close()
if __name__=="__main__": main()
