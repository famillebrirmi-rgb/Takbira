#!/usr/bin/env python3
"""Intègre les polices Google dans l'APK : démarrage plus rapide, fonctionne hors ligne,
aucune requête vers Google (confidentialité). Sans connexion, le fichier reste inchangé."""
import re, sys, os, urllib.request, hashlib
html_path = sys.argv[1]
assets = os.path.dirname(html_path)
html = open(html_path, encoding='utf-8').read()
m = re.search(r'<link href="(https://fonts\.googleapis\.com/css2\?[^"]+)" rel="stylesheet">', html)
if not m:
    print('Aucun lien Google Fonts : rien à faire'); sys.exit(0)
UA = 'Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36'
def get(u):
    return urllib.request.urlopen(urllib.request.Request(u, headers={'User-Agent': UA}), timeout=30).read()
try:
    css = get(m.group(1).replace('&amp;', '&')).decode('utf-8')
except Exception as e:
    print('Polices non intégrées (réseau) :', e); sys.exit(0)
# garder seulement les sous-ensembles utiles
blocks = re.findall(r'/\*\s*([\w-]+)\s*\*/\s*(@font-face\s*{[^}]+})', css)
keep = [b for sub, b in blocks if sub in ('latin', 'latin-ext', 'arabic')] or re.findall(r'@font-face\s*{[^}]+}', css)
os.makedirs(os.path.join(assets, 'fonts'), exist_ok=True)
out = []
for b in keep:
    url = re.search(r'url\((https://[^)]+)\)', b).group(1)
    name = hashlib.md5(url.encode()).hexdigest()[:12] + '.woff2'
    open(os.path.join(assets, 'fonts', name), 'wb').write(get(url))
    out.append(b.replace(url, 'fonts/' + name))
html = html.replace(m.group(0), '<style>' + '\n'.join(out) + '</style>')
html = re.sub(r'<link rel="preconnect" href="https://fonts\.(googleapis|gstatic)\.com"[^>]*>\n?', '', html)
open(html_path, 'w', encoding='utf-8').write(html)
print(f'{len(out)} polices intégrées')
