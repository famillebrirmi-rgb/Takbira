// Scelle la page pour l'appli Windows (V2 22.01) : gzip → AES-256-CBC → HMAC-SHA256.
// Usage : node tools/seal_windows.mjs <page.html> <dossier du projet Windows>
//   ex.  node tools/seal_windows.mjs build-win/index.html windows/IqraWin
// Produit dans le dossier :
//   page.bin      la page chiffrée, embarquée dans Takbira.exe (aucune page en clair n'est livrée)
//   SealKey.g.cs  la clé, répartie en deux tableaux (fichier généré : ne pas publier)
//   fonts/*.woff2 les polices intégrées à côté de la page, si elles existent
// La clé vient de IQRA_WIN_KEY (64 caractères hexadécimaux) ou est tirée au hasard à chaque build.
// Format de page.bin : "IQW1" | iv (16) | hmac (32) | données chiffrées
//   hmac = HMAC-SHA256(SHA256(clé ‖ "iqra-mac"), iv ‖ données chiffrées)
import fs from 'fs';
import path from 'path';
import crypto from 'crypto';
import zlib from 'zlib';

const [src, dir] = process.argv.slice(2);
if (!src || !dir) { console.error('Usage : node tools/seal_windows.mjs page.html windows/IqraWin'); process.exit(2); }

const html = fs.readFileSync(src);
const hex = (process.env.IQRA_WIN_KEY || '').trim();
const key = /^[0-9a-f]{64}$/i.test(hex) ? Buffer.from(hex, 'hex') : crypto.randomBytes(32);
const macKey = crypto.createHash('sha256').update(Buffer.concat([key, Buffer.from('iqra-mac')])).digest();
const iv = crypto.randomBytes(16);
const gz = zlib.gzipSync(html, {level: 9});
const c = crypto.createCipheriv('aes-256-cbc', key, iv);
const ct = Buffer.concat([c.update(gz), c.final()]);
const mac = crypto.createHmac('sha256', macKey).update(iv).update(ct).digest();
fs.writeFileSync(path.join(dir, 'page.bin'), Buffer.concat([Buffer.from('IQW1'), iv, mac, ct]));

// Clé répartie : k[i] = A[i] ^ B[(i*7) % 32] (7 et 32 étant premiers entre eux, c'est une permutation)
const A = crypto.randomBytes(32), B = Buffer.alloc(32);
for (let i = 0; i < 32; i++) B[(i * 7) % 32] = A[i] ^ key[i];
const arr = b => Array.from(b, x => '0x' + x.toString(16).padStart(2, '0')).join(', ');
fs.writeFileSync(path.join(dir, 'SealKey.g.cs'), `// Fichier généré par tools/seal_windows.mjs : ne pas modifier, ne pas publier.
namespace IqraWin
{
    internal static class SealKey
    {
        private static readonly byte[] A = { ${arr(A)} };
        private static readonly byte[] B = { ${arr(B)} };

        internal static byte[] Key()
        {
            var k = new byte[32];
            for (int i = 0; i < 32; i++) k[i] = (byte)(A[i] ^ B[(i * 7) % 32]);
            return k;
        }
    }
}
`);

// Polices intégrées par tools/bundle_fonts.py (servies par l'exe depuis /fonts/)
const fsrc = path.join(path.dirname(src), 'fonts'), fdst = path.join(dir, 'fonts');
let nf = 0;
if (fs.existsSync(fsrc)) {
  fs.mkdirSync(fdst, {recursive: true});
  for (const f of fs.readdirSync(fsrc)) if (f.endsWith('.woff2')) { fs.copyFileSync(path.join(fsrc, f), path.join(fdst, f)); nf++; }
}

// Empreinte du contenu, identique à celle affichée dans Réglages › À propos › Authenticité
const sha = crypto.createHash('sha256').update(html).digest('hex').toUpperCase();
const print = sha.slice(0, 12).match(/../g).join(':');
console.log(`Scellé Windows : ${(html.length / 1024) | 0} Ko → page.bin ${((52 + ct.length) / 1024) | 0} Ko · ${nf} police(s) · empreinte ${print}`);
if (process.env.GITHUB_OUTPUT) fs.appendFileSync(process.env.GITHUB_OUTPUT, `print=${print}\n`);
