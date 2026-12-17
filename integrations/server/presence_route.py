"""Render the one approved Nginx location. No remote writes or service operations."""
import argparse
import re
from pathlib import Path

SNIPPET = '/etc/nginx/snippets/proskurnin-api-relay.conf'
LOCATION = 'location = /tv-api/v1/device/status {'
PORTS = {'python': 18788, 'handoff': 18791, 'durable': 18792}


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
    if '127.0.0.1:18792' in text:
        raise RuntimeError('Go gateway active. Full deploy would overwrite the selected routes.')
    # A full deploy restarts Python, losing the only live store during handoff.
    if text and '/tv-api/v1/device/status' in text and active(text) == 'handoff':
        raise RuntimeError('Presence handoff active. Full relay deploy would clear the snapshot.')


def render(text, target):
    source = active(text)
    if target == source:
        raise ValueError('target already active')
    return text.replace(location(source), location(target), 1)


ROUTES = {'youtube/channel', 'ai/movies', 'ai/chat', 'ai/speech', 'ai/cinema',
          'ai/transcribe', 'tmdb/', 'dream/', 'network/speed'}


def gateway(text, enable):
    """Only change proxy ports inside the nine known relay locations."""
    if active(text) != 'durable':
        raise ValueError('switch status first')
    old, new = (18788, 18792) if enable else (18792, 18788)
    for path in sorted(ROUTES):
        match = '^~' if path.endswith('/') else '='
        opening = f'location {match} /tv-api/v1/{path} {{'
        blocks = re.findall('^' + re.escape(opening) + r'.*?^}', text, re.M | re.S)
        if len(blocks) != 1:
            raise ValueError('missing or ambiguous API route')
        block = blocks[0]
        source = f'proxy_pass http://127.0.0.1:{old};'
        if block.count('proxy_pass') != 1 or block.count(source) != 1:
            raise ValueError('unexpected upstream')
        text = text.replace(block, block.replace(source, f'proxy_pass http://127.0.0.1:{new};'), 1)
    return text


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('target', choices=[*PORTS, "gateway", "legacy-api"])
    parser.add_argument('output', type=Path)
    parser.add_argument('--source', type=Path, default=Path(SNIPPET))
    args = parser.parse_args()
    text = args.source.read_bytes().decode()
    result = render(text, args.target) if args.target in PORTS else gateway(text, args.target == "gateway")
    with args.output.open('xb') as out:
        out.write(result.encode())
