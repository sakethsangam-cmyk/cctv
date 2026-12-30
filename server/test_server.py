"""Run with python -m unittest -v test_server.py."""
import base64, io, json, threading, tempfile, unittest
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from http.server import ThreadingHTTPServer
from PIL import Image
import server

def jpeg(v):
    b=io.BytesIO();Image.new("RGB",(640,480),(v,v,v)).save(b,"JPEG");return b.getvalue()

class Integration(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.original=server.DATA
        server.DATA=Path(self.tmp.name)
        server.CONFIG=server.config()
        for s in server.states.values():s.update(jpeg=None,last=0,gray=None,score=0,last_event=0)
        self.http=ThreadingHTTPServer(("127.0.0.1",0),server.Handler)
        self.thread=threading.Thread(target=self.http.serve_forever,daemon=True);self.thread.start()
        self.base=f"http://127.0.0.1:{self.http.server_port}"
        self.auth="Basic "+base64.b64encode(("admin:"+server.CONFIG["viewer_password"]).encode()).decode()
    def tearDown(self):
        self.http.shutdown();self.http.server_close();self.thread.join();server.DATA=self.original;self.tmp.cleanup()
    def req(self,path,data=None,token=None,viewer=True):
        headers={}
        if viewer:headers["Authorization"]=self.auth
        if token is not None: headers["X-Camera-Token"]=token
        try:
            with urlopen(Request(self.base+path,data=data,headers=headers),timeout=3) as r:return r.status,r.read()
        except HTTPError as e:return e.code,e.read()
    def push(self,cam,data,token=None):
        return self.req("/api/camera/"+cam+"/frame",data,token if token is not None else server.CONFIG["camera_tokens"][cam],False)
    def test_flow(self):
        self.assertEqual(self.req("/",viewer=False)[0],401)
        self.assertIn(b"Saketh CCTV",self.req("/")[1])
        self.assertEqual(self.push("camera1",jpeg(0),"wrong")[0],401)
        self.assertEqual(self.push("camera1",b"bad jpeg")[0],400)
        self.assertEqual(self.push("camera1",jpeg(0))[0],204)
        self.assertEqual(self.push("camera2",jpeg(80))[0],204)
        self.assertEqual(self.push("camera1",jpeg(255))[0],204)
        status=json.loads(self.req("/api/status")[1])
        self.assertTrue(all(c["online"] for c in status))
        self.assertEqual(self.req("/api/camera/camera1/latest")[1],jpeg(255))
        self.assertEqual(self.req("/api/camera/camera2/latest")[1],jpeg(80))
        events=json.loads(self.req("/api/events")[1])
        self.assertEqual(len(events),1)
        self.assertEqual(self.req("/snapshot/"+events[0]["file"])[1],jpeg(255))
        self.assertEqual(self.req("/snapshot/"+events[0]["file"],viewer=False)[0],401)
        self.assertEqual(self.req("/snapshot/../../config.json")[0],404)
        server.states["camera1"]["last"]=0
        self.assertEqual(self.req("/api/camera/camera1/latest")[0],404)
        self.assertFalse(json.loads(self.req("/api/status")[1])[0]["online"])

if __name__=="__main__": unittest.main()
