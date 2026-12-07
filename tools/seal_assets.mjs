// Scelle l'appli : chiffre assets/index.html (AES-256-GCM) avec une clé dérivée de la SIGNATURE de l'APK.
// Un APK re-signé par un tiers ne peut plus déchiffrer son contenu. Usage (CI) :
//   IQRA_CERTS=<sha256 du certificat>[,<sha256 Play>] IQRA_SALT=<64 hex> node tools/seal_assets.mjs app/src/main/assets/index.html
// Format : "IQ15" | n | n × (iv12 + clé enveloppée 32 + tag16) | iv12 | contenu chiffré | tag16
import fs from 'fs';
import crypto from 'crypto';
const file = process.argv[2];
const certs = (process.env.IQRA_CERTS || '').split(',').map(s => s.replace(/[^0-9a-fA-F]/g, '').toLowerCase()).filter(s => s.length === 64);
const salt = Buffer.from((process.env.IQRA_SALT || '').replace(/[^0-9a-fA-F]/g, ''), 'hex');
if (!certs.length || salt.length !== 32) { console.log('Scellé : ignoré (IQRA_CERTS / IQRA_SALT absents) — assets en clair, build de développement'); process.exit(0); }
const MAGIC = Buffer.from('IQ15'), INFO = Buffer.from('iqra-seal-v1');
const clear = fs.readFileSync(file);
const K = crypto.randomBytes(32);
const parts = [MAGIC, Buffer.from([certs.length])];
for (const c of certs) {
  const kek = crypto.createHash('sha256').update(Buffer.concat([Buffer.from(c, 'hex'), salt, INFO])).digest();
  const iv = crypto.randomBytes(12), ci = crypto.createCipheriv('aes-256-gcm', kek, iv);
  ci.setAAD(MAGIC);
  parts.push(iv, ci.update(K), ci.final(), ci.getAuthTag());
}
const iv = crypto.randomBytes(12), ci = crypto.createCipheriv('aes-256-gcm', K, iv);
ci.setAAD(MAGIC);
parts.push(iv, ci.update(clear), ci.final(), ci.getAuthTag());
fs.writeFileSync(file + '.enc', Buffer.concat(parts));
fs.unlinkSync(file);
console.log(`Scellé : ${file}.enc (${Math.round(clear.length/1024)} Ko) · ${certs.length} signature(s) autorisée(s) : ${certs.map(c => c.slice(0, 8) + '…').join(', ')}`);
