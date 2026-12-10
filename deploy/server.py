"""Authenticated telemetry relay and session-bound Android command queue."""
import argparse
from collections import deque
from datetime import datetime, timezone
from hashlib import sha256
from hmac import compare_digest
from http.cookies import SimpleCookie
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import logging
from logging.handlers import RotatingFileHandler
import mimetypes
import os
from pathlib import Path
import re
import secrets
import threading
import time
from urllib.parse import urlsplit
from urllib.parse import parse_qs
import csv
import io
import uuid

from protocol import FrameDecoder, decode_payload
from control import Control
from rides import Rides
from gps_rides import GpsRides

ROOT = Path(__file__).resolve().parent
PUBLIC = ROOT / 'public'


def initialize(config_path, private_path, module_id):
    if config_path.exists() or private_path.exists():
        raise SystemExit('Configuração já existe; não será sobrescrita')
    private_path.parent.mkdir(parents=True, exist_ok=True)
    config_path.parent.mkdir(parents=True, exist_ok=True)
    tokens = {'proprietario': secrets.token_urlsafe(32), 'observador': secrets.token_urlsafe(32)}
    config = {'module_id': str(module_id), 'users': [
        {'name': name, 'role': 'owner' if name == 'proprietario' else 'viewer', 'token_sha256': sha256(token.encode()).hexdigest()}
        for name, token in tokens.items()]}
    config_path.write_text(json.dumps(config, indent=2), encoding='utf-8')
    private_path.write_text(json.dumps({'module_id': str(module_id), 'acessos': tokens}, indent=2), encoding='utf-8')
    if os.name != 'nt':
        config_path.chmod(0o600)
        private_path.chmod(0o600)
    print(f'Configuração: {config_path}. Acessos privados: {private_path}. Tokens não exibidos.')


class Store:
    def __init__(self, data_dir):
        self.lock = threading.RLock()
        self.condition = threading.Condition(self.lock)
        self.run_id = secrets.token_hex(8)
        self.samples = deque(maxlen=7200)
        self.fields = {}
        self.field_at = {}
        self.last_frame_at = None
        self.last_telemetry_at = None
        self.last_session = None
        self.last_module = None
        self.descriptor = None
        self.descriptors = {}
        self.descriptor_path = data_dir / 'descriptor-cache.json'
        self.frame_count = 0
        self.invalid_count = 0
        self.seen = {}
        self.recent_errors = deque(maxlen=12)
        data_dir.mkdir(parents=True, exist_ok=True)
        if self.descriptor_path.exists():
            try:
                self.descriptors = json.loads(self.descriptor_path.read_text(encoding='utf-8'))
                if not isinstance(self.descriptors, dict):
                    self.descriptors = {}
            except (ValueError, OSError):
                self.descriptors = {}
        # Recover descriptors captured by older relay versions before a restart.
        for path in sorted(data_dir.glob('frames.ndjson*'), key=lambda p:p.stat().st_mtime):
            with path.open(encoding='utf-8', errors='replace') as stream:
                for line in stream:
                    if '"kind": "descriptor"' not in line:
                        continue
                    try:
                        record = json.loads(line)
                        session, decoded = record['sessionId'], record['decoded']
                        if re.fullmatch(r'[a-f0-9-]{36}', session) and decoded['kind'] == 'descriptor' and isinstance(decoded.get('document'), dict):
                            self.descriptors[session] = decoded['document']
                    except (ValueError, KeyError, TypeError):
                        continue
        self.save_descriptors()
        self.logger = logging.getLogger(f'frames.{id(self)}')
        self.logger.setLevel(logging.INFO)
        self.logger.propagate = False
        handler = RotatingFileHandler(data_dir / 'frames.ndjson', maxBytes=10_000_000, backupCount=4, encoding='utf-8')
        handler.setFormatter(logging.Formatter('%(message)s'))
        self.logger.addHandler(handler)

    def save_descriptors(self):
        self.descriptors = dict(list(self.descriptors.items())[-100:])
        temporary = self.descriptor_path.with_suffix('.tmp')
        temporary.write_text(json.dumps(self.descriptors), encoding='utf-8')
        os.replace(temporary, self.descriptor_path)

    def ingest(self, document, module_id):
        if not isinstance(document, dict) or document.get('moduleId') != module_id:
            raise ValueError('ID do módulo diferente do autorizado')
        session = document.get('sessionId')
        frames = document.get('frames')
        if not isinstance(session, str) or not re.fullmatch(r'[a-f0-9-]{36}', session):
            raise ValueError('Sessão inválida')
        if not isinstance(frames, list) or not 1 <= len(frames) <= 50:
            raise ValueError('Lote deve conter de 1 a 50 quadros')
        validated = []
        for item in frames:
            if not isinstance(item, dict):
                raise ValueError('Quadro inválido')
            wire = item.get('wireHex')
            index = item.get('index')
            captured = item.get('capturedAt')
            if type(index) is not int or index < 0 or index > 2**53:
                raise ValueError('Índice inválido')
            if not isinstance(wire, str) or len(wire) > 131072 or len(wire) % 2 or not re.fullmatch(r'[a-fA-F0-9]+', wire):
                raise ValueError('Bytes inválidos')
            if not isinstance(captured, str) or len(captured) > 40:
                raise ValueError('Timestamp inválido')
            try:
                stamp = datetime.fromisoformat(captured.replace('Z', '+00:00')).timestamp()
            except (ValueError, TypeError):
                raise ValueError('Timestamp inválido')
            # The capture clock is only a bridge report, never a server clock.
            if abs(time.time() - stamp) > 30:
                raise ValueError('Captura antiga ou relógio do celular incorreto (>30s)')
            parser = FrameDecoder()
            decoded_frames = parser.feed(bytes.fromhex(wire))
            if parser.errors or parser.body is not None or len(decoded_frames) != 1 or decoded_frames[0]['wire_hex'] != wire.lower():
                raise ValueError('Enquadramento inválido')
            frame = decoded_frames[0]
            decoded = decode_payload(frame['payload'])
            if decoded['kind'] == 'map':
                # Complete maps stay on the phone; avoid sharing metadata/secrets.
                decoded = {'kind': 'map_received_locally', 'address': decoded['address']}
                wire = None
            validated.append((index, captured, frame['sequence'], wire, decoded))
        with self.lock:
            now = time.time()
            for old in [s for s, value in self.seen.items() if now - value['last_seen'] > 86400]:
                del self.seen[old]
            if session not in self.seen and len(self.seen) >= 100:
                raise ValueError('Limite de sessões; tente mais tarde')
            state = self.seen.setdefault(session, {'indices': deque(maxlen=4096), 'set': set(), 'last_seen': now, 'max_index': -1})
            accepted = 0
            for index, captured, sequence, wire, decoded in validated:
                if index in state['set'] or index <= state['max_index']:
                    continue
                if len(state['indices']) == state['indices'].maxlen:
                    state['set'].discard(state['indices'][0])
                state['indices'].append(index)
                state['set'].add(index)
                state['max_index'] = index
                state['last_seen'] = now
                accepted += 1
                self.frame_count += 1
                self.last_frame_at = now
                if session != self.last_session:
                    self.fields = {}
                    self.field_at = {}
                    self.descriptor = self.descriptors.get(session)
                    self.last_telemetry_at = None
                self.last_session, self.last_module = session, module_id
                record = {'serverAt': now, 'capturedAt': captured, 'sessionId': session, 'index': index,
                          'moduleId': module_id, 'sequence': sequence, 'wireHex': wire, 'decoded': decoded}
                self.logger.info(json.dumps(record, ensure_ascii=False, allow_nan=False))
                if decoded['kind'] == 'telemetry':
                    self.last_telemetry_at = now
                    self.fields.update(decoded['values'])
                    self.field_at.update({k: now for k in decoded['values']})
                    self.samples.append({'id':self.frame_count,'serverAt': now, 'capturedAt': captured, 'sessionId': session, 'values': decoded['values']})
                elif decoded['kind'] == 'descriptor':
                    self.descriptor = decoded['document']
                    self.descriptors[session] = self.descriptor
                    self.save_descriptors()
                elif decoded['kind'] == 'ecu_error':
                    self.recent_errors.append({'at': now, 'message': decoded['message']})
            self.condition.notify_all()
            return accepted

    def feed(self, after=0):
        with self.lock:
            return {'runId':self.run_id,'cursor':self.frame_count,'live':self.snapshot(False),
                    'samples':[x for x in self.samples if x['sessionId']==self.last_session and x['id']>after][-240:]}

    def snapshot(self, include_history=True):
        with self.lock:
            return {'serverAt': time.time(), 'lastFrameAt': self.last_frame_at, 'lastTelemetryAt': self.last_telemetry_at,
                    'sessionId': self.last_session, 'moduleId': self.last_module, 'values': self.fields.copy(),
                    'fieldAt': self.field_at.copy(), 'frameCount': self.frame_count,
                    'descriptor': self.descriptor, 'errors': list(self.recent_errors),
                    'history': [s for s in self.samples if s['sessionId'] == self.last_session][-240:] if include_history else [],
                    'mode': 'telemetry', 'validation': 'decoder-derived; live ECU comparison pending'}


class AppServer(ThreadingHTTPServer):
    daemon_threads = True
    def __init__(self, address, config, data_dir, base_path='/', secure_cookie=False):
        self.config = config
        self.store = Store(data_dir)
        self.control = Control(data_dir)
        self.rides = Rides(data_dir)
        self.gps_rides = GpsRides(data_dir)
        self.data_dir=data_dir
        self.stream_slots=threading.BoundedSemaphore(20)
        self.sessions = {}
        self.auth_lock = threading.Lock()
        self.attempts = {}
        self.base_path = base_path.rstrip('/') + '/'
        self.secure_cookie = secure_cookie
        super().__init__(address, Handler)


class Handler(BaseHTTPRequestHandler):
    server_version = 'TelemetryRelay/0.1'
    def setup(self):
        super().setup()
        self.connection.settimeout(10)
    def log_message(self, format, *args):
        # Never log query strings, tokens, cookies, or request bodies.
        pass

    def reply(self, status, payload, content_type='application/json; charset=utf-8', cookie=None):
        raw = payload if isinstance(payload, bytes) else json.dumps(payload, ensure_ascii=False, allow_nan=False).encode()
        self.send_response(status)
        self.send_header('Content-Type', content_type)
        self.send_header('Content-Length', str(len(raw)))
        self.send_header('Cache-Control', 'no-store')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.send_header('Referrer-Policy', 'no-referrer')
        self.send_header('Content-Security-Policy', "default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' data:; object-src 'none'; base-uri 'self'; frame-ancestors 'none'")
        self.send_header('Permissions-Policy', 'bluetooth=(self)')
        if cookie:
            self.send_header('Set-Cookie', cookie)
        self.end_headers()
        self.wfile.write(raw)

    def user(self):
        if self.server.config.get('public_access') is True:
            return {'name': 'acesso-publico', 'role': 'owner'}
        header = self.headers.get('Authorization', '')
        if header.startswith('Bearer '):
            digest = sha256(header[7:].encode()).hexdigest()
            for user in self.server.config['users']:
                if compare_digest(digest, user['token_sha256']):
                    return user
        try:
            cookie = SimpleCookie(self.headers.get('Cookie', ''))
            sid = cookie.get('athlon_session')
            if sid:
                with self.server.auth_lock:
                    found = self.server.sessions.get(sid.value)
                    if found and found['expires'] > time.time():
                        return found['user']
        except Exception:
            pass
        return None

    def do_GET(self):
        path = urlsplit(self.path).path
        files = {'/': 'index.html', '/index.html': 'index.html', '/app.mjs': 'app.mjs',
                 '/protocol.mjs': 'protocol.mjs', '/style.css': 'style.css', '/schema.json': 'schema.json',
                 '/rides.mjs':'rides.mjs','/ride-model.mjs':'ride-model.mjs','/catalog.json':'catalog.json','/editor.mjs':'editor.mjs','/model.mjs':'model.mjs','/red-logo.png':'red-logo.png',
                 '/modules/index.json':'modules/index.json','/modules/rpm-palette-r1.json':'modules/rpm-palette-r1.json'}
        if path == '/api/health':
            return self.reply(200, {'ok': True, 'mode': 'native-bridge'})
        if path == '/PonteAthlon.apk' and (PUBLIC/'PonteAthlon.apk').exists():
            return self.reply(200, (PUBLIC/'PonteAthlon.apk').read_bytes(), 'application/vnd.android.package-archive')
        if path == '/RED-Garage.apk' and (PUBLIC/'RED-Garage.apk').exists():
            return self.reply(200, (PUBLIC/'RED-Garage.apk').read_bytes(), 'application/vnd.android.package-archive')
        if path == '/RED-Garage-0.66.apk' and (PUBLIC/'RED-Garage-0.66.apk').exists():
            return self.reply(200, (PUBLIC/'RED-Garage-0.66.apk').read_bytes(), 'application/vnd.android.package-archive')
        if path == '/RED-Garage-update.json' and (PUBLIC/'RED-Garage-update.json').exists():
            return self.reply(200, (PUBLIC/'RED-Garage-update.json').read_bytes(), 'application/json; charset=utf-8')
        if path == '/RED-Garage-next.apk' and (PUBLIC/'RED-Garage-next.apk').exists():
            return self.reply(200, (PUBLIC/'RED-Garage-next.apk').read_bytes(), 'application/vnd.android.package-archive')
        if path == '/RED-Garage-modules-bootstrap.apk' and (PUBLIC/'RED-Garage-modules-bootstrap.apk').exists():
            return self.reply(200, (PUBLIC/'RED-Garage-modules-bootstrap.apk').read_bytes(), 'application/vnd.android.package-archive')
        if path == '/RED-Garage-next-update.json' and (PUBLIC/'RED-Garage-next-update.json').exists():
            return self.reply(200, (PUBLIC/'RED-Garage-next-update.json').read_bytes(), 'application/json; charset=utf-8')
        if re.fullmatch(r'/modules/[a-z0-9-]{1,60}\.json', path):
            target = PUBLIC / path.lstrip('/')
            if target.is_file():
                return self.reply(200, target.read_bytes(), 'application/json; charset=utf-8')
            return self.reply(404, {'error': 'Pacote inexistente'})
        if path in files:
            target = PUBLIC / files[path]
            kind = 'text/javascript' if target.suffix == '.mjs' else mimetypes.guess_type(str(target))[0] or 'application/octet-stream'
            return self.reply(200, target.read_bytes(), kind + ('; charset=utf-8' if not kind.startswith('image/') else ''))
        user = self.user()
        if not user:
            return self.reply(401, {'error': 'Entre com seu acesso'})
        if path == '/api/me':
            return self.reply(200, {'name': user['name'], 'role': user['role'], 'moduleId': self.server.config['module_id'], 'publicAccess': self.server.config.get('public_access') is True})
        if path.startswith('/api/gps-rides/'):
            parts=path.split('/')
            try:
                identity=str(uuid.UUID(parts[3]))
                if len(parts)==4:
                    query=parse_qs(urlsplit(self.path).query)
                    after=max(-1,int(query.get('after',['-1'])[0]))
                    return self.reply(200,self.server.gps_rides.get(identity,after=after))
            except (ValueError,IndexError):pass
            return self.reply(404,{'error':'Sessão GPS não encontrada'})
        if path == '/api/rides':
            try:
                before=parse_qs(urlsplit(self.path).query).get('before',[None])[0]
                return self.reply(200,self.server.rides.list(before=before))
            except ValueError:return self.reply(400,{'error':'Cursor inválido'})
        if path.startswith('/api/rides/'):
            parts=path.split('/')
            try:
                identity=str(uuid.UUID(parts[3]))
                if len(parts)==4:return self.reply(200,self.server.rides.get(identity))
                if len(parts)==5 and parts[4]=='samples':
                    after=int(parse_qs(urlsplit(self.path).query).get('after',['-1'])[0])
                    return self.reply(200,self.server.rides.samples(identity,after=after))
                if len(parts)==5 and parts[4]=='export.csv':return self.reply(200,self.server.rides.export(identity),'text/csv; charset=utf-8')
                if len(parts)==5 and parts[4]=='export.json':return self.reply(200,self.server.rides.export(identity,raw=True))
            except (ValueError,IndexError):pass
            return self.reply(404,{'error':'Percurso não encontrado'})
        if path == '/api/snapshot':
            return self.reply(200, self.server.store.snapshot())
        if path == '/api/live':
            return self.reply(200, self.server.store.snapshot(include_history=False))
        if path == '/api/feed':
            try:after=max(0,int(parse_qs(urlsplit(self.path).query).get('after',['0'])[0]))
            except ValueError:return self.reply(400,{'error':'Cursor inválido'})
            return self.reply(200,self.server.store.feed(after))
        if path == '/api/stream':
            if not self.server.stream_slots.acquire(blocking=False):return self.reply(503,{'error':'Limite de conexões ao vivo'})
            try:
                self.send_response(200);self.send_header('Content-Type','text/event-stream');self.send_header('Cache-Control','no-cache');self.send_header('X-Accel-Buffering','no');self.end_headers()
                cursor=-1;end=time.monotonic()+1200
                while time.monotonic()<end:
                    with self.server.store.condition:
                        if cursor==self.server.store.frame_count:self.server.store.condition.wait(8)
                        data=self.server.store.feed(max(0,cursor));cursor=data['cursor']
                    self.wfile.write(('event: telemetry\ndata: '+json.dumps(data,separators=(',',':'))+'\n\n').encode());self.wfile.flush()
            except (BrokenPipeError,ConnectionResetError,TimeoutError,OSError):pass
            finally:self.server.stream_slots.release();self.close_connection=True
            return
        if path == '/api/export.csv':
            keys=['rpm','engine_c','air_c','battery_v','tps_pct','injection_ms','ignition_deg','o2_volts','closed_loop_trim_pct','map_app_scale']
            output=io.StringIO();writer=csv.writer(output);writer.writerow(['serverAt','capturedAt','sessionId',*keys])
            with self.server.store.lock:
                for row in self.server.store.samples:writer.writerow([row['serverAt'],row['capturedAt'],row['sessionId'],*[row['values'].get(k,'') for k in keys]])
            return self.reply(200,output.getvalue().encode('utf-8-sig'),'text/csv; charset=utf-8')
        if path == '/api/snapshots':
            folder=self.server.data_dir/'snapshots';folder.mkdir(exist_ok=True)
            items=[]
            for p in sorted(folder.glob('*.json'),key=lambda p:p.stat().st_mtime,reverse=True)[:50]:
                try:d=json.loads(p.read_text(encoding='utf-8'));items.append({k:d.get(k) for k in ('id','title','createdAt','revision','mode','fieldCount','note')})
                except (ValueError,OSError):pass
            return self.reply(200,items)
        if path.startswith('/api/snapshots/'):
            try:identity=str(uuid.UUID(path.rsplit('/',1)[1]));p=self.server.data_dir/'snapshots'/(identity+'.json')
            except ValueError:return self.reply(404,{'error':'Cópia não encontrada'})
            if not p.exists():return self.reply(404,{'error':'Cópia não encontrada'})
            return self.reply(200,json.loads(p.read_text(encoding='utf-8')))
        if path == '/api/control' and user['role'] == 'owner':
            return self.reply(200, self.server.control.snapshot())
        return self.reply(404, {'error': 'Rota inexistente'})

    def do_POST(self):
        origin = self.headers.get('Origin')
        if origin and urlsplit(origin).netloc != self.headers.get('Host'):
            return self.reply(403, {'error': 'Origem não autorizada'})
        path = urlsplit(self.path).path
        ride_annotation=re.fullmatch(r'/api/rides/([a-f0-9-]{36})/notes',path)
        if path not in ('/api/login', '/api/logout', '/api/ingest', '/api/bridge/poll', '/api/bridge/map', '/api/bridge/result', '/api/commands','/api/read-table','/api/snapshots','/api/rides/sync','/api/gps-rides/sync') and not ride_annotation:
            return self.reply(404, {'error': 'Rota inexistente; nenhum comando de ECU disponível'})
        try:
            size = int(self.headers.get('Content-Length', '0'))
            if not 0 < size <= 262144:
                return self.reply(413, {'error': 'Tamanho inválido'})
            if self.headers.get('Content-Type', '').split(';')[0] != 'application/json':
                return self.reply(415, {'error': 'Use JSON'})
            document = json.loads(self.rfile.read(size))
            if not isinstance(document, dict):
                raise ValueError('Objeto JSON necessário')
        except (ValueError, json.JSONDecodeError):
            return self.reply(400, {'error': 'JSON inválido'})
        if path == '/api/login':
            if self.server.config.get('public_access') is True:
                return self.reply(200, {'ok': True, 'role': 'owner', 'publicAccess': True})
            token = document.get('token')
            if not isinstance(token, str) or len(token) > 256:
                return self.reply(401, {'error': 'Acesso inválido'})
            with self.server.auth_lock:
                ip = self.client_address[0]
                now = time.time()
                attempts = self.server.attempts.setdefault(ip, deque())
                while attempts and now - attempts[0] > 60:
                    attempts.popleft()
                if len(attempts) >= 10:
                    return self.reply(429, {'error': 'Aguarde um minuto antes de tentar novamente'})
                attempts.append(now)
                digest = sha256(token.encode()).hexdigest()
                found = next((u for u in self.server.config['users'] if compare_digest(digest, u['token_sha256'])), None)
                if not found:
                    return self.reply(401, {'error': 'Acesso inválido'})
                self.server.sessions = {k:v for k,v in self.server.sessions.items() if v['expires'] > now}
                if len(self.server.sessions) >= 200:
                    return self.reply(429, {'error': 'Limite de sessões'})
                sid = secrets.token_urlsafe(32)
                self.server.sessions[sid] = {'user': found, 'expires': now + 8*3600}
            cookie = f'athlon_session={sid}; Path={self.server.base_path}; HttpOnly; SameSite=Strict; Max-Age=28800'
            if self.server.secure_cookie:
                cookie += '; Secure'
            return self.reply(200, {'ok': True, 'role': found['role']}, cookie=cookie)
        user = self.user()
        if not user:
            return self.reply(401, {'error': 'Acesso necessário'})
        if path == '/api/logout':
            try:
                sid = SimpleCookie(self.headers.get('Cookie', '')).get('athlon_session')
                if sid:
                    with self.server.auth_lock:
                        self.server.sessions.pop(sid.value, None)
            except Exception:
                pass
            return self.reply(200, {'ok': True}, cookie=f'athlon_session=; Path={self.server.base_path}; Max-Age=0; HttpOnly; SameSite=Strict')
        if user['role'] != 'owner':
            return self.reply(403, {'error': 'Observador não pode enviar dados'})
        try:
            if path=='/api/rides/sync':return self.reply(200,self.server.rides.sync(document,self.server.config['module_id']))
            if path=='/api/gps-rides/sync':return self.reply(200,self.server.gps_rides.sync(document))
            if ride_annotation:return self.reply(200,self.server.rides.annotate(ride_annotation[1],document))
            if path=='/api/snapshots':
                state=self.server.control.snapshot()
                if not state['map']:raise ValueError('Ainda não há mapa recebido')
                identity=str(uuid.uuid4());folder=self.server.data_dir/'snapshots';folder.mkdir(exist_ok=True)
                d={'id':identity,'title':str(document.get('title') or 'Minha leitura')[:100],'note':str(document.get('note') or '')[:2000],'createdAt':time.time(),'moduleId':self.server.config['module_id'],'revision':state['revision'],'mode':state['mapMode'],'fieldCount':len(state['map']),'map':state['map'],'descriptor':self.server.store.descriptor}
                (folder/(identity+'.json')).write_text(json.dumps(d,ensure_ascii=False),encoding='utf-8')
                return self.reply(200,{k:v for k,v in d.items() if k!='map'})
            if path=='/api/read-table':
                if document.get('moduleId')!=self.server.config['module_id']:raise ValueError('Módulo diferente')
                return self.reply(200,self.server.control.queue_read(document,user['name']))
            if path.startswith('/api/bridge/') or path == '/api/commands':
                if document.get('moduleId') != self.server.config['module_id']:
                    raise ValueError('Módulo diferente')
                action = {'/api/bridge/poll': self.server.control.poll,
                          '/api/bridge/map': self.server.control.upload,
                          '/api/bridge/result': self.server.control.result}
                result = self.server.control.queue(document, user['name']) if path == '/api/commands' else action[path](document)
                return self.reply(200, result)
            accepted = self.server.store.ingest(document, self.server.config['module_id'])
            return self.reply(200, {'accepted': accepted})
        except (ValueError, UnicodeDecodeError, IndexError, KeyError, TypeError) as error:
            if (path in ('/api/commands','/api/read-table','/api/snapshots') or path.startswith('/api/rides/')) and isinstance(error,ValueError):
                return self.reply(400,{'error':str(error)})
            return self.reply(400, {'error': 'Pacote inválido, antigo ou módulo diferente; nada foi aplicado'})


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--host', default='127.0.0.1')
    parser.add_argument('--port', type=int, default=8765)
    parser.add_argument('--config', type=Path, default=ROOT/'data'/'config.json')
    parser.add_argument('--data', type=Path, default=ROOT/'data')
    parser.add_argument('--base-path', default='/')
    parser.add_argument('--secure-cookie', action='store_true')
    parser.add_argument('--init', action='store_true')
    parser.add_argument('--private-access-file', type=Path, default=ROOT/'acessos_privados.json')
    parser.add_argument('--module', default='76551')
    args = parser.parse_args()
    if args.init:
        return initialize(args.config, args.private_access_file, args.module)
    config = json.loads(args.config.read_text(encoding='utf-8'))
    server = AppServer((args.host, args.port), config, args.data, args.base_path, args.secure_cookie)
    print(f'Telemetria somente leitura em {args.host}:{server.server_port}; prefixo {server.base_path}', flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == '__main__':
    main()
