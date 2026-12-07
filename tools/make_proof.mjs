// Preuve d'antériorité : empreintes SHA-256 de toutes les sources, à déposer (e-Soleau INPI) ou à horodater.
// Usage : node tools/make_proof.mjs > PREUVE_ANTERIORITE.txt
import fs from 'fs';
import path from 'path';
import crypto from 'crypto';
const skip = /(^|\/)(\.git|\.gradle|build|node_modules|out)(\/|$)|\.enc$|PREUVE_ANTERIORITE\.txt$/;
const files = [];
(function walk(d){ for (const f of fs.readdirSync(d)) { const p = path.join(d, f); if (skip.test(p)) continue; fs.statSync(p).isDirectory() ? walk(p) : files.push(p); } })('.');
files.sort();
const lines = files.map(f => crypto.createHash('sha256').update(fs.readFileSync(f)).digest('hex') + '  ' + f);
const ver = (fs.readFileSync('source/iqra.html', 'utf8').match(/const VERSION = '([^']*)'/) || [])[1] || '?';
console.log(`Takbira — preuve d'antériorité\nVersion : ${ver}\nDate (UTC) : ${new Date().toISOString()}\nFichiers : ${files.length}\nEmpreinte globale (SHA-256 de la liste ci-dessous) : ${crypto.createHash('sha256').update(lines.join('\n')).digest('hex')}\n\n${lines.join('\n')}`);
