"""Render the one approved Nginx location. No remote writes or service operations."""
import argparse
from pathlib import Path

SNIPPET = '/etc/nginx/snippets/proskurnin-api-relay.conf'
LOCATION = 'location = /tv-api/v1/device/status {'
PORTS = {'python': 18788, 'handoff': 18791}


def location(mode):
    return LOCATION + '''
    limit_req zone=proskurnin_yt burst=6 nodelay;
    limit_req_status 429;
    client_max_body_size 4k;
    limit_except GET POST { deny all; }
    proxy_pass http://127.0.0.1:%d;
    proxy_set_header Authorization $http_authorization;
    proxy_read_timeout 10s;
    proxy_connect_timeout 2s;
    access_log off;
}''' % PORTS[mode]


def active(text):
    if text.count('/tv-api/v1/device/status') != 1:
        raise ValueError('missing or ambiguous status route')
    for mode in PORTS:
        if '\n' + location(mode) + '\n' in '\n' + text + '\n':
            return mode
    raise ValueError('unexpected status configuration')


def check_deploy(text):
    # A full deploy restarts Python, losing the only live store during handoff.
    if text and '/tv-api/v1/device/status' in text and active(text) == 'handoff':
        raise RuntimeError('Presence handoff active. Full relay deploy would clear the snapshot.')


def render(text, target):
    source = active(text)
    if target == source:
        raise ValueError('target already active')
    return text.replace(location(source), location(target), 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('target', choices=PORTS)
    parser.add_argument('output', type=Path)
    parser.add_argument('--source', type=Path, default=Path(SNIPPET))
    args = parser.parse_args()
    result = render(args.source.read_bytes().decode(), args.target)
    with args.output.open('xb') as out:
        out.write(result.encode())
