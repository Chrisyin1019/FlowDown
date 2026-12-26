#!/usr/bin/env python3
"""Loopback-only deterministic HTTP fixture. No external traffic."""
import hashlib, http.server, pathlib, re, sys, time, urllib.parse

data = hashlib.shake_256(b'flowdown-test').digest(24 * 1024 * 1024)
base = pathlib.Path(sys.argv[2]) if len(sys.argv) > 2 else None

class Fixture(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        path = urllib.parse.urlparse(self.path).path[1:]
        if path=='clip-redirect':
            self.send_response(302)
            self.send_header('Location','/clip-untagged?edge='+str(time.monotonic_ns()))
            self.end_headers()
            return
        if path == 'move':
            self.send_response(302)
            self.send_header('Location', '/plain-named')
            self.end_headers()
            return
        block = data
        if path.startswith('clip-'):
            block = b'\x00\x00\x00\x20ftypisom' + data[12:]
            if path=='clip-shorter':block=block[:-1]
            if path=='clip-different':block=block[:262143]+bytes([block[262143]^255])+block[262144:]
        if path == 'many.m3u8':
            block = ('#EXTM3U\n' + ''.join('#EXTINF:2,\npiece-%d.ts\n' % n for n in range(24)) + '#EXT-X-ENDLIST\n').encode()
        if path.startswith('piece-'):
            n = int(path[6:-3])
            block = (bytes([0x47,n])+bytes(186))*1350
            time.sleep(.04 if n%4==0 else .005)
        status = re.fullmatch(r'player-status-(400|401|403|405|408|416|500|501|502|503|504)',path)
        if path == 'player' or status:
            if status and self.headers.get('Range'):
                self.send_error(int(status[1]))
                return
            if not status and self.headers.get('Range') != 'bytes=0-':
                self.send_error(400)
                return
            block = b'\x00\x00\x00\x20ftypisom' + bytes(500)
        if path=='gallery':
            block=b'<video src="/vod.m3u8"></video><img src="/small-id">'
        elif path in ('vod.m3u8','untitled'):
            block=b'#EXTM3U\n#EXTINF:1,\n1.ts\n#EXTINF:1,\n2.ts\n#EXT-X-ENDLIST\n'
        elif path in ('1.ts','2.ts'):
            if path=='2.ts' and self.headers.get('Cookie')=='fixture=busy':
                self.send_error(503)
                return
            block=bytes([0x47,int(path[0])])+bytes(186)
        if re.fullmatch(r'[0-9a-f]{32}\.bin',path) and base:
            block = (base/path).read_bytes()
        if path.startswith('small') or path=='plain-named':
            block = data[:524288]
        if path in ('plain-video-sized','plain-video-unknown'):
            block = b'\x00\x00\x00\x20ftypisom' + data[12:524288]
        start, end = 0, len(block)-1
        value = self.headers.get('Range', '')
        print(time.time(), self.path, value, self.headers.get('If-Range',''), flush=True)
        if value and not path.startswith('plain') and path != 'clip-single':
            m = re.fullmatch('bytes=(\\d+)-(\\d*)', value)
            if not m:
                self.send_error(416)
                return
            start=int(m[1])
            if m[2]:end=min(end,int(m[2]))
            if path.startswith('clip-'):
                if path=='clip-fixed':end=len(block)-1
                end=min(end,start+(4550000 if not m[2] else 380000)-1)
                if path=='clip-refuse' and start:
                    self.send_error(416)
                    return
                if path=='clip-rotating' and self.headers.get('If-Range'):
                    self.send_error(412)
                    return
                if start and path in ('clip-multi','clip-fixed','clip-wrong','clip-replaced') and self.headers.get('If-Range')!='"fixture1"':
                    self.send_error(412)
                    return
                if m[2]:
                    time.sleep(.015)
            if start>end:
                self.send_error(416)
                return
            self.send_response(206)
            pos = start+1 if path in ('clip-wrong','clip-misaligned') and start else start
            self.send_header('Content-Range',f'bytes {pos}-{end}/{len(block)}')
        else:
            self.send_response(200)
        if path!='plain-video-unknown':
            self.send_header('Content-Length',str(end-start+1))
        if path == 'player':
            # Deliberately wrong MIME. Only the response body can identify a playlist.
            self.send_header('Content-Type','application/vnd.apple.mpegurl')
        if path=='untitled':
            self.send_header('Content-Type','text/plain')
        if path in ('small-id','plain-named'):
            self.send_header('Content-Type','application/octet-stream')
            self.send_header('Content-Disposition',"attachment; filename=old.zip; filename*=UTF-8''%E6%B8%AC%E8%A9%A6+1.zip")
        if path=='small-mime':
            self.send_header('Content-Type','application/zip')
        if path=='clip-rotating':
            self.send_header('ETag','"edge-%d"' % time.monotonic_ns())
        elif path not in ('clip-untagged','plain-video-sized','plain-video-unknown'):
            self.send_header('ETag','"fixture2"' if path.startswith('changed') or path=='clip-replaced' and start else '"fixture1"')
        self.end_headers()
        try:
            for n in range(start,end+1,16384):
                self.wfile.write(block[n:min(end+1,n+16384)])
                if path.startswith(('slow','plain')):time.sleep(.09 if path.startswith('slow') else .006)
        except (BrokenPipeError,ConnectionResetError):pass

print("expected", hashlib.sha256(data).hexdigest(), hashlib.sha256(data[:524288]).hexdigest(),flush=True)
http.server.ThreadingHTTPServer(('127.0.0.1',int(sys.argv[1])),Fixture).serve_forever()

