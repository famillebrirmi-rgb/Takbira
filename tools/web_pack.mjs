// Prépare la version en ligne (GitHub Pages) à partir de la page construite :
// manifeste d'installation, icônes, service worker (hors connexion) et aperçu de partage.
// Usage : node tools/web_pack.mjs <page construite> <dossier de sortie> [adresse publique]
import fs from 'fs';
import path from 'path';
const [src, outDir, url0] = process.argv.slice(2);
const url = (url0 || process.env.IQRA_WEB_URL || 'https://zstudi.github.io/takbira/').replace(/\/?$/, '/');
let html = fs.readFileSync(src, 'utf8');
const ver = (html.match(/V2 \d\d\.\d\d\.\d\d/) || ['V2'])[0];
const esc = s => s.replace(/&/g, '&amp;').replace(/"/g, '&quot;');
const desc = "Lire, écouter et apprendre le Coran en phonétique française : récitants, mot à mot, apprentissage de la lecture de l'arabe, adhkar, invocations, prière. Gratuit, sans publicité.";
const head = [
  '<link rel="manifest" href="manifest.webmanifest">',
  '<link rel="icon" type="image/png" sizes="192x192" href="icon-192.png">',
  '<link rel="apple-touch-icon" href="icon-192.png">',
  '<meta name="apple-mobile-web-app-capable" content="yes">',
  '<meta name="mobile-web-app-capable" content="yes">',
  `<meta name="description" content="${esc(desc)}">`,
  '<meta property="og:type" content="website">',
  `<meta property="og:url" content="${esc(url)}">`,
  `<meta property="og:title" content="Takbira — le Coran en phonétique">`,
  `<meta property="og:description" content="${esc(desc)}">`,
  `<meta property="og:image" content="${esc(url)}icon-512.png">`,
  '<meta property="og:locale" content="fr_FR">',
  '<meta name="twitter:card" content="summary">'
].join('');
if (!html.includes('rel="manifest"')) html = html.replace(/<\/title>/, m => m + head);
const sw = `<script>if('serviceWorker' in navigator&&location.protocol==='https:')addEventListener('load',function(){navigator.serviceWorker.register('sw.js').catch(function(){})})</script>`;
html = html.replace(/<\/body>(?![\s\S]*<\/body>)/, sw + '</body>');
fs.mkdirSync(outDir, {recursive: true});
fs.writeFileSync(path.join(outDir, 'index.html'), html);
const here = path.dirname(new URL(import.meta.url).pathname);
for (const f of ['manifest.webmanifest', 'sw.js', 'icon-192.png', 'icon-512.png', 'yt.html']) fs.copyFileSync(path.join(here, '..', 'web', f), path.join(outDir, f));
fs.writeFileSync(path.join(outDir, '.nojekyll'), '');
console.log(`Version en ligne ${ver} prête dans ${outDir} · adresse prévue : ${url}`);
