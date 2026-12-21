"""TV presence: «on / beat / off» reports from the launcher, kept in relay memory (added 2026-12-16).

The launcher posts a small JSON when the screen turns on, every 5 minutes while it is on and when it
turns off. Only the fields below are kept, with bounded sizes; no SSID, IP, app list or user content.
The fleet monitor (device serverops-monitor) reads the snapshot and tells the owner «телевизор включён /
выключен» and alerts on broken functions. Memory only: a relay restart forgets it until the next beat.
"""
import time

_SLEEP = ('standby', 'poweroff', 'poweroff_failed')
EVENTS = ('on', 'beat', 'off') + _SLEEP
API_GROUPS = ('weather', 'youtube', 'ai', 'cinema', 'tmdb', 'speech', 'dream')
MAX_BODY = 4096
_STR = {'version': 24, 'profile': 16, 'remote_version': 24, 'model': 40}
_INT = {'code': (0, 10 ** 6), 'uptime_s': (0, 10 ** 8), 'screen_on_s': (0, 10 ** 8),
        'wifi_rssi': (-127, 0), 'mem_free_mb': (0, 10 ** 6), 'storage_free_mb': (0, 10 ** 7)}
_NET = ('net_ready_ms', 'net_wifi_start_ms', 'net_search_ms', 'net_connect_ms', 'net_ip_ms', 'net_validate_ms')
_INT.update({key: (0, 10**9) for key in _NET})
_INT.update({'standby_poweroff_min': (0, 10080), 'sleep_s': (0, 10**8)})
_BOOL = ('home_service', 'voice_service', 'dream_ours', 'standby_keep_wifi')


def _int(v, lo, hi):
    if isinstance(v, bool) or not isinstance(v, int) or not lo <= v <= hi:
        raise ValueError('int')
    return v


def validate(payload):
    if not isinstance(payload, dict) or set(payload) - {'event', 'seq', 'health'}:
        raise ValueError('fields')
    event = payload.get('event')
    if event not in EVENTS:
        raise ValueError('event')
    out = {'event': event, 'seq': _int(payload.get('seq'), 0, 10 ** 9), 'health': {}}
    health = payload.get('health', {})
    if not isinstance(health, dict):
        raise ValueError('health')
    for k, v in health.items():
        if k in ('standby_keep_wifi', 'standby_poweroff_min', 'sleep_s') and (event not in _SLEEP or v is None):
            raise ValueError(k)
        if k == 'reason':
            if event not in ('poweroff', 'poweroff_failed') or v != 'auto_after_sleep':
                raise ValueError(k)
            out['health'][k] = v
        elif k in _STR:
            if not isinstance(v, str) or len(v) > _STR[k]:
                raise ValueError(k)
            out['health'][k] = v
        elif k in _INT:
            if k in _NET and (event != "on" or v is None):
                raise ValueError(k)
            if v is None:
                continue
            out['health'][k] = _int(v, *_INT[k])
        elif k in _BOOL:
            if not isinstance(v, bool):
                raise ValueError(k)
            out['health'][k] = v
        elif k == 'api':
            if not isinstance(v, dict) or set(v) - set(API_GROUPS):
                raise ValueError('api')
            api = {}
            for g, r in v.items():
                if not isinstance(r, dict) or set(r) - {'ok', 'age_s', 'code', 'ms'} or not isinstance(r.get('ok'), bool):
                    raise ValueError('api.' + g)
                code = r.get('code', '')
                if not isinstance(code, str) or len(code) > 24:
                    raise ValueError('api.code')
                api[g] = {'ok': r['ok'], 'age_s': _int(r.get('age_s', 0), 0, 10 ** 8), 'code': code,
                          'ms': _int(r.get('ms', 0), 0, 10 ** 6)}
            out['health']['api'] = api
        else:
            raise ValueError('health.' + str(k)[:20])
    return out


class Store:
    def __init__(self, clock=time.time):
        self.clock, self.devices = clock, {}

    def put(self, device_id, report):
        self.devices[device_id] = dict(report, received=int(self.clock()))

    def snapshot(self):
        return {'now': int(self.clock()), 'devices': dict(self.devices)}
